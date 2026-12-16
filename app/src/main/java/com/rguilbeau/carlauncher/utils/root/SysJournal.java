package com.rguilbeau.carlauncher.utils.root;

import android.system.Os;
import android.system.StructStat;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Journal système du « bug de l'écran noir », tenu par le démon root (il survit à la veille et à la
 * tuerie des applis par QF avant la veille).
 * <p>
 * Écrit dans le dossier des journaux de CarLauncher ({@code files/Logs/system-AAAA-MM-JJ.log}) :
 * l'export des journaux (Paramètres › Développeur) le joint automatiquement, et le nettoyage des
 * vieux journaux de l'application le supprime avec les autres. Contient :
 * </p>
 * <ul>
 *     <li>les lignes utiles de logcat : séquence de veille / réveil QF (ACC, QFSleepWakeup,
 *     DefaultMcuStateListener : tueries d'applis, mode USB, rétroéclairage), USB, démarrages et
 *     morts de CarLauncher et de Maps ;</li>
 *     <li>les lignes utiles du noyau : entrée / sortie de veille, branchement USB, redémarrage de
 *     logd ;</li>
 *     <li>des instantanés (rétroéclairage QF et sysfs, contact, USB) à la coupure du contact et au
 *     réveil (+0, +5, +20 s) ;</li>
 *     <li>les repères envoyés par l'application (bouton « Signaler un incident »).</li>
 * </ul>
 * logcat est relancé dès qu'il s'arrête : au réveil, logd redémarre parfois (« logd will reinit
 * by reboot:systemtime changed »), ce qui le coupe.
 */
final class SysJournal {

    private static final String TAG = "CarLauncherRoot";

    private static final File DIR = new File("/data/data/com.rguilbeau.carlauncher/files/Logs");

    /** Taille maximale d'un fichier du jour : au-delà, plus rien n'est écrit ce jour-là. */
    private static final long MAX_FILE_BYTES = 8L * 1024 * 1024;

    /** Lignes de logcat gardées (le reste est ignoré). */
    private static final Pattern LOGCAT_KEEP = Pattern.compile(
            " (ACC|DefaultMcuStateListener|QFSleepWakeup|QFKeyPolicy|QFBacklight|UsbHostManager|UsbPortManager"
                    + "|UsbDeviceManager|SleepSession)\\s*:"
                    + "|QFSleepWakeup"
                    + "|(am_proc_start|am_proc_died|am_kill|Force removing|FATAL EXCEPTION|ANR in|START u0).*"
                    + "(com\\.rguilbeau\\.carlauncher|com\\.google\\.android\\.apps\\.maps)");

    /** Lignes de logcat écartées même si elles correspondent (bruit). */
    private static final Pattern LOGCAT_DROP = Pattern.compile("mcu_services|CarLauncherRoot");

    /** Lignes du noyau gardées. */
    private static final Pattern KMSG_KEEP = Pattern.compile(
            "PM: |Freezing of tasks|wakeup source|aborting suspend|logd will reinit"
                    + "|usb \\S+: (new .*USB device|USB disconnect)|Restarting system|reboot");

    private static final Pattern ACC_ON = Pattern.compile("onAccOnOffChange isAccON: true");
    private static final Pattern ACC_OFF = Pattern.compile("onAccOnOffChange isAccON: false");

    private static final SimpleDateFormat DAY = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    private static final SimpleDateFormat TIME = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);

    private static final ScheduledExecutorService SNAPSHOTS = Executors.newSingleThreadScheduledExecutor();

    private static Writer writer;
    /** Dernière ligne du noyau écrite, et nombre de répétitions identiques ignorées depuis. */
    private static String lastKmsg;
    private static int kmsgRepeats;
    private static String writerDay;
    private static File writerFile;

    private SysJournal() {
    }

    /**
     * Démarre la lecture de logcat et du noyau (fils en arrière-plan).
     */
    static void start() {
        write("--- Démon root démarré ---");
        Thread logcat = new Thread(SysJournal::logcatLoop, "SysJournal-logcat");
        logcat.setDaemon(true);
        logcat.start();
        Thread kmsg = new Thread(SysJournal::kmsgLoop, "SysJournal-kmsg");
        kmsg.setDaemon(true);
        kmsg.start();
    }

    /**
     * Repère envoyé par l'application ({@code MARK|texte}).
     */
    static void mark(String text) {
        write("=== REPÈRE : " + text + " ===");
        snapshot("repère");
    }

    /**
     * Ligne libre (ex : action du démon sur la veille).
     */
    static void note(String text) {
        write(text);
    }

    // ---------------------------------------------------------------------------------------------
    // logcat
    // ---------------------------------------------------------------------------------------------

    private static void logcatLoop() {
        String since = null;
        while (true) {
            try {
                String cmd = "logcat -v threadtime -b main,system,events,crash "
                        + (since != null ? "-T '" + since + "'" : "-T 1");
                Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (line.length() > 18 && Character.isDigit(line.charAt(0))) since = line.substring(0, 18);
                        if (!LOGCAT_KEEP.matcher(line).find() || LOGCAT_DROP.matcher(line).find()) continue;
                        writeRaw(line);
                        if (ACC_ON.matcher(line).find()) {
                            for (int s : new int[]{0, 5, 20}) {
                                SNAPSHOTS.schedule(() -> snapshot("contact mis +" + s + " s"), s, TimeUnit.SECONDS);
                            }
                        } else if (ACC_OFF.matcher(line).find()) {
                            SNAPSHOTS.execute(() -> snapshot("contact coupé"));
                            // Après la demande de veille (≈ +26 s), avant le redémarrage par le MCU
                            // (≈ +75 s) : ce qui empêche la suspension
                            long offAt = System.currentTimeMillis();
                            for (int s : new int[]{35, 50}) {
                                SNAPSHOTS.schedule(() -> wakeLocks(s, offAt), s, TimeUnit.SECONDS);
                            }
                        }
                    }
                }
                p.destroy();
                write("(logcat arrêté : relance)");
            } catch (Throwable t) {
                Log.e(TAG, "SysJournal logcat", t);
            }
            sleepQuietly(1000);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Noyau
    // ---------------------------------------------------------------------------------------------

    private static void kmsgLoop() {
        while (true) {
            // Enregistrements « prio,seq,horodatage µs,drapeaux;message » ; l'horloge du noyau
            // s'arrête en veille comme uptimeMillis : on saute l'historique d'avant le démarrage
            long skipBeforeUs = android.os.SystemClock.uptimeMillis() * 1000L - 2_000_000L;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream("/dev/kmsg")))) {
                String line;
                while ((line = r.readLine()) != null) {
                    int semi = line.indexOf(';');
                    if (semi < 0) continue;
                    String[] head = line.substring(0, semi).split(",");
                    String msg = line.substring(semi + 1);
                    if (head.length < 3 || !KMSG_KEEP.matcher(msg).find()) continue;
                    long ts;
                    try {
                        ts = Long.parseLong(head[2]);
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    if (ts < skipBeforeUs) continue;
                    // Une veille qui échoue peut être retentée en boucle : on compte les répétitions
                    if (msg.equals(lastKmsg)) {
                        kmsgRepeats++;
                        continue;
                    }
                    if (kmsgRepeats > 0) write("noyau (ligne précédente répétée " + kmsgRepeats + " fois)");
                    lastKmsg = msg;
                    kmsgRepeats = 0;
                    write(String.format(Locale.US, "noyau [%d.%06d] %s", ts / 1_000_000, ts % 1_000_000, msg));
                }
            } catch (Throwable t) {
                Log.e(TAG, "SysJournal kmsg", t);
            }
            sleepQuietly(5000);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Instantanés
    // ---------------------------------------------------------------------------------------------

    private static void snapshot(String label) {
        StringBuilder sb = new StringBuilder("Instantané (").append(label).append(") :");
        for (String m : new String[]{"getCurrentBacklight", "isBacklightkeyOn", "getPowerOffStatus"}) {
            sb.append(' ').append(m).append('=').append(qf(m));
        }
        sb.append(" bl_sysfs=").append(exec("cat /sys/class/backlight/*/brightness 2>/dev/null | tr '\\n' ' '").trim());
        for (String prop : new String[]{"sys.qf.is.acc.on", "sys.qf.is.backlight.open", "sys.xl.backlight.percent"}) {
            sb.append(' ').append(prop).append('=').append(exec("getprop " + prop).trim());
        }
        sb.append(" screen_brightness=").append(exec("settings get system screen_brightness").trim());
        sb.append(" ecran=").append(exec("dumpsys power | grep -m1 mWakefulness= | tr -d ' '").trim());
        sb.append(" usb=[").append(exec("for d in /sys/bus/usb/devices/*; do [ -f $d/idVendor ] && "
                + "echo -n \"$(cat $d/idVendor):$(cat $d/idProduct) \"; done").trim()).append(']');
        sb.append(" carlauncher_pid=").append(exec("pidof com.rguilbeau.carlauncher").trim());
        write(sb.toString());
    }

    /**
     * Ce qui empêche la suspension, N s après la coupure : verrous des applis (PowerManager), sources
     * de réveil actives du noyau, verrous posés dans /sys/power et statistiques de veille (dernier
     * échec). Ignoré si le contact est revenu ; signale un retard (exécution à la reprise après une
     * vraie veille, l'horloge du délai s'arrêtant en veille).
     */
    private static void wakeLocks(int seconds, long offAt) {
        if (!exec("getprop sys.qf.is.acc.on").trim().equals("false")) return;
        long late = (System.currentTimeMillis() - offAt) / 1000 - seconds;
        String head = "Verrous (contact coupé +" + seconds + " s" + (late > 5 ? ", exécuté " + late + " s en retard" : "") + ") ";
        write(head + "écran : " + exec("dumpsys power | grep -m1 mWakefulness= | tr -d ' '").trim());
        for (String l : execLines("dumpsys power | sed -n '/^Wake Locks:/,/^$/p;/^Suspend Blockers:/,/^$/p'")) {
            write(head + "power : " + l.trim());
        }
        write(head + "noyau actifs : " + exec("f=/sys/kernel/debug/wakeup_sources; [ -r $f ] || f=/d/wakeup_sources; "
                + "awk 'NR>1 && $6>0 {printf \"%s(%s ms) \", $1, $6}' $f 2>/dev/null").trim());
        write(head + "/sys/power/wake_lock : " + exec("cat /sys/power/wake_lock 2>/dev/null").trim());
        write(head + "suspend_stats : " + exec("(grep -r . /sys/power/suspend_stats 2>/dev/null; "
                + "cat /d/suspend_stats 2>/dev/null) | tr -s ' \\t' ' '").trim());
    }

    private static java.util.List<String> execLines(String cmd) {
        java.util.List<String> out = new java.util.ArrayList<>();
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) if (!line.trim().isEmpty()) out.add(line);
            }
            p.waitFor(5, TimeUnit.SECONDS);
        } catch (Throwable t) {
            out.add("? " + t);
        }
        return out;
    }

    private static String qf(String method) {
        try {
            return String.valueOf(Class.forName("android.qf.os.QFApi").getMethod(method).invoke(null));
        } catch (Throwable t) {
            return "?";
        }
    }

    private static String exec(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append(' ');
            }
            p.waitFor(5, TimeUnit.SECONDS);
            return sb.toString();
        } catch (Throwable t) {
            return "?";
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Fichier
    // ---------------------------------------------------------------------------------------------

    /** Ligne du démon, horodatée comme celles de logcat. */
    private static void write(String text) {
        String time;
        synchronized (TIME) {
            time = TIME.format(new Date());
        }
        writeRaw(time + " [démon] " + text);
    }

    private static synchronized void writeRaw(String line) {
        try {
            String day;
            synchronized (DAY) {
                day = DAY.format(new Date());
            }
            if (writer == null || !day.equals(writerDay) || !writerFile.exists()) {
                if (writer != null) writer.close();
                if (!DIR.isDirectory()) return; // CarLauncher jamais lancé : rien où écrire
                writerFile = new File(DIR, "system-" + day + ".log");
                writer = new FileWriter(writerFile, true);
                writerDay = day;
                giveToApp(writerFile);
            }
            if (writerFile.length() > MAX_FILE_BYTES) return;
            writer.write(line);
            writer.write('\n');
            writer.flush();
        } catch (Throwable t) {
            Log.e(TAG, "SysJournal write", t);
            writer = null;
        }
    }

    /** Le fichier appartient à l'application (lecture pour l'export, suppression par son nettoyage). */
    private static void giveToApp(File file) {
        try {
            StructStat st = Os.stat(DIR.getAbsolutePath());
            Os.chown(file.getAbsolutePath(), st.st_uid, st.st_gid);
            Os.chmod(file.getAbsolutePath(), 0644);
        } catch (Throwable t) {
            Log.w(TAG, "SysJournal chown", t);
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
