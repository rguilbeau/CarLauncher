package com.rguilbeau.carlauncher.utils.root;

import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client du démon root ({@link RootDaemon}) : une connexion TCP persistante sur 127.0.0.1:9999.
 * Les envois passent par un thread dédié (jamais sur le thread UI) ; les réponses du démon
 * (une ligne par réponse) sont lues par un second thread et transmises au {@link Listener}.
 */
public class RootTcpClient {
    private static final String TAG = "RootTcpClient";
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 9999;

    /**
     * Nombre de tentatives de connexion (une par seconde) : au démarrage de la voiture, l'accueil
     * peut être prêt avant le démon.
     */
    private static final int CONNECT_ATTEMPTS = 20;

    /**
     * Réponses du démon et état de la connexion. Appelé depuis les threads du client.
     */
    public interface Listener {
        /** Une ligne envoyée par le démon (EMBED_OK, EMBED_NOMAPS...). */
        void onReply(String line);

        /** Le démon est resté injoignable après toutes les tentatives. */
        void onUnreachable();
    }

    private static RootTcpClient instance;

    // Executor mono-thread pour ne jamais bloquer le thread UI lors des envois réseau
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private Socket socket;
    private BufferedWriter writer;

    @Nullable
    private volatile Listener listener;

    /**
     * Heure (elapsedRealtime) du dernier échec de connexion : juste après un échec, une seule tentative
     * par envoi, pour ne pas bloquer la file (tactile compris) 20 s à chaque commande.
     */
    private long lastFailure = -60_000L;

    private RootTcpClient() {
        // Constructeur privé pour Singleton
    }

    public static synchronized RootTcpClient getInstance() {
        if (instance == null) {
            instance = new RootTcpClient();
        }
        return instance;
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /**
     * Assure que la connexion TCP est établie et active.
     */
    private synchronized boolean ensureConnected() {
        if (socket != null && !socket.isClosed() && socket.isConnected() && writer != null) {
            return true;
        }

        try {
            CarLog.d(TAG, "Opening persistent TCP connection to " + HOST + ":" + PORT);
            Socket s = new Socket(HOST, PORT);
            // Désactive l'algorithme de Nagle pour envoyer les événements tactiles instantanément sans délai
            s.setTcpNoDelay(true);
            socket = s;
            writer = new BufferedWriter(new OutputStreamWriter(s.getOutputStream()));
            startReader(s);
            return true;
        } catch (Exception e) {
            CarLog.w(TAG, "Unable to connect to root daemon over TCP: " + e.getMessage());
            closeQuietly();
            return false;
        }
    }

    /**
     * Lit les réponses du démon sur la connexion donnée, jusqu'à sa fermeture.
     */
    private void startReader(Socket s) {
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()))) {
                String line;
                while ((line = in.readLine()) != null) {
                    Listener l = listener;
                    if (l != null && !line.trim().isEmpty()) l.onReply(line.trim());
                }
            } catch (Exception ignored) {
                // Connexion fermée : le prochain envoi la rouvrira
            }
        }, "RootTcpClient-reader");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * Envoie une commande ou un événement tactile sur la connexion unique.
     */
    public void send(String payload) {
        send(payload, null);
    }

    /**
     * Envoie une commande ; {@code onUnreachable} est appelé (depuis le thread du client) si le
     * démon reste injoignable et que la commande est abandonnée.
     */
    public void send(String payload, @Nullable Runnable onUnreachable) {
        executor.execute(() -> {
            synchronized (this) {
                boolean connected = false;
                boolean recentFailure = android.os.SystemClock.elapsedRealtime() - lastFailure < 10_000L;
                int attempts = recentFailure ? 1 : CONNECT_ATTEMPTS;
                for (int attempt = 0; attempt < attempts && !connected; attempt++) {
                    connected = ensureConnected();
                    if (!connected) {
                        if (attempt + 1 >= attempts) break;
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException ignored) {
                        }
                    }
                }
                if (!connected) {
                    lastFailure = android.os.SystemClock.elapsedRealtime();
                    CarLog.e(TAG, "Root daemon unreachable, dropped: " + payload);
                    Listener l = listener;
                    if (l != null) l.onUnreachable();
                    if (onUnreachable != null) onUnreachable.run();
                    return;
                }

                try {
                    writer.write(payload);
                    writer.newLine(); // Important : readline() côté serveur attend une fin de ligne
                    writer.flush();   // Envoie immédiatement le paquet
                } catch (Exception e) {
                    CarLog.e(TAG, "TCP send failed, resetting socket", e);
                    closeQuietly();
                }
            }
        });
    }

    private void closeQuietly() {
        try {
            if (writer != null) writer.close();
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        } finally {
            writer = null;
            socket = null;
        }
    }
}
