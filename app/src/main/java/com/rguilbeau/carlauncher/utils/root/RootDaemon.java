package com.rguilbeau.carlauncher.utils.root;

import android.annotation.SuppressLint;
import android.hardware.input.InputManager;
import android.os.Looper;
import android.util.Log;
import android.view.InputEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Démon root lancé par init ({@code service_root/carlauncher_service_root.rc}, installé par install.bat)
 * depuis l'APK de /system/priv-app. Il pilote la tâche Google Maps de la carte de l'accueil et injecte
 * le tactile sur l'écran virtuel (voir {@code manager/maps/MapsEmbed} et docs/poc-embedded-maps.md).
 * <p>
 * Attention : une mise à jour par l'appli (self-update, installée dans /data/app) ne met pas ce démon à
 * jour ; seul install.bat le fait. Garder le protocole compatible. Non sécurisé (port ouvert, shell
 * root libre) : à corriger, voir la mémoire du projet.
 * </p>
 */
public class RootDaemon {
    private static final String TAG = "CarLauncherRoot";

    // Variables déclarées volatile pour garantir la visibilité inter-threads sans blocage
    private static volatile Method setDisplayIdMethod = null;
    private static volatile Method injectMethod = null;
    private static volatile InputManager inputManager = null;

    public static void main(String[] args) {
        Log.i(TAG, "Starting RootDaemon...");

        // 0. Journal système du « bug de l'écran noir » (joint à l'export des journaux)
        try {
            SysJournal.start();
        } catch (Throwable t) {
            Log.e(TAG, "SysJournal start failed", t);
        }

        // 1. Initialisation asynchrone d'InputManager (ne bloque pas l'ouverture du serveur TCP)
        new Thread(() -> {
            if (Looper.myLooper() == null) {
                Looper.prepare();
            }
            initInputManager();
        }).start();

        // 2. Le serveur TCP ouvre son port immédiatement pour les commandes Shell
        try (ServerSocket serverSocket = new ServerSocket(9999)) {
            Log.i(TAG, "RootDaemon listening on port 9999 (UID: 0)");

            while (true) {
                try {
                    Socket socket = serverSocket.accept();
                    Log.d(TAG, "New TCP client connected: " + socket.getRemoteSocketAddress());
                    new Thread(() -> handleClient(socket)).start();
                } catch (Exception e) {
                    Log.e(TAG, "Error while accepting socket connection", e);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Fatal TCP server error on port 9999", e);
        }
    }

    @SuppressLint("BlockedPrivateApi")
    private static void initInputManager() {
        int attempts = 0;

        // Boucle infinie au boot jusqu'à ce que InputManagerService soit prêt
        while (inputManager == null) {
            try {
                attempts++;

                // Recherche de setDisplayId (dans InputEvent puis MotionEvent)
                Method setDisplayId;
                try {
                    setDisplayId = InputEvent.class.getDeclaredMethod("setDisplayId", int.class);
                } catch (NoSuchMethodException e) {
                    setDisplayId = MotionEvent.class.getDeclaredMethod("setDisplayId", int.class);
                }
                setDisplayId.setAccessible(true);

                // Récupération de l'instance d'InputManager
                Method getInstanceMethod = InputManager.class.getDeclaredMethod("getInstance");
                getInstanceMethod.setAccessible(true);
                InputManager im = (InputManager) getInstanceMethod.invoke(null);

                // Récupération de la méthode d'injection
                Method inject = InputManager.class.getDeclaredMethod("injectInputEvent", InputEvent.class, int.class);
                inject.setAccessible(true);

                if (im != null) {
                    setDisplayIdMethod = setDisplayId;
                    injectMethod = inject;
                    inputManager = im; // Assigné en dernier pour valider l'initialisation complète
                    Log.i(TAG, "InputManager connected after " + attempts + " attempt(s)");
                }
            } catch (Exception e) {
                Log.w(TAG, "InputManagerService not ready at boot (attempt " + attempts + "), retrying in 1 s");
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ignored) {}
            }
        }
    }

    private static void handleClient(Socket socket) {
        PrintWriter out = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()))) {
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true);
            final PrintWriter replies = out;
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;

                if (trimmed.startsWith("TOUCH|")) {
                    handleTouch(trimmed.substring(6));
                } else {
                    // Les commandes (lentes, ~1 s pour un am start) passent par un autre thread
                    // pour ne pas retarder les événements tactiles qui arrivent sur la même connexion
                    final String command = trimmed;
                    COMMANDS.execute(() -> handleCommand(command, replies));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "TCP client disconnected");
        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {}
        }
    }

    /**
     * Répond au client (une ligne). Sans effet si la connexion est fermée.
     */
    private static void reply(PrintWriter out, String line) {
        if (out == null) return;
        synchronized (out) {
            out.println(line);
        }
        Log.d(TAG, "<- " + line);
    }

    // ---------------------------------------------------------------------------------------------
    // Carte Google Maps sur l'accueil (MapsEmbed) : commandes de haut niveau sur la tâche Maps
    //   EMBED|<displayId>|w|h|l|t|r|b   déplace la pile Maps sur l'écran virtuel, ou y lance Maps s'il ne
    //                                   tourne pas (l t r b : bornes de la zone à l'écran, démarrage sans flash)
    //   FULL                            ramène la pile Maps sur l'écran principal (display 0), au premier plan
    //   RELEASE                         ramène la pile Maps sur l'écran principal puis réaffiche l'accueil
    //   RELAUNCH|<displayId>|...        force-stop de Maps puis EMBED (bouton « Relancer »)
    //   SH|<commande>                   diagnostic : commande shell, sortie renvoyée (SH> ...) puis SH_END
    //   CLASSINFO|<classe>              diagnostic : méthodes / champs d'une classe (CLASS> ...) puis CLASS_END
    //   QF|<accesseur>                  diagnostic : accesseur de QFApi en lecture seule -> QF|<accesseur>|<valeur>
    //   QFACT|<action>                  diagnostic : rallumage du rétroéclairage (openBacklight...) -> QFACT|<action>|ok|backlight=<n>
    //   toute autre ligne               commande shell exécutée telle quelle, sortie journalisée
    // Réponses : EMBED_OK (Maps posé sur l'écran virtuel), EMBED_NOMAPS (Maps introuvable)
    // ---------------------------------------------------------------------------------------------

    private static final java.util.concurrent.ExecutorService COMMANDS =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private static final String MAPS_PKG = "com.google.android.apps.maps";
    private static final String MAPS_COMPONENT = MAPS_PKG + "/com.google.android.maps.MapsActivity";

    private static final java.util.regex.Pattern STACK_LINE =
            java.util.regex.Pattern.compile("^\\s*Stack id=(\\d+)");
    private static final java.util.regex.Pattern TASK_LINE =
            java.util.regex.Pattern.compile("taskId=(\\d+):\\s*(\\S+)");

    private static void handleCommand(String cmd, PrintWriter out) {
        Log.d(TAG, "Command received: " + cmd);
        try {
            String[] p = cmd.split("\\|");
            switch (p[0]) {
                case "RELAUNCH":
                    exec("am force-stop " + MAPS_PKG);
                    Thread.sleep(500);
                    embed(p, true, out);
                    break;
                case "EMBED":
                    embed(p, true, out);
                    break;
                case "EMBED_IF":
                    embed(p, false, out);
                    break;
                case "FULL": {
                    int[] st = findMaps();
                    if (st[0] >= 0) {
                        exec("am display move-stack " + st[0] + " 0");
                    }
                    exec("am start --display 0 -n " + MAPS_COMPONENT);
                    break;
                }
                case "RELEASE": {
                    // Carte désactivée ou mise à jour de l'app : Maps ne doit pas rester sur un écran
                    // virtuel qui va disparaître (il peut y perdre sa fenêtre jusqu'à un force-stop)
                    int[] st = findMaps();
                    if (st[0] >= 0) {
                        exec("am display move-stack " + st[0] + " 0");
                    }
                    exec("am start -a android.intent.action.MAIN -c android.intent.category.HOME");
                    break;
                }
                case "STACKS":
                    exec("am stack list");
                    break;
                case "SH": {
                    // Diagnostic (tools/sleep-session.ps1) : commande shell dont la sortie est
                    // renvoyée au client, ligne par ligne, terminée par SH_END
                    String output = exec(cmd.substring(3));
                    for (String line : output.split("\n", -1)) {
                        if (!line.isEmpty()) reply(out, "SH> " + line);
                    }
                    reply(out, "SH_END");
                    break;
                }
                case "MARK":
                    // Repère de l'application dans le journal système (bouton « Signaler un incident »)
                    SysJournal.mark(cmd.length() > 5 ? cmd.substring(5) : "");
                    reply(out, "MARK_OK");
                    break;
                case "NO_NAVI_RESTORE": {
                    // Contact coupé : QF a noté l'appli du dessus ; si c'est Maps (souvent le cas avec
                    // la carte embarquée), il la relancerait en plein écran au réveil. On l'en empêche.
                    String before = exec("settings get system navi_activity_before_sleep").trim();
                    exec("settings put system navi_activity_before_sleep not_restore_navi");
                    SysJournal.note("navi_activity_before_sleep=" + before + " -> not_restore_navi");
                    break;
                }
                case "CLASSINFO":
                    // Diagnostic : méthodes et champs d'une classe du système (ex : android.qf.os.QFApi)
                    classInfo(p.length > 1 ? p[1] : "", out);
                    break;
                case "QF":
                    // Diagnostic : appel d'un accesseur sans argument d'android.qf.os.QFApi
                    qfGetter(p.length > 1 ? p[1] : "", out);
                    break;
                case "QFACT":
                    // Essai de correction du « bug de l'écran noir » : rallumage du rétroéclairage
                    qfAction(p.length > 1 ? p[1] : "", out);
                    break;
                default:
                    exec(cmd);
            }
        } catch (Exception e) {
            Log.e(TAG, "Command failed: " + cmd, e);
        }
    }

    /**
     * Accesseurs de {@code android.qf.os.QFApi} que {@code QF|<méthode>} peut appeler : lecture
     * seule, pour ne rien changer à l'état de l'autoradio pendant un diagnostic.
     */
    private static final java.util.Set<String> QF_GETTERS = new java.util.HashSet<>(java.util.Arrays.asList(
            "getCurrentBacklight", "getPowerOffStatus", "isCodecOpen", "hasDayNightFunc", "getCustomPlatform"));

    /**
     * Répond {@code QF|<méthode>|<résultat>} (ou {@code QF_ERR|...}).
     */
    private static void qfGetter(String method, PrintWriter out) {
        if (!QF_GETTERS.contains(method)) {
            reply(out, "QF_ERR|" + method + "|non autorise (accesseurs : " + QF_GETTERS + ")");
            return;
        }
        try {
            Object result = Class.forName("android.qf.os.QFApi").getMethod(method).invoke(null);
            reply(out, "QF|" + method + "|" + result);
        } catch (Throwable t) {
            reply(out, "QF_ERR|" + method + "|" + t);
        }
    }

    /**
     * Actions de {@code android.qf.os.QFApi} que {@code QFACT|<méthode>} peut appeler : uniquement
     * le rallumage du rétroéclairage, ce que le framework QF fait lui-même au réveil
     * ({@code DefaultMcuStateListener.doWhenAccOnOff}) ou sur l'appui long Retour
     * ({@code QFKeyPolicy}, touche 315).
     */
    private static final java.util.Set<String> QF_ACTIONS = new java.util.HashSet<>(java.util.Arrays.asList(
            "openBacklight", "openBacklightBacklightKeyOff"));

    /**
     * Répond {@code QFACT|<méthode>|ok|backlight=<getCurrentBacklight après>} (ou {@code QF_ERR|...}).
     */
    private static void qfAction(String method, PrintWriter out) {
        if (!QF_ACTIONS.contains(method)) {
            reply(out, "QF_ERR|" + method + "|non autorise (actions : " + QF_ACTIONS + ")");
            return;
        }
        try {
            Class<?> api = Class.forName("android.qf.os.QFApi");
            api.getMethod(method).invoke(null);
            Thread.sleep(500);
            Log.i(TAG, "QFApi." + method + "() appelé (diagnostic écran noir)");
            reply(out, "QFACT|" + method + "|ok|backlight=" + api.getMethod("getCurrentBacklight").invoke(null));
        } catch (Throwable t) {
            reply(out, "QF_ERR|" + method + "|" + t);
        }
    }

    /**
     * Répond une ligne {@code CLASS> ...} par constructeur, méthode et champ déclarés de la classe,
     * puis {@code CLASS_END} (réflexion en lecture seule, rien n'est appelé).
     */
    private static void classInfo(String className, PrintWriter out) {
        try {
            Class<?> c = Class.forName(className);
            reply(out, "CLASS> " + c + " extends " + c.getSuperclass());
            for (java.lang.reflect.Constructor<?> k : c.getDeclaredConstructors()) reply(out, "CLASS> " + k);
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) reply(out, "CLASS> " + m);
            for (java.lang.reflect.Field f : c.getDeclaredFields()) reply(out, "CLASS> " + f);
        } catch (Throwable t) {
            reply(out, "CLASS> erreur : " + t);
        }
        reply(out, "CLASS_END");
    }

    /**
     * Pose Maps sur l'écran virtuel. Séance POC 2026-12-12 : le firmware QF renvoie tout
     * « am start --display N » sur l'écran 0 ; on lance donc Maps en petite fenêtre libre sur l'écran 0
     * (l'accueil reste visible et l'écran virtuel allumé, sinon écran noir), puis on déplace la pile.
     *
     * @param p        EMBED|displayId|largeur|hauteur|gauche|haut|droite|bas
     * @param canLaunch true pour lancer Maps s'il ne tourne pas
     */
    private static void embed(String[] p, boolean canLaunch, PrintWriter out) throws InterruptedException {
        int displayId = Integer.parseInt(p[1]);
        // En guidage, Home fait passer Maps en PiP (pile « pinned », impossible à redimensionner dans
        // l'écran virtuel) : on interdit le PiP à Maps
        exec("appops set " + MAPS_PKG + " PICTURE_IN_PICTURE ignore");
        int[] st = findMaps();
        if (st[0] < 0 && canLaunch) {
            long t0 = System.currentTimeMillis();
            exec("am start --windowingMode 5 -n " + MAPS_COMPONENT);
            // Démarrage à froid sans flash : dès que la tâche existe, on la pose sur la zone
            for (int i = 0; i < 30 && st[1] < 0; i++) {
                st = findMaps();
                if (st[1] < 0) Thread.sleep(100);
            }
            if (st[1] >= 0 && p.length >= 8) {
                exec("am task resize " + st[1] + " " + p[4] + " " + p[5] + " " + p[6] + " " + p[7]);
                Log.d(TAG, "Cold start: Maps placed on zone after " + (System.currentTimeMillis() - t0) + " ms");
            }
            Thread.sleep(1500);
            st = findMaps();
        }
        if (st[0] < 0) {
            Log.d(TAG, p[0] + ": Maps not running");
            reply(out, "EMBED_NOMAPS");
            return;
        }
        exec("am display move-stack " + st[0] + " " + displayId);
        if (p.length >= 4) {
            // L'écran virtuel est en mode bureau (freeform) : la tâche garde ses anciennes bornes
            exec("am task resize " + st[1] + " 0 0 " + p[2] + " " + p[3]);
        }
        reply(out, "EMBED_OK");
    }

    /**
     * Cherche la tâche Maps dans « am stack list ».
     *
     * @return {stackId, taskId}, -1 si absent
     */
    private static int[] findMaps() {
        String out = exec("am stack list");
        int stack = -1;
        for (String line : out.split("\n")) {
            java.util.regex.Matcher s = STACK_LINE.matcher(line);
            if (s.find()) {
                stack = Integer.parseInt(s.group(1));
                continue;
            }
            java.util.regex.Matcher t = TASK_LINE.matcher(line);
            if (t.find() && t.group(2).startsWith(MAPS_PKG + "/")) {
                Log.d(TAG, "Maps found: stack=" + stack + " task=" + t.group(1));
                return new int[]{stack, Integer.parseInt(t.group(1))};
            }
        }
        Log.d(TAG, "Maps not found in stack list");
        return new int[]{-1, -1};
    }

    /**
     * Exécute une commande shell (root) et journalise sa sortie (stdout + stderr).
     */
    private static String exec(String cmd) {
        StringBuilder out = new StringBuilder();
        try {
            Process process = Runtime.getRuntime().exec(new String[]{"/system/bin/sh", "-c", cmd + " 2>&1"});
            process.getOutputStream().close();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) {
                    out.append(line).append('\n');
                }
            }
            int exitCode = process.waitFor();
            Log.d(TAG, "$ " + cmd + "  (exit " + exitCode + ")\n" + out);
        } catch (Exception e) {
            Log.e(TAG, "Shell command failed: " + cmd, e);
        }
        return out.toString();
    }

    private static void handleTouch(String payload) {
        // Sécurité : ignore les clics si appelés durant les premières secondes du boot avant l'accroche d'InputManager
        if (inputManager == null || setDisplayIdMethod == null || injectMethod == null) {
            Log.w(TAG, "Touch ignored: InputManager still initializing");
            return;
        }

        try {
            // Format du payload : displayId|action|downTime|eventTime|count|x0,y0,id0;x1,y1,id1...
            String[] parts = payload.split("\\|");
            int displayId = Integer.parseInt(parts[0]);
            int action = Integer.parseInt(parts[1]);
            long downTime = Long.parseLong(parts[2]);
            long eventTime = Long.parseLong(parts[3]);
            int count = Integer.parseInt(parts[4]);

            String[] ptrs = parts[5].split(";");

            MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];

            for (int i = 0; i < count; i++) {
                String[] c = ptrs[i].split(",");
                props[i] = new MotionEvent.PointerProperties();
                props[i].id = Integer.parseInt(c[2]);
                props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;

                coords[i] = new MotionEvent.PointerCoords();
                coords[i].x = Float.parseFloat(c[0]);
                coords[i].y = Float.parseFloat(c[1]);
                coords[i].pressure = 1.0f;
                coords[i].size = 1.0f;
            }

            MotionEvent event = MotionEvent.obtain(
                    downTime, eventTime, action, count,
                    props, coords, 0, 0, 1.0f, 1.0f, 0, 0, 4098, 0
            );

            setDisplayIdMethod.invoke(event, displayId);
            injectMethod.invoke(inputManager, event, 0); // 0 = INJECT_INPUT_EVENT_MODE_ASYNC

            event.recycle();

        } catch (Exception e) {
            Log.e(TAG, "Touch injection failed (payload: " + payload + ")", e);
        }
    }
}