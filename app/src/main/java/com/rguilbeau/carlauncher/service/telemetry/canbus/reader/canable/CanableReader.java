package com.rguilbeau.carlauncher.service.telemetry.canbus.reader.canable;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.SystemClock;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.sniffer.CanSniffer;
import com.rguilbeau.carlauncher.service.telemetry.canbus.reader.CanReader;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Lecteur CAN s'appuyant sur un adaptateur CANable (USB, protocole SLCAN) et la librairie
 * usb-serial-for-android. Se connecte au bus Confort du véhicule en écoute seule (mode
 * silencieux du CANable : aucune émission ni acquittement sur le bus) à 125 kbps.
 * <p>
 * Cycle de vie : {@link #start} déclenche de façon asynchrone la détection de l'adaptateur, la
 * demande de permission USB si nécessaire, puis l'ouverture du port et la lecture continue.
 * Aucune de ces étapes ne bloque le thread appelant. {@link #stop} est sûre à appeler à tout
 * moment (avant connexion, après un échec d'initialisation, ou plusieurs fois de suite).
 * </p>
 * <p>
 * Watchdog : une boucle de supervision ({@link #supervise}) relance une tentative de connexion
 * (déconnexion puis reconnexion) dès qu'aucune trame CAN valide n'a été reçue pendant la durée
 * d'écoute de la tentative en cours, et retente sans fin tant qu'aucune trame n'arrive. Une
 * tentative couvre aussi bien un adaptateur absent qu'une ouverture échouée ou un port ouvert
 * mais muet (canal resté fermé, adaptateur figé). La durée d'écoute s'allonge au fil des échecs
 * ({@link #listenWindowMs}) pour ne pas boucler toutes les 2 s contact coupé (bus en veille), en
 * restant connecté pendant l'écoute : au réveil du bus, les trames sont reçues immédiatement.
 * Toute trame reçue ramène au rythme rapide.
 * </p>
 */
public class CanableReader implements CanReader {

    /** Tag utilisé pour l'identification des messages de journalisation de cette classe. */
    private static final String TAG = "CanableReader";

    /** Action du broadcast interne utilisé pour récupérer le résultat de la demande de permission USB. */
    private static final String ACTION_USB_PERMISSION = "com.rguilbeau.carlauncher.USB_PERMISSION";

    /** Vitesse du port série entre le boîtier et l'adaptateur CANable (bauds). */
    private static final int SERIAL_BAUD_RATE = 115200;

    /** Délai d'écriture, en millisecondes, pour les commandes d'initialisation SLCAN. */
    private static final int WRITE_TIMEOUT_MS = 1000;

    /** Période de la boucle de supervision ({@link #supervise}). */
    private static final long SUPERVISE_PERIOD_MS = 500;

    /**
     * Délai sans trame, depuis la dernière trame reçue, au-delà duquel une connexion qui
     * recevait des trames est considérée perdue.
     */
    private static final long FRAME_TIMEOUT_MS = 2000;

    /** Nombre de tentatives ratées consécutives écoutées {@link #FRAME_TIMEOUT_MS} avant d'allonger. */
    private static final int FAST_ATTEMPTS = 3;

    /** Plafond de la durée d'écoute d'une tentative sans trame. */
    private static final long MAX_LISTEN_WINDOW_MS = 15000;

    /** Valeur de {@link #attemptStartedAt}/{@link #lastFrameAt} signifiant « jamais ». */
    private static final long NEVER = -1;

    /**
     * Durée sans tour de supervision terminé au-delà de laquelle le lecteur est déclaré figé
     * ({@link #isStalled}) : une ouverture normale prend au plus quelques secondes (délais
     * d'écriture et de contrôle USB compris).
     */
    private static final long STALL_TIMEOUT_MS = 20000;

    /** Nombre de tentatives sans trame journalisées une à une, avant de n'en journaliser qu'une sur {@link #LOG_EVERY_ATTEMPTS}. */
    private static final int LOGGED_ATTEMPTS = 6;

    /** Au-delà de {@link #LOGGED_ATTEMPTS}, une tentative sans trame journalisée sur ce nombre. */
    private static final int LOG_EVERY_ATTEMPTS = 20;

    /** Numéro d'instance, pour distinguer dans les journaux un lecteur recréé par le garde-fou. */
    private static final java.util.concurrent.atomic.AtomicInteger INSTANCES = new java.util.concurrent.atomic.AtomicInteger();

    /** Numéro de cette instance (voir {@link #INSTANCES}). */
    private final int instance = INSTANCES.incrementAndGet();

    private final Context context;

    /**
     * Exécuteur mono-thread portant la gestion de la connexion : supervision périodique,
     * détection/ouverture de l'adaptateur, déconnexions. La lecture du port tourne quant à elle
     * sur le thread propre de {@link SerialInputOutputManager} ({@link SerialInputOutputManager#start}),
     * pour ne jamais bloquer cet exécuteur pendant une connexion.
     */
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();

    /** Accumulateur des octets reçus, entre deux fins de trame SLCAN ("\r"). */
    private final StringBuilder readBuffer = new StringBuilder();

    /**
     * Verrou dédié à {@link #port}/{@link #ioManager}/{@link #connectedDevice} : ces champs sont
     * écrits depuis le thread de {@link #executor} et lus/écrits depuis le thread appelant de
     * {@link #stop} (le thread principal, via {@code TelemetryService}) ainsi que depuis le thread
     * système qui délivre les broadcasts USB — sans lui, rien ne garantit la visibilité entre
     * threads ni n'empêche une fermeture concurrente à l'ouverture.
     */
    private final Object portLock = new Object();

    /** Données du véhicule à mettre à jour, reçues via {@link #start}. */
    private VehicleData data;

    /** Décodeurs disponibles, indexés par id de trame CAN, reçus via {@link #start}. */
    private Map<String, Frame> frames;

    /** Port série ouvert vers l'adaptateur, ou {@code null} si non connecté. Protégé par {@link #portLock}. */
    private UsbSerialPort port;

    /** Boucle de lecture continue de {@link #port}, ou {@code null} si non connecté. Protégé par {@link #portLock}. */
    private SerialInputOutputManager ioManager;

    /** Adaptateur actuellement connecté, pour reconnaître son débranchement (voir le receiver). */
    private UsbDevice connectedDevice;

    /** Évite un double enregistrement du receiver si {@link #start} est appelée plusieurs fois. */
    private boolean receiverRegistered;

    /**
     * {@code true} entre {@link #start} et {@link #stop} : conditionne les tentatives de
     * reconnexion automatique (aucune reconnexion ne doit être planifiée après l'arrêt du lecteur).
     */
    private volatile boolean running;

    /**
     * Horodatage ({@link SystemClock#elapsedRealtime}) de la dernière trame CAN valide reçue,
     * ou {@link #NEVER}. Écrit depuis le thread de lecture, lu par {@link #supervise}.
     */
    private volatile long lastFrameAt = NEVER;

    @Override
    public String describeState() {
        long last = lastFrameAt;
        UsbDevice device = connectedDevice;
        return "lecteur n°" + instance + (running ? "" : " arrêté")
                + ", CANable " + (device != null ? "ouvert (" + device.getDeviceName() + ")" : "non ouvert")
                + ", dernière trame " + (last == NEVER ? "jamais" : "il y a " + (SystemClock.elapsedRealtime() - last) + " ms");
    }

    /**
     * {@link SystemClock#uptimeMillis} du dernier tour de supervision terminé (signal de vie lu
     * par {@link #isStalled} depuis le garde-fou de {@code CanBus}).
     */
    private volatile long lastSuperviseAt = SystemClock.uptimeMillis();

    /** {@code true} dès qu'une trame a été reçue dans la tentative en cours (journalisation). */
    private volatile boolean framesSeenThisAttempt;

    /**
     * Horodatage du début de la tentative de connexion en cours, ou {@link #NEVER} avant la
     * première. Accédé uniquement depuis {@link #executor}.
     */
    private long attemptStartedAt = NEVER;

    /**
     * Nombre de tentatives consécutives terminées sans aucune trame reçue : fixe la durée
     * d'écoute de la tentative en cours ({@link #listenWindowMs}). Remis à zéro dès qu'une
     * tentative reçoit des trames, ou au branchement d'un adaptateur. Accédé uniquement depuis
     * {@link #executor}.
     */
    private int failedAttempts;

    /**
     * {@code true} une fois une demande de permission USB (boîte de dialogue) émise, pour ne
     * pas la réémettre à chaque tentative : remis à {@code false} quand la permission est
     * accordée ou au branchement d'un adaptateur (un refus reste donc respecté jusque-là).
     * Accédé uniquement depuis {@link #executor}.
     */
    private boolean permissionRequested;

    /**
     * @param context Contexte utilisé pour accéder au service USB et enregistrer le
     *                {@link #usbEventsReceiver}. L'{@link Context#getApplicationContext()} est
     *                conservé plutôt que {@code context} lui-même, ce lecteur pouvant vivre plus
     *                longtemps que l'appelant.
     */
    public CanableReader(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Reçoit :
     * <ul>
     *     <li>le résultat de la demande de permission USB déclenchée dans {@link #connect} ;</li>
     *     <li>le branchement d'un périphérique USB, pour tenter une connexion sans attendre ;</li>
     *     <li>le débranchement d'un périphérique USB, pour détecter la perte de l'adaptateur.</li>
     * </ul>
     * Chaque évènement est traité sur {@link #executor}, seul thread à manipuler l'état des
     * tentatives.
     */
    private final BroadcastReceiver usbEventsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;

            switch (action) {
                case ACTION_USB_PERMISSION: {
                    UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                    boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);

                    if (granted && device != null) {
                        runOnExecutor(() -> {
                            permissionRequested = false;
                            openAndInit(device);
                        });
                    } else {
                        CarLog.e(TAG, "Permission USB refusée pour l'adaptateur CANable");
                    }
                    break;
                }

                case UsbManager.ACTION_USB_DEVICE_ATTACHED:
                    CarLog.d(TAG, "Périphérique USB branché (" + describe(intent.getParcelableExtra(UsbManager.EXTRA_DEVICE))
                            + "), tentative de connexion au CANable");
                    runOnExecutor(() -> {
                        permissionRequested = false;
                        if (!isConnected()) {
                            failedAttempts = 0;
                            startAttempt();
                        }
                    });
                    break;

                case UsbManager.ACTION_USB_DEVICE_DETACHED: {
                    UsbDevice detached = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                    boolean isOurDevice;
                    synchronized (portLock) {
                        isOurDevice = connectedDevice != null && connectedDevice.equals(detached);
                    }
                    CarLog.d(TAG, "Périphérique USB débranché (" + describe(detached) + ")"
                            + (isOurDevice ? " : c'est l'adaptateur connecté" : ""));
                    if (isOurDevice) {
                        CarLog.d(TAG, "Adaptateur CANable débranché");
                        // La supervision retentera selon le rythme courant ; un rebranchement
                        // déclenchera de toute façon une tentative immédiate.
                        runOnExecutor(CanableReader.this::disconnect);
                    }
                    break;
                }

                default:
                    break;
            }
        }
    };

    /**
     * Enregistre le récepteur d'évènements USB et démarre la boucle de supervision, qui lance
     * immédiatement la première tentative de connexion. Sans effet si déjà démarré (voir
     * {@link #receiverRegistered}).
     */
    @Override
    public void start(VehicleData data, Map<String, Frame> frames) {
        if (receiverRegistered) {
            CarLog.e(TAG, "start() appelé alors que le lecteur est déjà démarré, ignoré");
            return;
        }

        this.data = data;
        this.frames = frames;
        running = true;

        registerUsbEventsReceiver();
        executor.scheduleWithFixedDelay(this::supervise, 0, SUPERVISE_PERIOD_MS, TimeUnit.MILLISECONDS);
    }

    /** Enregistre {@link #usbEventsReceiver} pour les 3 actions qu'il traite. */
    private void registerUsbEventsReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(usbEventsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(usbEventsReceiver, filter);
        }
        receiverRegistered = true;
    }

    /**
     * Soumet {@code task} à {@link #executor}, sans effet si le lecteur a été arrêté entre-temps
     * (exécuteur fermé).
     */
    private void runOnExecutor(Runnable task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            // Lecteur arrêté : rien à faire.
        }
    }

    /**
     * Watchdog, exécuté toutes les {@link #SUPERVISE_PERIOD_MS} sur {@link #executor}. Si la
     * tentative en cours a reçu des trames, elle reste valable tant que la dernière date de
     * moins de {@link #FRAME_TIMEOUT_MS} ; sinon elle dispose de {@link #listenWindowMs} depuis
     * son début. Passé ce délai, la tentative est close (déconnexion si connecté) et une
     * nouvelle est lancée aussitôt. Encadrée d'un try/catch global : une exception propagée
     * annulerait silencieusement toutes les exécutions suivantes de la tâche périodique.
     */
    private void supervise() {
        if (!running) return;

        try {
            long now = SystemClock.elapsedRealtime();

            if (attemptStartedAt != NEVER) {
                long lastFrame = lastFrameAt;
                boolean hadFrames = lastFrame >= attemptStartedAt;
                long elapsed = hadFrames ? now - lastFrame : now - attemptStartedAt;
                long window = hadFrames ? FRAME_TIMEOUT_MS : listenWindowMs(failedAttempts);
                if (elapsed < window) return;

                if (hadFrames) {
                    CarLog.e(TAG, "Watchdog : aucune trame CAN depuis " + elapsed + " ms, reconnexion");
                    failedAttempts = 0;
                } else {
                    failedAttempts++;
                    long nextWindow = listenWindowMs(failedAttempts);
                    if (nextWindow != window) {
                        CarLog.d(TAG, "Watchdog : " + failedAttempts + " tentatives sans trame CAN,"
                                + " écoute portée à " + nextWindow + " ms par tentative");
                    }
                }
            }

            disconnect();
            startAttempt();
        } catch (Exception e) {
            CarLog.e(TAG, "Erreur dans la supervision de l'adaptateur CANable", e);
        } finally {
            lastSuperviseAt = SystemClock.uptimeMillis();
        }
    }

    /**
     * Figé si aucun tour de supervision ne s'est terminé depuis {@link #STALL_TIMEOUT_MS} : le
     * fil de {@link #executor} est alors bloqué (typiquement dans un appel USB resté sans
     * réponse), et ce lecteur ne se reconnectera plus jamais seul.
     */
    @Override
    public boolean isStalled(long uptimeNow) {
        if (!running) return false;
        long since = uptimeNow - lastSuperviseAt;
        if (since < STALL_TIMEOUT_MS) return false;
        CarLog.e(TAG, "Lecteur n°" + instance + " figé : aucun tour de supervision depuis " + since + " ms");
        return true;
    }

    /** Description courte d'un périphérique USB pour les journaux (ids fabricant / produit). */
    private static String describe(UsbDevice device) {
        if (device == null) return "inconnu";
        return String.format(Locale.ROOT, "%04X:%04X %s", device.getVendorId(), device.getProductId(), device.getDeviceName());
    }

    /**
     * Durée d'écoute d'une tentative sans trame, selon le nombre de tentatives ratées qui la
     * précèdent : {@link #FRAME_TIMEOUT_MS} pour les {@link #FAST_ATTEMPTS} premières, puis
     * doublée à chaque échec jusqu'à {@link #MAX_LISTEN_WINDOW_MS} (2, 2, 2, 4, 8, 15, 15... s).
     */
    private static long listenWindowMs(int failedAttempts) {
        if (failedAttempts < FAST_ATTEMPTS) return FRAME_TIMEOUT_MS;
        int doublings = Math.min(failedAttempts - FAST_ATTEMPTS + 1, 8);
        return Math.min(FRAME_TIMEOUT_MS << doublings, MAX_LISTEN_WINDOW_MS);
    }

    /** Démarre une nouvelle tentative : horodate son début puis tente la connexion. */
    private void startAttempt() {
        attemptStartedAt = SystemClock.elapsedRealtime();
        framesSeenThisAttempt = false;
        if (failedAttempts < LOGGED_ATTEMPTS || failedAttempts % LOG_EVERY_ATTEMPTS == 0) {
            CarLog.d(TAG, "Lecteur n°" + instance + " : tentative de connexion (" + failedAttempts
                    + " sans trame avant elle, écoute " + listenWindowMs(failedAttempts) + " ms)");
        }
        connect();
    }

    /** @return {@code true} si un port est actuellement ouvert vers l'adaptateur. */
    private boolean isConnected() {
        synchronized (portLock) {
            return port != null;
        }
    }

    /**
     * Détecte l'adaptateur CANable branché, puis demande la permission USB si besoin (déclenche
     * une boîte de dialogue système, une seule fois : voir {@link #permissionRequested}) avant
     * de poursuivre vers {@link #openAndInit}. Sans effet si déjà connecté. Si aucun adaptateur
     * n'est détecté, la supervision retentera à la fin de la tentative. Exécutée sur
     * {@link #executor}.
     */
    private void connect() {
        if (!running || isConnected()) return;

        try {
            UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
            if (manager == null) {
                CarLog.e(TAG, "UsbManager indisponible sur cet appareil");
                return;
            }

            List<UsbSerialDriver> drivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager);
            if (drivers.isEmpty()) {
                if (failedAttempts == 0) {
                    CarLog.d(TAG, "Aucun adaptateur CANable détecté, en attente de branchement");
                }
                return;
            }

            UsbDevice device = drivers.get(0).getDevice();

            boolean hadPermission = manager.hasPermission(device);
            if (hadPermission || grantPermissionSilently(manager, device)) {
                if (!hadPermission) {
                    CarLog.d(TAG, "Permission USB accordée silencieusement (" + describe(device) + ")");
                }
                openAndInit(device);
                return;
            }

            if (permissionRequested) {
                CarLog.e(TAG, "Pas de permission USB pour " + describe(device)
                        + " et la demande (fenêtre système) est restée sans réponse");
                return;
            }
            permissionRequested = true;
            CarLog.e(TAG, "Demande de permission USB par fenêtre système pour " + describe(device));

            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0;
            PendingIntent permissionIntent = PendingIntent.getBroadcast(
                    context, 0, new Intent(ACTION_USB_PERMISSION), flags);
            manager.requestPermission(device, permissionIntent);
        } catch (Exception e) {
            CarLog.e(TAG, "Erreur lors de la détection de l'adaptateur CANable", e);
        }
    }

    /**
     * Accorde la permission USB sans boîte de dialogue via l'API système masquée
     * {@code UsbManager.grantPermission(UsbDevice)} (réflexion), réservée aux applications
     * privilégiées disposant de {@code MANAGE_USB} (voir privapp-permissions-carlauncher.xml).
     * En cas d'échec (permission non accordée au niveau système, API absente...), l'appelant
     * se rabat sur la demande de permission classique.
     *
     * @return {@code true} si la permission est désormais accordée.
     */
    private boolean grantPermissionSilently(UsbManager manager, UsbDevice device) {
        try {
            Method grantPermission = UsbManager.class.getMethod("grantPermission", UsbDevice.class);
            grantPermission.invoke(manager, device);
        } catch (Exception e) {
            CarLog.e(TAG, "Impossible d'accorder silencieusement la permission USB au CANable", e);
            return false;
        }
        return manager.hasPermission(device);
    }

    /**
     * Ouvre le port série de l'adaptateur, le configure et lance la séquence d'initialisation
     * SLCAN, puis démarre la lecture continue sur le thread propre de
     * {@link SerialInputOutputManager}. Exécutée sur {@link #executor}. La tentative en cours
     * est redatée à la fin de l'initialisation, pour que la durée d'écoute court à partir du
     * moment où l'adaptateur peut effectivement livrer des trames.
     *
     * @param device Adaptateur USB dont la permission vient d'être confirmée.
     */
    private void openAndInit(UsbDevice device) {
        synchronized (portLock) {
            // Vérifié sous le verrou : stop() ferme le port sous ce même verrou, un port ouvert
            // après son passage ne serait jamais refermé.
            if (!running) return;

            if (port != null) {
                CarLog.e(TAG, "openAndInit() appelé alors qu'un port est déjà ouvert, ignoré");
                return;
            }

            UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
            UsbSerialDriver driver = findDriver(manager, device);

            if (driver == null || driver.getPorts().isEmpty()) {
                CarLog.e(TAG, "Adaptateur CANable introuvable à l'ouverture");
                return;
            }

            try {
                UsbDeviceConnection connection = manager.openDevice(device);
                if (connection == null) {
                    CarLog.e(TAG, "Impossible d'ouvrir la connexion USB vers l'adaptateur CANable");
                    return;
                }

                port = driver.getPorts().get(0);
                port.open(connection);
                port.setParameters(SERIAL_BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);

                // Un reliquat de trame incomplète d'une connexion précédente ne doit pas préfixer
                // la première trame de celle-ci.
                synchronized (readBuffer) {
                    readBuffer.setLength(0);
                }

                // Séquence d'initialisation SLCAN (firmware canable-fw) : fermeture du canal,
                // 125 kbps (bus Confort, S4 : S0=10k, S1=20k, S2=50k, S3=100k, S4=125k...), mode
                // silencieux (m1, à régler canal fermé), puis ouverture. Le firmware CANable ne
                // gère pas la commande Lawicel « L » (Listen-Only) : il la rejette et le canal
                // reste fermé.
                port.write("C\r".getBytes(StandardCharsets.US_ASCII), WRITE_TIMEOUT_MS);
                Thread.sleep(50);
                port.write("S4\r".getBytes(StandardCharsets.US_ASCII), WRITE_TIMEOUT_MS);
                Thread.sleep(50);
                port.write("m1\r".getBytes(StandardCharsets.US_ASCII), WRITE_TIMEOUT_MS);
                Thread.sleep(50);
                port.write("O\r".getBytes(StandardCharsets.US_ASCII), WRITE_TIMEOUT_MS);

                // Lecteur arrêté pendant l'initialisation (ex : remplacé par le garde-fou de
                // CanBus alors qu'un appel USB ci-dessus était bloqué) : ne pas démarrer une
                // seconde lecture en parallèle du nouveau lecteur.
                if (!running) {
                    CarLog.e(TAG, "Lecteur n°" + instance + " arrêté pendant l'initialisation, port refermé");
                    closePortLocked();
                    return;
                }

                final UsbSerialPort openedPort = port;
                ioManager = new SerialInputOutputManager(port, new SerialInputOutputManager.Listener() {
                    @Override
                    public void onNewData(byte[] newData) {
                        handleNewData(newData);
                    }

                    @Override
                    public void onRunError(Exception e) {
                        // Débranchement, glitch USB, ou simple fin de lecture provoquée par notre
                        // propre déconnexion : on ne ferme que si ce port est toujours le port
                        // courant, la supervision se chargeant de la reconnexion.
                        runOnExecutor(() -> {
                            synchronized (portLock) {
                                if (port != openedPort) return;
                            }
                            CarLog.e(TAG, "Erreur de lecture du port USB CANable", e);
                            disconnect();
                        });
                    }
                });
                ioManager.start();
                connectedDevice = device;
                attemptStartedAt = SystemClock.elapsedRealtime();
                CarLog.d(TAG, "Lecteur n°" + instance + " : CANable initialisé sur le bus Confort (125kbps) en mode silencieux");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                CarLog.e(TAG, "Initialisation de l'adaptateur CANable interrompue", e);
                closePortLocked();
            } catch (Exception e) {
                CarLog.e(TAG, "Erreur d'initialisation de l'adaptateur CANable", e);
                closePortLocked();
            }
        }
    }

    /**
     * Retrouve, parmi les pilotes actuellement détectés, celui correspondant à {@code device}
     * (le pilote obtenu lors de la détection initiale n'est pas conservé tel quel, la permission
     * ayant pu être accordée de façon asynchrone entre-temps).
     */
    private UsbSerialDriver findDriver(UsbManager manager, UsbDevice device) {
        for (UsbSerialDriver driver : UsbSerialProber.getDefaultProber().findAllDrivers(manager)) {
            if (driver.getDevice().equals(device)) {
                return driver;
            }
        }
        return null;
    }

    /**
     * Referme la boucle de lecture et le port en cours. Idempotente : peut être appelée alors
     * qu'aucune connexion n'est active. Ne planifie aucune reconnexion : c'est le rôle de
     * {@link #supervise}.
     */
    private void disconnect() {
        synchronized (portLock) {
            if (ioManager != null) {
                ioManager.stop();
                ioManager = null;
            }
            connectedDevice = null;
            closePortLocked();
        }
    }

    /**
     * Accumule les octets reçus du port série et découpe le flux en lignes SLCAN complètes
     * ("\r"-terminées) à faire décoder par {@link #parseCanFrame}.
     */
    private void handleNewData(byte[] newData) {
        if (!running || newData == null || newData.length == 0) return;

        // Le firmware signale une commande rejetée par un BEL (0x07) sans "\r" : on le retire pour
        // qu'il ne préfixe pas (et ne fasse pas ignorer) la trame suivante.
        String text = new String(newData, StandardCharsets.US_ASCII).replace("\u0007", "");

        synchronized (readBuffer) {
            readBuffer.append(text);

            int index = readBuffer.indexOf("\r");
            while (index != -1) {
                String frame = readBuffer.substring(0, index);
                readBuffer.delete(0, index + 1);

                parseCanFrame(frame);

                index = readBuffer.indexOf("\r");
            }
        }
    }

    /**
     * Décode une ligne SLCAN reçue (trame standard "t..." ou étendue "T...") et route l'id +
     * les données vers le {@link Frame} correspondant via {@link #dispatchFrame}. Les autres
     * types de lignes (accusés de réception, erreurs bus...) sont ignorés. Toute ligne dont le
     * format ne correspond pas à celui attendu (longueur, DLC invalide) est ignorée
     * silencieusement plutôt que de lever une exception, le bus pouvant occasionnellement
     * livrer des trames tronquées. Seule une trame valide nourrit le watchdog
     * ({@link #lastFrameAt}) : un adaptateur qui ne renvoie que des acquittements ou des refus
     * n'est pas considéré vivant.
     */
    private void parseCanFrame(String frameHex) {
        if (frameHex.isEmpty()) return;

        int idLength;
        switch (frameHex.charAt(0)) {
            case 't':
                idLength = 3;
                break;
            case 'T':
                idLength = 8;
                break;
            default:
                return;
        }

        if (frameHex.length() < idLength + 2) return;

        String id = frameHex.substring(1, 1 + idLength).toUpperCase(Locale.ROOT);
        int dlc = Character.digit(frameHex.charAt(1 + idLength), 16);
        if (dlc < 0 || dlc > 8) return;

        int dataStart = idLength + 2;
        int dataEnd = dataStart + dlc * 2;
        if (frameHex.length() < dataEnd) return;

        lastFrameAt = SystemClock.elapsedRealtime();
        if (!framesSeenThisAttempt) {
            framesSeenThisAttempt = true;
            CarLog.d(TAG, "Lecteur n°" + instance + " : trames CAN reçues");
        }
        dispatchFrame(id, frameHex.substring(dataStart, dataEnd));
    }

    /**
     * Route une trame décodée vers le {@link Frame} en charge de son id, s'il en existe un pour
     * le véhicule ciblé. Le décodage ({@link Frame#parse}) est encadré d'un garde-fou : une
     * trame malformée ou un bug de décodage ne doit jamais interrompre la lecture des trames
     * suivantes.
     */
    private void dispatchFrame(String id, String dataHex) {
        // Toutes les trames, décodées ou non, passent par le sniffer (inactif hors séance)
        CanSniffer.onFrame(id, dataHex);

        Frame frame = frames.get(id);
        if (frame == null) return;

        try {
            frame.parse(dataHex, data);
        } catch (Exception e) {
            CarLog.e(TAG, "Erreur de décodage de la trame CAN " + id, e);
        }
    }

    /**
     * Arrête définitivement le lecteur : désenregistre le récepteur d'évènements USB, arrête la
     * supervision, ferme la connexion en cours s'il y en a une et libère le thread de gestion.
     * Sûre à appeler à tout moment (voir {@link CanReader#stop}).
     */
    @Override
    public void stop() {
        running = false;

        if (receiverRegistered) {
            try {
                context.unregisterReceiver(usbEventsReceiver);
            } catch (IllegalArgumentException e) {
                // Receiver déjà désenregistré : sans effet, on l'ignore.
            }
            receiverRegistered = false;
        }

        // Annule la supervision périodique et toute tâche en attente (et interrompt une attente
        // interruptible en cours).
        executor.shutdownNow();

        // La fermeture du port prend portLock, que le fil de l'exécuteur peut tenir indéfiniment
        // s'il est bloqué dans un appel USB : elle se fait sur un fil jetable pour ne jamais
        // bloquer l'appelant (thread principal, ou garde-fou de CanBus qui remplace ce lecteur).
        Thread closer = new Thread(this::disconnect, "CanableReader-" + instance + "-close");
        closer.setDaemon(true);
        closer.start();
        CarLog.d(TAG, "Lecteur n°" + instance + " arrêté");
    }

    /**
     * Ferme le port série s'il est ouvert, en journalisant sans propager une éventuelle erreur.
     * Doit être appelée avec {@link #portLock} tenu.
     */
    private void closePortLocked() {
        if (port == null) return;

        try {
            port.close();
        } catch (IOException e) {
            CarLog.e(TAG, "Erreur à la fermeture du port USB CANable", e);
        } finally {
            port = null;
        }
    }
}
