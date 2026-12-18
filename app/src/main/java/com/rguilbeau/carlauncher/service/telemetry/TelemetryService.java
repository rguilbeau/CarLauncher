package com.rguilbeau.carlauncher.service.telemetry;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import com.rguilbeau.carlauncher.repository.CarFuelRepository;
import com.rguilbeau.carlauncher.service.telemetry.canbus.CanBus;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;
import com.rguilbeau.carlauncher.service.telemetry.canbus.qf.DemistAcKeeper;
import com.rguilbeau.carlauncher.service.telemetry.canbus.qf.QfClimCommand;
import com.rguilbeau.carlauncher.service.telemetry.canbus.reader.canable.CanableReader;
import com.rguilbeau.carlauncher.service.telemetry.canbus.reader.simulator.ReaderSimulatorPeugeot407;
import com.rguilbeau.carlauncher.service.telemetry.canbus.sniffer.CanSniffer;
import com.rguilbeau.carlauncher.service.telemetry.canbus.sniffer.CanSnifferReceiver;
import com.rguilbeau.carlauncher.utils.DeviceEnvironment;
import com.rguilbeau.carlauncher.utils.PowerDiagnostics;
import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.utils.root.RootTcpClient;

import java.util.function.Consumer;

/**
 * Service d'arrière-plan exposant les données du bus CAN du véhicule (vitesse, RPM, contact,
 * kilométrage) sous forme de {@link Property} observables, via {@link #getData()}.
 * <p>
 * Utilisation : lier ce service ({@code bindService}), puis par exemple
 * {@code getData().rpm.bind(this::onRpmChanged)} (voir {@link Property} pour le thread
 * d'exécution des observateurs et les précautions de désabonnement).
 * </p>
 */
public class TelemetryService extends Service {

    /** Tag utilisé pour l'identification des messages de journalisation de cette classe. */
    private static final String TAG = "TelemetryService";

    /** Interface de communication remise aux composants clients lors du binding. */
    private final IBinder binder = new LocalBinder();

    /**
     * Données de repli retournées par {@link #getData()} si {@link #canBus} n'a pas pu être
     * initialisé (ex: erreur au démarrage) : évite un {@code NullPointerException} côté
     * appelants, au prix de valeurs qui ne seront jamais mises à jour.
     */
    private final VehicleData fallbackData = new VehicleData();

    /** Point d'entrée du sous-système CAN, {@code null} tant que {@link #onCreate} n'a pas réussi. */
    private CanBus canBus;

    /** Production : lecteur CANable réel, sinon simulateur (voir {@link #onCreate}). */
    private final boolean prod = DeviceEnvironment.isProd();

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Instantanés de l'état au réveil (+5 s, +20 s) : lecteur CAN, USB, état QF. */
    private final Runnable wakeSnapshot5 = () -> logWakeSnapshot(5);
    private final Runnable wakeSnapshot20 = () -> logWakeSnapshot(20);

    /**
     * Contact coupé : QF note l'appli du dessus et, si c'est Maps (souvent le cas avec la carte
     * embarquée, sa tâche étant la plus récente après un geste), la relance en plein écran au
     * réveil. Le démon efface ce relevé (navi_activity_before_sleep), après celui de QF.
     */
    private final Runnable blockNaviRestore = () -> RootTcpClient.getInstance().send("NO_NAVI_RESTORE");

    /** Dernier état du contact reçu de QF (ACC_ON / ACC_OFF). */
    private boolean accOn = true;

    /**
     * Écran noir (incident du 2026-12-13) : après un redémarrage de la tablette contact coupé, la
     * mise du contact rallume le rétroéclairage mais laisse Android en veille (QF croit être déjà
     * réveillé), jusqu'à l'appui d'une touche. Pour l'instant on ne fait que le constater (pas de
     * réveil forcé : on garde les conditions de la panne pour l'observer).
     */
    private final Runnable wakeGuard = () -> {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (!accOn || pm == null || pm.isInteractive()) return;
        CarLog.w(TAG, "Contact mis mais Android toujours en veille (écran noir) ; "
                + PowerDiagnostics.qfState(this));
        RootTcpClient.getInstance().send("MARK|écran noir détecté : Android en veille contact mis");
    };

    /** Récepteur des commandes adb du {@link CanSniffer} (rétro-ingénierie du bus). */
    private CanSnifferReceiver snifferReceiver;

    /** Rallume l'A/C à l'entrée en désembuage avant (voir {@link DemistAcKeeper}). */
    private final DemistAcKeeper demistAcKeeper =
            new DemistAcKeeper(() -> {
                CarLog.d(TAG, "Désembuage avant avec A/C coupée : rallumage de l'A/C");
                QfClimCommand.setAcOn(this, true);
            });

    /**
     * Envoie le niveau de carburant en base à chaque changement, sans filtre (voir
     * {@link CarFuelRepository}). Property ne notifie que les vrais changements.
     */
    private final Consumer<Integer> fuelLevelRecorder = level -> CarFuelRepository.get().setLevel(level);

    /** Fournit l'instance du service aux composants clients lors du binding. */
    public class LocalBinder extends Binder {

        /**
         * @return L'instance courante de {@link TelemetryService}.
         */
        public TelemetryService getService() {
            return TelemetryService.this;
        }
    }

    /**
     * Invoquée lorsqu'un autre composant veut se lier (bind) à ce service.
     *
     * @param intent L'intention utilisée pour se lier.
     * @return L'interface IBinder pour communiquer avec le service.
     */
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    /**
     * Initialise le service : résout les décodeurs de trames pour le véhicule ciblé et démarre
     * la lecture du bus CAN — sur adaptateur CANable réel en production
     * ({@link DeviceEnvironment#isProd()}), sur {@link ReaderSimulatorPeugeot407} sinon (device
     * de dev/test, cas par défaut).
     */
    @Override
    public void onCreate() {
        super.onCreate();

        // onCreate() s'exécute sur le thread principal : une exception non interceptée ici
        // tuerait le processus entier. On l'isole pour que l'app reste utilisable même sans
        // télémétrie CAN (adaptateur absent, erreur matérielle...).
        try {
            canBus = new CanBus(() -> prod
                    ? new CanableReader(this)
                    : new ReaderSimulatorPeugeot407(this), Vehicle.PEUGEOT_407);
            canBus.getData().clim.bind(demistAcKeeper);
            canBus.getData().fuelLevel.bind(fuelLevelRecorder);
            canBus.start();
            CarLog.d(TAG, "CanBus started (" + (prod ? "CanableReader" : "ReaderSimulatorPeugeot407") + ")");
        } catch (Exception e) {
            CarLog.e(TAG, "Échec du démarrage du CanBus", e);
        }

        try {
            snifferReceiver = CanSnifferReceiver.register(this);
        } catch (Exception e) {
            CarLog.e(TAG, "Échec de l'enregistrement du récepteur du sniffer CAN", e);
        }

        IntentFilter powerFilter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        powerFilter.addAction(Intent.ACTION_SCREEN_OFF);
        powerFilter.addAction(PowerDiagnostics.ACTION_ACC_ON);
        powerFilter.addAction(PowerDiagnostics.ACTION_ACC_OFF);
        powerFilter.addAction(PowerDiagnostics.ACTION_HEADLIGHT);
        registerReceiver(powerReceiver, powerFilter);
    }

    /**
     * Repères du « bug de l'écran noir » dans les journaux : écran éteint / rallumé, contact
     * coupé / mis et phares (diffusés par le framework QF), avec l'état QF à chaque fois (voir
     * {@link PowerDiagnostics}). Au rallumage de l'écran et au contact mis, recrée le lecteur
     * CANable : rien ne doit rester de son état d'avant la veille (port USB disparu pendant la
     * veille, fil éventuellement figé ; deux demandes rapprochées n'en font qu'une, voir
     * {@link CanBus#restartReader}). Le simulateur (hors production) n'est pas recréé : ce serait
     * interrompre sa routine.
     */
    private final BroadcastReceiver powerReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            switch (action) {
                case Intent.ACTION_SCREEN_OFF:
                    CarLog.i(TAG, "Écran éteint : " + PowerDiagnostics.qfState(context));
                    break;
                case Intent.ACTION_SCREEN_ON:
                    CarLog.i(TAG, "Écran rallumé : " + PowerDiagnostics.qfState(context));
                    if (prod && canBus != null) canBus.restartReader("écran rallumé");
                    handler.removeCallbacks(wakeSnapshot5);
                    handler.removeCallbacks(wakeSnapshot20);
                    handler.postDelayed(wakeSnapshot5, 5000);
                    handler.postDelayed(wakeSnapshot20, 20000);
                    break;
                case PowerDiagnostics.ACTION_ACC_OFF:
                    PowerDiagnostics.onAcc(context, false);
                    accOn = false;
                    handler.removeCallbacks(wakeGuard);
                    if (prod) {
                        // Deux fois : le relevé de QF suit de près la coupure, mais par sécurité
                        handler.removeCallbacks(blockNaviRestore);
                        handler.postDelayed(blockNaviRestore, 3000);
                        handler.postDelayed(blockNaviRestore, 12000);
                    }
                    break;
                case PowerDiagnostics.ACTION_ACC_ON:
                    PowerDiagnostics.onAcc(context, true);
                    accOn = true;
                    if (prod && canBus != null) canBus.restartReader("contact mis");
                    if (prod) {
                        // Normalement Android est déjà réveillé quand QF annonce le contact : marge de 3 s
                        handler.removeCallbacks(wakeGuard);
                        handler.postDelayed(wakeGuard, 3000);
                        handler.postDelayed(wakeGuard, 8000);
                    }
                    break;
                case PowerDiagnostics.ACTION_HEADLIGHT:
                    CarLog.i(TAG, "Phares " + (intent.getBooleanExtra(PowerDiagnostics.EXTRA_HEADLIGHT, false)
                            ? "allumés" : "éteints") + " (QF) : " + PowerDiagnostics.qfState(context));
                    break;
                default:
                    break;
            }
        }
    };

    /**
     * Journalise l'état au réveil : lecteur CAN (CANable ouvert, dernière trame), périphériques USB
     * vus par Android et état QF. Le démon root tient en parallèle son propre instantané (journal
     * système).
     */
    private void logWakeSnapshot(int seconds) {
        StringBuilder usb = new StringBuilder();
        try {
            UsbManager manager = (UsbManager) getSystemService(USB_SERVICE);
            if (manager != null) {
                for (UsbDevice d : manager.getDeviceList().values()) {
                    usb.append(String.format("%04X:%04X ", d.getVendorId(), d.getProductId()));
                }
            }
        } catch (Exception e) {
            usb.append("? ");
        }
        CarLog.i(TAG, "État au réveil (+" + seconds + " s) : CAN " + (canBus != null ? canBus.describeState() : "absent")
                + " ; USB [" + usb.toString().trim() + "] ; " + PowerDiagnostics.qfState(this));
    }

    /**
     * @return Les données du véhicule à observer via leurs {@code Property} (ex:
     *         {@code getData().rpm.bind(...)}). Ne retourne jamais {@code null} : si le bus
     *         CAN n'a pas pu démarrer, retourne un {@link VehicleData} figé à ses valeurs par
     *         défaut.
     */
    public VehicleData getData() {
        return canBus != null ? canBus.getData() : fallbackData;
    }

    /**
     * Nettoie les ressources et arrête la lecture du bus CAN à la destruction du service.
     */
    @Override
    public void onDestroy() {
        super.onDestroy();
        unregisterReceiver(powerReceiver);
        handler.removeCallbacksAndMessages(null);
        if (snifferReceiver != null) {
            unregisterReceiver(snifferReceiver);
            snifferReceiver = null;
        }
        CanSniffer.stop();
        if (canBus != null) {
            canBus.getData().clim.unbind(demistAcKeeper);
            canBus.getData().fuelLevel.unbind(fuelLevelRecorder);
            canBus.stop();
            CarLog.d(TAG, "CanBus stopped");
        }
    }
}
