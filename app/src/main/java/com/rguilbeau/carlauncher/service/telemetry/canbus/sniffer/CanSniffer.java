package com.rguilbeau.carlauncher.service.telemetry.canbus.sniffer;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Analyseur de bus CAN pour la rétro-ingénierie des trames (mode développeur).
 * <p>
 * Reçoit toutes les trames lues sur le bus (y compris celles qu'aucun {@code Frame} ne décode),
 * sans jamais rien émettre. Une séance se déroule en deux temps :
 * <ol>
 *     <li><b>Apprentissage</b> (quelques secondes, sans toucher à rien) : repère, pour chaque id,
 *     les bits qui changent tout seuls (régime, compteurs, horloges...) afin de les masquer ;</li>
 *     <li><b>Observation</b> : chaque changement de bits non masqués est écrit dans logcat sous le
 *     tag {@value #LOG_TAG} (ligne {@code CHG}), ainsi que les ids apparus après l'apprentissage
 *     (ligne {@code NEW}).</li>
 * </ol>
 * Toutes les trames sont aussi enregistrées dans un fichier au format candump
 * ({@code files/can_capture/}), avec les repères ({@code MARK}) posés pendant la séance.
 * </p>
 * <p>
 * Pilotage par adb : voir {@link CanSnifferReceiver}.
 * </p>
 */
public final class CanSniffer {

    /**
     * Tag logcat du flux d'analyse (lu en direct avec {@code adb logcat -s CanSniffer}).
     */
    public static final String LOG_TAG = "CanSniffer";

    /**
     * Durée d'apprentissage par défaut des bits qui changent tout seuls.
     */
    public static final long DEFAULT_LEARN_MS = 15000L;

    /**
     * Ligne de changement destinée à l'écran du sniffer.
     */
    public interface Listener {
        void onLine(String line);
    }

    private enum Phase { IDLE, LEARNING, WATCHING }

    private static final Object lock = new Object();
    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();

    /** Dernières données reçues par id. */
    private static final Map<String, int[]> lastData = new HashMap<>();
    /** Bits ayant changé pendant l'apprentissage (masqués ensuite), par id. */
    private static final Map<String, int[]> noiseMask = new HashMap<>();

    private static volatile Phase phase = Phase.IDLE;
    private static long startTime;
    private static long learnUntil;
    private static long frameCount;
    @Nullable
    private static BufferedWriter captureWriter;
    @Nullable
    private static File captureFile;

    private CanSniffer() {
    }

    /**
     * Démarre une séance : remet l'analyse à zéro, ouvre un nouveau fichier de capture et lance
     * l'apprentissage.
     *
     * @param context Contexte, pour le dossier de capture.
     * @param learnMs Durée d'apprentissage (ms) pendant laquelle il ne faut toucher à rien.
     */
    public static void start(Context context, long learnMs) {
        synchronized (lock) {
            closeCapture();
            lastData.clear();
            noiseMask.clear();
            frameCount = 0;
            startTime = SystemClock.elapsedRealtime();
            learnUntil = startTime + learnMs;

            File dir = new File(context.getFilesDir(), "can_capture");
            if (!dir.exists() && !dir.mkdirs()) {
                CarLog.e(LOG_TAG, "Impossible de créer " + dir);
            }
            String name = "capture_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date()) + ".log";
            captureFile = new File(dir, name);
            try {
                captureWriter = new BufferedWriter(new FileWriter(captureFile));
            } catch (IOException e) {
                captureWriter = null;
                CarLog.e(LOG_TAG, "Impossible d'ouvrir le fichier de capture", e);
            }
            phase = Phase.LEARNING;
        }
        emit("START apprentissage " + learnMs / 1000 + " s : ne touchez à rien. Capture : "
                + (captureFile != null ? captureFile.getAbsolutePath() : "aucune"));
    }

    /**
     * Arrête la séance et ferme le fichier de capture.
     */
    public static void stop() {
        String summary;
        synchronized (lock) {
            if (phase == Phase.IDLE) return;
            phase = Phase.IDLE;
            summary = "STOP " + frameCount + " trames, " + lastData.size() + " ids. Capture : "
                    + (captureFile != null ? captureFile.getAbsolutePath() : "aucune");
            closeCapture();
        }
        emit(summary);
    }

    /**
     * Pose un repère (action faite sur le véhicule) dans le flux et dans la capture.
     */
    public static void mark(String label) {
        synchronized (lock) {
            writeCapture("# MARK " + label);
        }
        emit("MARK " + label);
    }

    /**
     * Écrit l'état courant des ids demandés (tous si {@code ids} est vide) : utile pour lire la
     * valeur d'un champ à un instant donné.
     *
     * @param ids Ids séparés par des virgules (ex : « 1D0,1E3 »), ou null / vide pour tous.
     */
    public static void snapshot(@Nullable String ids) {
        StringBuilder out = new StringBuilder();
        synchronized (lock) {
            for (Map.Entry<String, int[]> entry : lastData.entrySet()) {
                if (ids != null && !ids.isEmpty() && !("," + ids.toUpperCase(Locale.ROOT) + ",").contains("," + entry.getKey() + ",")) {
                    continue;
                }
                out.append("SNAP ").append(entry.getKey()).append(' ').append(toHex(entry.getValue()))
                        .append(" | ").append(toBinary(entry.getValue())).append('\n');
            }
        }
        for (String line : out.toString().split("\n")) {
            if (!line.isEmpty()) emit(line);
        }
    }

    /**
     * @return true si une séance est en cours.
     */
    public static boolean isRunning() {
        return phase != Phase.IDLE;
    }

    public static void addListener(Listener listener) {
        listeners.add(listener);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /**
     * Reçoit une trame du bus (appelée par le lecteur pour chaque trame, avant le décodage).
     * Ne fait rien hors séance.
     *
     * @param id      Id de la trame (hexadécimal, majuscules).
     * @param dataHex Données de la trame (hexadécimal).
     */
    public static void onFrame(String id, String dataHex) {
        if (phase == Phase.IDLE) return;

        String line = null;
        synchronized (lock) {
            if (phase == Phase.IDLE) return;
            long now = SystemClock.elapsedRealtime();
            frameCount++;
            writeCapture(String.format(Locale.ROOT, "(%.3f) can0 %s#%s", (now - startTime) / 1000.0, id, dataHex));

            int[] data = parseHex(dataHex);
            int[] previous = lastData.put(id, data);

            if (phase == Phase.LEARNING) {
                if (previous != null) {
                    int[] mask = noiseMask.get(id);
                    if (mask == null) {
                        mask = new int[8];
                        noiseMask.put(id, mask);
                    }
                    for (int i = 0; i < Math.min(8, Math.min(data.length, previous.length)); i++) {
                        mask[i] |= data[i] ^ previous[i];
                    }
                }
                if (now >= learnUntil) {
                    phase = Phase.WATCHING;
                    line = "READY " + lastData.size() + " ids appris, " + countNoisyIds() + " avec des bits masqués. À vous !";
                }
            } else if (previous == null) {
                line = "NEW " + id + " " + toHex(data);
            } else {
                line = describeChange(id, previous, data);
            }
        }
        if (line != null) emit(line);
    }

    /**
     * @return La ligne {@code CHG} décrivant les bits non masqués qui ont changé, ou null si rien.
     */
    @Nullable
    private static String describeChange(String id, int[] previous, int[] data) {
        int[] mask = noiseMask.get(id);
        StringBuilder bytes = new StringBuilder();
        int length = Math.min(8, Math.min(previous.length, data.length));
        for (int i = 0; i < length; i++) {
            int changed = (previous[i] ^ data[i]) & ~(mask != null ? mask[i] : 0);
            if (changed == 0) continue;
            bytes.append(String.format(Locale.ROOT, " B%d %02X>%02X [", i, previous[i], data[i]));
            for (int bit = 7; bit >= 0; bit--) {
                if ((changed & (1 << bit)) != 0) {
                    bytes.append('b').append(bit).append((data[i] & (1 << bit)) != 0 ? "+" : "-").append(' ');
                }
            }
            bytes.setLength(bytes.length() - 1);
            bytes.append(']');
        }
        if (bytes.length() == 0 && previous.length == data.length) return null;
        return "CHG " + id + bytes + " | " + toHex(data);
    }

    private static int countNoisyIds() {
        int count = 0;
        for (int[] mask : noiseMask.values()) {
            for (int b : mask) {
                if (b != 0) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private static void emit(String line) {
        Log.i(LOG_TAG, line);
        for (Listener listener : listeners) {
            listener.onLine(line);
        }
    }

    private static void writeCapture(String line) {
        if (captureWriter == null) return;
        try {
            captureWriter.write(line);
            captureWriter.newLine();
        } catch (IOException e) {
            CarLog.e(LOG_TAG, "Erreur d'écriture de la capture", e);
            closeCapture();
        }
    }

    private static void closeCapture() {
        if (captureWriter == null) return;
        try {
            captureWriter.close();
        } catch (IOException e) {
            CarLog.e(LOG_TAG, "Erreur de fermeture de la capture", e);
        }
        captureWriter = null;
    }

    private static int[] parseHex(String hex) {
        int[] bytes = new int[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }

    private static String toHex(int[] data) {
        StringBuilder out = new StringBuilder();
        for (int b : data) {
            if (out.length() > 0) out.append(' ');
            out.append(String.format(Locale.ROOT, "%02X", b));
        }
        return out.toString();
    }

    private static String toBinary(int[] data) {
        StringBuilder out = new StringBuilder();
        for (int b : data) {
            if (out.length() > 0) out.append(' ');
            String bits = Integer.toBinaryString(b);
            out.append("00000000".substring(bits.length())).append(bits);
        }
        return out.toString();
    }
}
