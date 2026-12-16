package com.rguilbeau.carlauncher.service.telemetry.canbus;

import android.os.SystemClock;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.FrameResolver;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;
import com.rguilbeau.carlauncher.service.telemetry.canbus.reader.CanReader;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Point d'entrée du sous-système CAN : résout au démarrage les décodeurs {@link Frame}
 * disponibles pour le véhicule ciblé (via {@link FrameResolver}), puis démarre la lecture du bus
 * via un {@link CanReader} créé par la fabrique fournie. Les résultats du décodage sont exposés
 * au fil de l'eau dans {@link #getData()}.
 * <p>
 * Garde-fou : le watchdog du lecteur tourne sur le même fil que ses appels USB, et un appel USB
 * resté sans réponse (bus USB coupé pendant une veille profonde) le fige avec eux. Un fil
 * séparé ({@link #guard}) vérifie donc toutes les {@link #GUARD_PERIOD_MS} que le lecteur est
 * toujours vivant ({@link CanReader#isStalled}) et, sinon, le remplace par un lecteur neuf
 * ({@link #restartReader}). Le lecteur est aussi recréé à chaque rallumage de l'écran
 * (voir {@code TelemetryService}), pour ne rien garder de son état d'avant la veille.
 * {@link #data} est conservé d'un lecteur à l'autre : les abonnés ne voient rien du changement.
 * </p>
 */
public class CanBus {

    /** Tag utilisé pour l'identification des messages de journalisation de cette classe. */
    private static final String TAG = "CanBus";

    /** Période de la vérification du lecteur par {@link #guard}. */
    private static final long GUARD_PERIOD_MS = 5000;

    /** Décodeurs disponibles pour le véhicule ciblé, indexés par id de trame CAN. */
    private final Map<String, Frame> frames;

    /** Snapshot observable de l'état du véhicule, mis à jour par les décodeurs de {@link #frames}. */
    private final VehicleData data;

    /** Fabrique des lecteurs : un neuf à chaque (re)démarrage. */
    private final Supplier<CanReader> readerFactory;

    /**
     * Fil du garde-fou : vérification périodique du lecteur et redémarrages. Les redémarrages
     * passent tous par lui, ce qui les sérialise et n'immobilise jamais l'appelant.
     */
    private final ScheduledExecutorService guard = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "CanBus-guard");
        t.setDaemon(true);
        return t;
    });

    /** Délai minimal entre deux redémarrages demandés ({@link #restartReader}). */
    private static final long RESTART_DEBOUNCE_MS = 5000;

    /** {@link SystemClock#uptimeMillis} du dernier redémarrage, 0 si aucun. Accédé sur {@link #guard}. */
    private long lastRestartAt;

    /** Lecteur courant, ou {@code null} hors démarrage. */
    private CanReader reader;

    /** Évite un double appel à {@link CanReader#start}/{@link CanReader#stop} en cas d'appel en double. */
    private boolean started;

    /**
     * @param readerFactory Crée la source de trames CAN à utiliser (ex : {@code CanableReader}),
     *                      appelée au démarrage puis à chaque redémarrage du lecteur.
     * @param targetVehicle Véhicule pour lequel résoudre les décodeurs de trames.
     */
    public CanBus(Supplier<CanReader> readerFactory, Vehicle targetVehicle) {
        this.frames = FrameResolver.resolve(targetVehicle);
        this.readerFactory = readerFactory;
        this.data = new VehicleData();
    }

    /**
     * @return Les données du véhicule, à observer via leurs {@code Property}.
     */
    public synchronized VehicleData getData() {
        return this.data;
    }

    /**
     * Démarre la lecture du bus CAN et le garde-fou. Sans effet si déjà démarré.
     */
    public synchronized void start() {
        if (started) {
            CarLog.e(TAG, "start() appelé alors que le CanBus est déjà démarré, ignoré");
            return;
        }
        started = true;
        reader = readerFactory.get();
        reader.start(this.data, this.frames);
        guard.scheduleWithFixedDelay(this::checkReader, GUARD_PERIOD_MS, GUARD_PERIOD_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Remplace le lecteur courant par un neuf, de façon asynchrone (sur {@link #guard}). Une
     * demande arrivée moins de {@link #RESTART_DEBOUNCE_MS} après le dernier redémarrage est
     * ignorée (au réveil, contact mis et écran rallumé arrivent presque ensemble).
     *
     * @param reason Motif, journalisé.
     */
    /**
     * @return L'état du lecteur courant en une ligne (diagnostic)
     */
    public synchronized String describeState() {
        if (!started || reader == null) return "CanBus non démarré";
        return reader.describeState();
    }

    public void restartReader(String reason) {
        try {
            guard.execute(() -> {
                long now = SystemClock.uptimeMillis();
                if (lastRestartAt != 0 && now - lastRestartAt < RESTART_DEBOUNCE_MS) {
                    CarLog.d(TAG, "Redémarrage du lecteur CAN (" + reason + ") ignoré : déjà fait il y a "
                            + (now - lastRestartAt) + " ms");
                    return;
                }
                doRestartReader(reason);
            });
        } catch (RejectedExecutionException e) {
            // CanBus arrêté : rien à faire.
        }
    }

    /** Vérification périodique du garde-fou, sur {@link #guard}. */
    private void checkReader() {
        try {
            CanReader current;
            synchronized (this) {
                current = reader;
            }
            if (current != null && current.isStalled(SystemClock.uptimeMillis())) {
                doRestartReader("lecteur figé (watchdog bloqué)");
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Erreur dans le garde-fou du lecteur CAN", e);
        }
    }

    /**
     * Arrête le lecteur courant (sans attendre qu'il libère l'USB, voir {@link CanReader#stop})
     * puis en démarre un neuf sur les mêmes {@link #data}. Exécutée sur {@link #guard}.
     */
    private synchronized void doRestartReader(String reason) {
        if (!started) return;
        CarLog.e(TAG, "Redémarrage du lecteur CAN : " + reason);
        lastRestartAt = SystemClock.uptimeMillis();
        try {
            reader.stop();
        } catch (Exception e) {
            CarLog.e(TAG, "Erreur à l'arrêt de l'ancien lecteur CAN", e);
        }
        reader = readerFactory.get();
        reader.start(this.data, this.frames);
    }

    /**
     * Arrête la lecture du bus CAN et le garde-fou. Sans effet si non démarré.
     */
    public synchronized void stop() {
        if (!started) return;
        started = false;
        guard.shutdownNow();
        reader.stop();
        reader = null;
    }
}
