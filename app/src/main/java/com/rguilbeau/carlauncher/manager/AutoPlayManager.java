package com.rguilbeau.carlauncher.manager;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;


import com.rguilbeau.carlauncher.service.notification.NotificationService;
import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gestionnaire d'Autoplay intelligent.
 * Gère le lancement automatique d'une application musicale, l'attente de son initialisation,
 * et l'envoi de la commande de lecture dès qu'elle est prête, avec retour au Launcher.
 * <p>
 * Instance unique ({@link #getInstance(Context)}) : l'accueil et les cartes musique partagent la
 * même séquence, ses tâches en attente et son délai d'expiration.
 * <p>
 * Deux façons de démarrer l'appli musicale quand elle n'est pas prête :
 * <ul>
 *   <li><b>rapide</b> (réglage {@link #isFast(Context)}, par défaut) : la touche média Lecture lui
 *   est envoyée en broadcast, comme un casque Bluetooth. L'appli démarre en arrière-plan et reprend
 *   son dernier morceau, sans afficher d'écran (Spotify : ~2,5 s, même arrêtée de force — essais
 *   du 2026-12-16). Si rien ne joue après {@link #FAST_FALLBACK_MS}, on passe à la méthode
 *   classique ;</li>
 *   <li><b>classique</b> : l'appli est ouverte, puis l'accueil revient au premier plan (son écran
 *   de démarrage reste visible un instant).</li>
 * </ul>
 *
 * @author rguilbeau
 * @version 2.5
 */
public class AutoPlayManager {

    /**
     * Tag utilisé pour l'identification des messages de journalisation (logs) de cette classe.
     */
    private static final String TAG = "AutoPlayManager";

    /**
     * Délai d'attente avant le lancement de l'application musicale lors d'un démarrage différé
     * (ex: lors de l'allumage du contact du véhicule).
     * Laisse le temps au système Android de terminer son initialisation.
     */
    private static final long PRE_LAUNCH_DELAY_MS = 2000L;

    /**
     * Délai laissé à l'application musicale (ex: Spotify) pour s'ouvrir physiquement
     * et commencer à créer sa session média, avant que le Car Launcher ne se replace
     * automatiquement au premier plan.
     */
    private static final long DISPLAY_DELAY_MS = 500L;

    /**
     * Délai d'attente appliqué après la détection de métadonnées valides, avant d'envoyer
     * la commande de lecture (PLAY).
     * Évite de brusquer l'application musicale qui pourrait ignorer la commande si elle charge encore.
     */
    private static final long POST_METADATA_DELAY_MS = 1000L;

    /**
     * Délai d'expiration global de la séquence d'Autoplay.
     * Si l'application musicale ne répond pas ou ne lance pas la musique dans ce laps de temps,
     * le processus est abandonné pour nettoyer la mémoire et arrêter les écoutes en arrière-plan.
     */
    private static final long TIMEOUT_MS = 20000L;

    /**
     * Mode rapide : délai après la touche Lecture au-delà duquel, si rien ne joue, l'appli est
     * ouverte comme en mode classique.
     */
    private static final long FAST_FALLBACK_MS = 6000L;

    /**
     * Indicateur thread-safe permettant de savoir si une séquence d'Autoplay est en cours,
     * évitant ainsi de lancer plusieurs séquences simultanément.
     */
    private static final AtomicBoolean isRunning = new AtomicBoolean(false);

    /**
     * Drapeau (flag) servant à empêcher l'envoi multiple de la commande de lecture (spam)
     * lorsque les métadonnées de l'application changent rapidement.
     */
    private boolean isPlayScheduled = false;

    /**
     * Liste thread-safe contenant l'ensemble des écouteurs abonnés aux changements d'état de l'Autoplay.
     */
    private static final List<AutoPlayListener> listeners = new CopyOnWriteArrayList<>();

    /**
     * Contexte global de l'application utilisé pour accéder aux services système, préférences et intents.
     */
    private final Context context;

    /**
     * Gestionnaire attaché au thread principal (UI Thread) permettant d'exécuter des tâches différées.
     */
    private final Handler handler = new Handler(Looper.getMainLooper());

    /**
     * Service système d'Android responsable de la gestion des sessions multimédias.
     */
    private MediaSessionManager sessionManager;

    /**
     * Composant pointant vers le NotificationService, nécessaire pour s'authentifier
     * auprès du MediaSessionManager afin de lire les sessions des autres applications.
     */
    private ComponentName notificationComponent;

    /**
     * Écouteur surveillant la création ou la modification des sessions média actives.
     */
    private MediaSessionManager.OnActiveSessionsChangedListener sessionListener;

    /**
     * Callback attaché à un lecteur spécifique pour surveiller ses métadonnées et son état de lecture.
     */
    private MediaController.Callback controllerCallback;

    /**
     * Référence vers le contrôleur média de l'application ciblée actuellement sous écoute.
     */
    private MediaController boundController;

    /**
     * Tâche différée chargée d'arrêter l'Autoplay et de nettoyer les écouteurs si le délai limite (timeout) est atteint.
     */
    private Runnable timeoutRunnable;

    /**
     * Tâche différée contenant l'instruction de lecture (play), planifiée une fois l'application considérée comme prête.
     */
    private Runnable pendingPlayRunnable;

    /** Instance unique, créée au premier appel de {@link #getInstance(Context)}. */
    private static AutoPlayManager instance;

    /**
     * Dernier état du contact reçu ({@code null} avant le premier). Sert à ne lancer l'Autoplay
     * que sur un vrai passage à « mis » : le rejeu de la valeur courante quand l'accueil se
     * réabonne (activité recréée) ne doit pas relancer une musique mise en pause.
     */
    private Boolean lastContactOn;

    /**
     * Renvoie le gestionnaire unique de l'application.
     *
     * @param context Un contexte Android (le contexte d'application est conservé).
     * @return L'instance partagée.
     */
    public static synchronized AutoPlayManager getInstance(Context context) {
        if (instance == null) {
            instance = new AutoPlayManager(context);
        }
        return instance;
    }

    /**
     * Initialise le gestionnaire d'Autoplay et récupère les services système nécessaires.
     *
     * @param context Le contexte Android.
     */
    private AutoPlayManager(Context context) {
        this.context = context.getApplicationContext();
        this.sessionManager = (MediaSessionManager) this.context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        this.notificationComponent = new ComponentName(this.context, NotificationService.class);
    }

    /**
     * Lecture auto rapide activée (Paramètres) : démarrage sans ouvrir l'appli musicale.
     *
     * @param context Un contexte Android.
     * @return true par défaut.
     */
    public static boolean isFast(Context context) {
        return context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE)
                .getBoolean(PerfsKey.AutoPlay.getFast(), true);
    }

    /**
     * Active ou désactive la lecture auto rapide.
     *
     * @param context Un contexte Android.
     * @param fast    true pour démarrer sans ouvrir l'appli musicale.
     */
    public static void setFast(Context context, boolean fast) {
        context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE)
                .edit().putBoolean(PerfsKey.AutoPlay.getFast(), fast).apply();
    }

    /**
     * Vérifie si une séquence d'Autoplay est actuellement en cours.
     *
     * @return true si l'Autoplay est actif, false sinon.
     */
    public static boolean isRunning() {
        return isRunning.get();
    }

    /**
     * À appeler à chaque état du contact reçu (thread principal). Lance l'Autoplay différé
     * seulement quand le contact passe à « mis » (ou au premier état reçu après le démarrage de
     * l'application, contact déjà mis), pas quand la même valeur est rejouée.
     *
     * @param contactOn true si le contact est mis.
     */
    public void onContactChanged(boolean contactOn) {
        boolean wasOn = Boolean.TRUE.equals(lastContactOn);
        lastContactOn = contactOn;
        if (contactOn && !wasOn) {
            CarLog.i(TAG, "Contact mis — Launching Autoplay");
            startAutoplayDelayed();
        }
    }

    /**
     * Lance immédiatement la séquence d'Autoplay sans temporisation initiale.
     */
    public void startAutoplay() {
        startAutoplayInternal(false);
    }

    /**
     * Lance la séquence d'Autoplay avec une temporisation initiale, idéal pour laisser
     * le système s'initialiser au démarrage du véhicule.
     */
    public void startAutoplayDelayed() {
        startAutoplayInternal(true);
    }

    /**
     * Gère la logique interne du démarrage de l'Autoplay.
     * Vérifie les conditions préalables (application configurée, musique déjà en cours, ou application prête)
     * avant de lancer l'application cible et d'attacher les écouteurs.
     *
     * @param delayed true pour appliquer un délai avant le lancement, false pour un lancement direct.
     */
    private void startAutoplayInternal(boolean delayed) {
        if (!isRunning.compareAndSet(false, true)) {
            CarLog.w(TAG, "Autoplay already in progress.");
            return;
        }

        isPlayScheduled = false;
        notifyListeners(true);

        final String savedPackage = getSavedMusicPackage();
        if (savedPackage.isEmpty()) {
            CarLog.w(TAG, "No package configured.");
            stop();
            return;
        }

        if (isMediaPlaying()) {
            CarLog.i(TAG, "Audio stream already playing. Autoplay canceled.");
            stop();
            return;
        }

        MediaController existingController = getControllerForPackage(savedPackage);
        if (existingController != null && hasValidMetadata(existingController)) {
            CarLog.i(TAG, "App already ready in background. Direct launch.");

            boundController = existingController;
            registerControllerCallback(boundController, savedPackage);
            // Sans délai d'expiration ici, un PLAY ignoré laissait l'Autoplay « en cours » pour toujours
            armTimeout();

            schedulePlay(existingController);
            return;
        }

        long initialDelay = delayed ? PRE_LAUNCH_DELAY_MS : 0L;

        if (isFast(context)) {
            handler.postDelayed(() -> {
                if (!isRunning.get()) return;
                CarLog.i(TAG, "Fast mode: sending PLAY key to " + savedPackage);
                sendPlayKey(savedPackage);
                attachEventListeners(savedPackage);
                handler.postDelayed(() -> fallBackToLaunch(savedPackage), FAST_FALLBACK_MS);
            }, initialDelay);
            return;
        }

        handler.postDelayed(new Runnable() {
            /**
             * Lance l'application musicale cible, puis planifie le retour au Launcher.
             */
            @Override
            public void run() {
                if (!isRunning.get()) return;
                launchTargetApp(savedPackage);

                handler.postDelayed(new Runnable() {
                    /**
                     * Ramène le Car Launcher au premier plan et commence à surveiller l'apparition du lecteur.
                     */
                    @Override
                    public void run() {
                        if (!isRunning.get()) return;
                        returnToLauncher();
                        attachEventListeners(savedPackage);
                    }
                }, DISPLAY_DELAY_MS);
            }
        }, initialDelay);
    }

    /**
     * Mode rapide sans résultat : rien ne joue après {@link #FAST_FALLBACK_MS}. L'appli est ouverte
     * comme en mode classique, et l'attente de sa session (puis le PLAY) reprend de zéro.
     *
     * @param packageName L'appli musicale.
     */
    private void fallBackToLaunch(final String packageName) {
        if (!isRunning.get() || isMediaPlaying()) return;
        CarLog.w(TAG, "Fast mode: nothing playing after " + FAST_FALLBACK_MS + "ms, opening the app.");
        if (pendingPlayRunnable != null) {
            handler.removeCallbacks(pendingPlayRunnable);
            pendingPlayRunnable = null;
        }
        isPlayScheduled = false;
        removeSessionListener();
        launchTargetApp(packageName);
        handler.postDelayed(() -> {
            if (!isRunning.get()) return;
            returnToLauncher();
            attachEventListeners(packageName);
        }, DISPLAY_DELAY_MS);
    }

    /**
     * Envoie la touche média Lecture (appui puis relâché) à l'appli, sans l'ouvrir. Le broadcast
     * vise le paquet et non un récepteur nommé : valable pour toute appli musicale. Le drapeau
     * INCLUDE_STOPPED_PACKAGES la réveille même si elle a été arrêtée de force (veille QF).
     *
     * @param packageName L'appli musicale.
     */
    private void sendPlayKey(String packageName) {
        long now = SystemClock.uptimeMillis();
        try {
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                Intent intent = new Intent(Intent.ACTION_MEDIA_BUTTON)
                        .setPackage(packageName)
                        .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        .putExtra(Intent.EXTRA_KEY_EVENT,
                                new KeyEvent(now, now, action, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
                context.sendBroadcast(intent);
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error sending PLAY key to " + packageName, e);
        }
    }

    /**
     * Interface d'écoute pour les changements d'état du processus d'Autoplay.
     */
    public interface AutoPlayListener {
        /**
         * Appelée lorsque l'état de l'Autoplay change (démarré ou arrêté).
         *
         * @param isRunning true si l'Autoplay est en cours, false sinon.
         */
        void onAutoPlayStateChanged(boolean isRunning);
    }

    /**
     * Ajoute un écouteur pour suivre l'état de l'Autoplay.
     *
     * @param listener L'écouteur à ajouter.
     */
    public static void addListener(AutoPlayListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    /**
     * Retire un écouteur préalablement ajouté.
     *
     * @param listener L'écouteur à retirer.
     */
    public static void removeListener(AutoPlayListener listener) {
        listeners.remove(listener);
    }

    /**
     * Notifie tous les écouteurs enregistrés d'un changement d'état sur le thread principal.
     *
     * @param state Le nouvel état de l'Autoplay.
     */
    private static void notifyListeners(boolean state) {
        new Handler(Looper.getMainLooper()).post(() -> {
            for (AutoPlayListener listener : listeners) {
                listener.onAutoPlayStateChanged(state);
            }
        });
    }

    /**
     * Parcourt toutes les sessions médias actives pour déterminer si une musique est déjà en cours de lecture.
     *
     * @return true si une lecture est en cours, false sinon.
     */
    private boolean isMediaPlaying() {
        try {
            if (sessionManager != null) {
                List<MediaController> controllers = sessionManager.getActiveSessions(notificationComponent);
                if (controllers != null) {
                    for (MediaController controller : controllers) {
                        PlaybackState state = controller.getPlaybackState();
                        if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                            return true;
                        }
                    }
                }
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error checking playback state", e);
        }
        return false;
    }

    /**
     * Attache les écouteurs pour surveiller l'apparition du lecteur média de l'application cible,
     * et met en place un délai d'expiration (timeout) pour arrêter l'Autoplay en cas d'échec.
     *
     * @param packageName Le nom du package de l'application musicale à surveiller.
     */
    private void attachEventListeners(final String packageName) {
        armTimeout();

        if (checkAndSchedulePlayIfReady(packageName)) {
            return;
        }

        sessionListener = new MediaSessionManager.OnActiveSessionsChangedListener() {
            /**
             * Revérifie si l'application cible est prête à chaque changement de sessions actives.
             */
            @Override
            public void onActiveSessionsChanged(List<MediaController> controllers) {
                if (!isRunning.get()) return;
                checkAndSchedulePlayIfReady(packageName);
            }
        };

        try {
            if (sessionManager != null) {
                sessionManager.addOnActiveSessionsChangedListener(sessionListener, notificationComponent);
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error registering OnActiveSessionsChangedListener", e);
        }
    }

    /**
     * (Ré)arme le délai d'expiration global : passé {@link #TIMEOUT_MS}, la séquence est abandonnée.
     */
    private void armTimeout() {
        if (timeoutRunnable != null) {
            handler.removeCallbacks(timeoutRunnable);
        }
        timeoutRunnable = () -> {
            CarLog.w(TAG, "Timeout reached! Forcing shutdown.");
            stop();
        };
        handler.postDelayed(timeoutRunnable, TIMEOUT_MS);
    }

    /**
     * Vérifie si le contrôleur média de l'application est disponible et possède des métadonnées valides.
     * Si c'est le cas, planifie la commande de lecture.
     *
     * @param packageName Le nom de paquet de l'application.
     * @return true si l'application est prête et que la lecture a été planifiée, false sinon.
     */
    private boolean checkAndSchedulePlayIfReady(String packageName) {
        MediaController controller = getControllerForPackage(packageName);

        if (controller == null) return false;

        if (boundController != controller) {
            unbindControllerCallback();
            boundController = controller;
            registerControllerCallback(boundController, packageName);
        }

        if (hasValidMetadata(boundController)) {
            schedulePlay(boundController);
            return true;
        }

        return false;
    }

    /**
     * Enregistre un écouteur sur le contrôleur média pour détecter les mises à jour
     * de métadonnées et la confirmation du changement d'état de lecture.
     *
     * @param controller  Le contrôleur média à surveiller.
     * @param packageName Le nom de paquet de l'application musicale.
     */
    private void registerControllerCallback(MediaController controller, final String packageName) {
        controllerCallback = new MediaController.Callback() {
            /**
             * Planifie la lecture dès que des métadonnées valides apparaissent sur le contrôleur surveillé.
             */
            @Override
            public void onMetadataChanged(MediaMetadata metadata) {
                if (!isRunning.get()) return;

                if (hasValidMetadata(boundController)) {
                    schedulePlay(boundController);
                }
            }

            /**
             * Confirme la fin de la séquence d'Autoplay dès que la lecture démarre réellement.
             */
            @Override
            public void onPlaybackStateChanged(PlaybackState state) {
                if (!isRunning.get()) return;

                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                    CarLog.i(TAG, "Playback confirmed by player! End of Autoplay sequence.");
                    stop();
                }
            }
        };

        try {
            controller.registerCallback(controllerCallback, handler);
        } catch (Exception e) {
            CarLog.e(TAG, "Error registering MediaController.Callback", e);
        }
    }

    /**
     * Planifie l'envoi de la commande de lecture au lecteur média après un court délai,
     * et arrête de surveiller les nouvelles sessions.
     *
     * @param controller Le contrôleur média recevant la commande de lecture.
     */
    private void schedulePlay(final MediaController controller) {
        if (isPlayScheduled) return;
        isPlayScheduled = true;
        CarLog.i(TAG, "Metadata validated. Scheduling PLAY in " + POST_METADATA_DELAY_MS + "ms.");

        removeSessionListener();

        pendingPlayRunnable = new Runnable() {
            /**
             * Envoie la commande de lecture au contrôleur média ciblé.
             */
            @Override
            public void run() {
                pendingPlayRunnable = null;
                // La séquence a pu être arrêtée, ou une lecture lancée entre-temps (par l'utilisateur)
                if (!isRunning.get()) return;
                if (isMediaPlaying()) {
                    CarLog.i(TAG, "Something is already playing. PLAY not sent.");
                    stop();
                    return;
                }
                try {
                    if (controller != null && controller.getTransportControls() != null) {
                        CarLog.i(TAG, "Sending PLAY command. Waiting for playback confirmation...");
                        controller.getTransportControls().play();
                    } else {
                        stop();
                    }
                } catch (Exception e) {
                    CarLog.e(TAG, "Error executing play() command", e);
                    stop();
                }
            }
        };

        handler.postDelayed(pendingPlayRunnable, POST_METADATA_DELAY_MS);
    }

    /**
     * Vérifie si le contrôleur média dispose de métadonnées valides (titre ou artiste présent).
     *
     * @param controller Le contrôleur média à vérifier.
     * @return true si des métadonnées valides sont trouvées, false sinon.
     */
    private boolean hasValidMetadata(MediaController controller) {
        if (controller == null) return false;

        MediaMetadata metadata = controller.getMetadata();
        if (metadata == null) return false;

        String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);

        boolean hasTitle = title != null && !title.trim().isEmpty() && !title.equalsIgnoreCase("N/A");
        boolean hasArtist = artist != null && !artist.trim().isEmpty() && !artist.equalsIgnoreCase("N/A");

        return hasTitle || hasArtist;
    }

    /**
     * Recherche le contrôleur média associé au nom de paquet spécifié parmi les sessions actives.
     *
     * @param packageName Le nom de paquet de l'application ciblée.
     * @return Le MediaController correspondant, ou null s'il n'est pas trouvé.
     */
    private MediaController getControllerForPackage(String packageName) {
        try {
            if (sessionManager != null) {
                List<MediaController> controllers = sessionManager.getActiveSessions(notificationComponent);
                if (controllers != null) {
                    for (MediaController controller : controllers) {
                        if (packageName.equals(controller.getPackageName())) {
                            return controller;
                        }
                    }
                }
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error searching for MediaController", e);
        }
        return null;
    }

    /**
     * Désenregistre le callback attaché au contrôleur média actuel et nettoie les références.
     */
    private void unbindControllerCallback() {
        if (boundController != null && controllerCallback != null) {
            try {
                boundController.unregisterCallback(controllerCallback);
            } catch (Exception e) {
            }
            controllerCallback = null;
            boundController = null;
        }
    }

    /**
     * Arrête de surveiller l'apparition des sessions média.
     */
    private void removeSessionListener() {
        if (sessionManager != null && sessionListener != null) {
            try {
                sessionManager.removeOnActiveSessionsChangedListener(sessionListener);
            } catch (Exception e) {
                CarLog.e(TAG, "Error removing sessionListener", e);
            }
        }
        sessionListener = null;
    }

    /**
     * Retire tous les écouteurs actifs (sessions et callback de lecteur) et annule le timeout.
     */
    private void detachAllListeners() {
        removeSessionListener();
        unbindControllerCallback();

        if (timeoutRunnable != null) {
            handler.removeCallbacks(timeoutRunnable);
            timeoutRunnable = null;
        }
    }

    /**
     * Arrête complètement la séquence d'Autoplay, nettoie les tâches en attente,
     * retire les écouteurs et notifie les observateurs de la fin du processus.
     */
    public void stop() {
        isPlayScheduled = false;
        detachAllListeners();

        // Tout ce qui attend encore (lancement différé, retour à l'accueil, PLAY) : sinon une
        // séquence relancée aussitôt après pourrait exécuter les tâches de la précédente.
        handler.removeCallbacksAndMessages(null);
        pendingPlayRunnable = null;

        if (isRunning.compareAndSet(true, false)) {
            notifyListeners(false);
            CarLog.i(TAG, "Autoplay sequence completed");
        }
    }

    /**
     * Force le retour de l'application CarLauncher au premier plan.
     */
    private void returnToLauncher() {
        try {
            Intent launcherIntent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
            if (launcherIntent != null) {
                launcherIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launcherIntent);
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error returning to launcher", e);
        }
    }

    /**
     * Lance l'application cible identifiée par son nom de paquet.
     *
     * @param packageName Le nom de paquet de l'application à lancer.
     */
    private void launchTargetApp(String packageName) {
        try {
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(packageName);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error launching " + packageName, e);
        }
    }

    /**
     * Récupère le nom de paquet de l'application musicale configurée dans les préférences.
     *
     * @return Le nom de paquet sauvegardé, ou une chaîne vide si non configuré.
     */
    private String getSavedMusicPackage() {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
            return prefs.getString(PerfsKey.ShortcutStrategy.getType("music"), "");
        } catch (Exception e) {
            return "";
        }
    }
}