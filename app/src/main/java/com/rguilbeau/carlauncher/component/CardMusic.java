package com.rguilbeau.carlauncher.component;

import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.component.button_strategy.ButtonStrategy;
import com.rguilbeau.carlauncher.component.button_strategy.ShortcutStrategy;
import com.rguilbeau.carlauncher.manager.AccentColors;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.AutoPlayManager;
import com.rguilbeau.carlauncher.service.notification.NotificationService;
import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Composant d'interface utilisateur autonome gérant l'affichage du lecteur multimédia
 * (docs/maquette/MusicCard.dc.html).
 * <p>
 * Reçoit les mises à jour des métadonnées des sessions actives et gère les interactions
 * manuelles des boutons (Play, Pause, Suivant, Précédent). Affiche la progression du morceau
 * quand le lecteur fournit sa durée. Le fond de la carte reste gris quelle que soit la pochette.
 * </p>
 *
 * @author rguilbeau
 * @version 4.0
 */
@SuppressLint("SetTextI18n")
public class CardMusic extends FrameLayout implements View.OnClickListener, View.OnLongClickListener {

    /**
     * Tag d'identification utilisé pour les journaux d'erreurs et de débogage (Logcat).
     */
    private static final String TAG = "CardMusic";

    /**
     * Type de raccourci (clé de préférence) de l'application musicale choisie par appui long.
     */
    private static final String SHORTCUT_TYPE = "music";

    /**
     * Intervalle de rafraîchissement de la progression pendant la lecture.
     */
    private static final long PROGRESS_REFRESH_MS = 1000L;

    /**
     * Zone de texte affichant le titre de la chanson en cours de lecture.
     */
    private final TextView txtSongTitle;

    /**
     * Zone de texte affichant le nom de l'artiste.
     */
    private final TextView txtArtist;

    /**
     * Composant graphique affichant la pochette d'album.
     */
    private final ImageView imgAlbum;

    /**
     * Pochette par défaut (note de musique) affichée sans illustration.
     */
    private final ImageView imgDefaultCover;

    /**
     * Composant graphique affichant l'icône de lecture ou de pause dans le bouton central.
     */
    private final ImageView imgPlayIcon;

    /**
     * Zone cliquable regroupant le titre et l'artiste (permet d'ouvrir l'app musicale).
     */
    private final View layoutTextZone;

    /**
     * Groupe des boutons Précédent / Lecture / Suivant.
     */
    private final View layoutControls;

    /**
     * Indicateur affiché à la place des boutons pendant le lancement automatique.
     */
    private final View layoutLoading;

    /**
     * Bloc de progression (barre + temps), masqué si la durée est inconnue.
     */
    private final View layoutProgress;

    /**
     * Barre de progression du morceau (sur 1000).
     */
    private final ProgressBar progressMusic;

    /**
     * Temps écoulé du morceau.
     */
    private final TextView txtElapsed;

    /**
     * Durée totale du morceau.
     */
    private final TextView txtDuration;

    /**
     * Bouton déclenchant la lecture ou la pause.
     */
    private final View btnPlay;

    /**
     * Service système Android gérant l'accès aux sessions multimédias actives.
     */
    private final MediaSessionManager mediaSessionManager;

    /**
     * Composant pointant vers le NotificationService, requis pour s'authentifier auprès du MediaSessionManager.
     */
    private final ComponentName notificationServiceComponent;

    /**
     * Contrôleur média attaché à la session de l'application musicale actuellement écoutée.
     */
    private MediaController currentMediaController;

    /**
     * Stratégie de comportement déclenchée lors d'un clic simple ou long sur la zone titre
     * (ouverture ou choix de l'app musicale).
     */
    private final ButtonStrategy buttonStrategy;

    /**
     * Gestionnaire d'Autoplay permettant de lancer l'application musicale si aucune session n'est active.
     */
    private final AutoPlayManager autoPlayManager;

    /**
     * Écouteur réagissant aux événements de démarrage et d'arrêt de la séquence d'Autoplay pour masquer ou réafficher les contrôles.
     */
    private final AutoPlayManager.AutoPlayListener autoPlayListener;

    /**
     * Instance stable de l'observateur d'accent, conservée pour pouvoir se désabonner.
     */
    private final AccentManager.AccentListener accentListener;

    /**
     * Handler du thread principal, rafraîchissant la progression pendant la lecture.
     */
    private final Handler progressHandler = new Handler(Looper.getMainLooper());

    /**
     * Tâche de rafraîchissement périodique de la progression.
     */
    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            updateProgressUI();
            progressHandler.postDelayed(this, PROGRESS_REFRESH_MS);
        }
    };

    /**
     * Écouteur notifié lors de l'apparition, la modification ou la suppression de sessions média actives sur le système.
     */
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChangedListener = this::updateActiveMediaController;

    /**
     * Callback attaché au contrôleur média courant pour recevoir les changements de métadonnées et d'état de lecture.
     */
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        /**
         * Répercute les nouvelles métadonnées (titre, artiste, pochette) sur l'affichage.
         */
        @Override
        public void onMetadataChanged(@Nullable MediaMetadata metadata) {
            updateMediaUI(metadata);
        }

        /**
         * Répercute le nouvel état de lecture (play/pause) sur l'icône du bouton central.
         */
        @Override
        public void onPlaybackStateChanged(@Nullable PlaybackState state) {
            updatePlaybackStateUI(state);
        }
    };

    /**
     * Constructeur utilisé lors de l'instanciation du composant depuis un fichier de layout XML.
     * Inflate le layout, relie les vues, initialise les services médias et attache les écouteurs.
     *
     * @param context Le contexte Android associé.
     * @param attrs   Ensemble d'attributs XML passés au composant.
     */
    public CardMusic(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        // Compact : bandeau de l'accueil en guidage (docs/maquette/MusicCompact.dc.html), mêmes identifiants
        boolean compact = false;
        if (attrs != null) {
            android.content.res.TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.CardMusic);
            compact = a.getBoolean(R.styleable.CardMusic_musicCompact, false);
            a.recycle();
        }
        LayoutInflater.from(context).inflate(compact ? R.layout.card_music_compact : R.layout.card_music, this, true);

        txtSongTitle = findViewById(R.id.txtSongTitle);
        txtArtist = findViewById(R.id.txtArtist);
        imgAlbum = findViewById(R.id.imgAlbum);
        imgDefaultCover = findViewById(R.id.imgDefaultCover);
        layoutTextZone = findViewById(R.id.layoutTextZone);
        layoutControls = findViewById(R.id.layoutControls);
        layoutLoading = findViewById(R.id.layoutLoading);
        layoutProgress = findViewById(R.id.layoutProgress);
        progressMusic = findViewById(R.id.progressMusic);
        txtElapsed = findViewById(R.id.txtElapsed);
        txtDuration = findViewById(R.id.txtDuration);
        btnPlay = findViewById(R.id.btnPlay);
        imgPlayIcon = (ImageView) ((FrameLayout) btnPlay).getChildAt(0);

        autoPlayListener = isRunning -> post(() -> {
            if (isRunning) {
                showLoading();
            } else if (currentMediaController != null) {
                updateMediaUI(currentMediaController.getMetadata());
            } else {
                updateActiveMediaController(null);
            }
        });

        accentListener = color -> {
            ColorStateList tint = ColorStateList.valueOf(color);
            btnPlay.setBackgroundTintList(tint);
            imgPlayIcon.setImageTintList(ColorStateList.valueOf(AccentColors.onAccent(color)));
            progressMusic.setProgressTintList(tint);
            for (int id : new int[]{R.id.dot1, R.id.dot2, R.id.dot3}) {
                findViewById(id).setBackgroundTintList(tint);
            }
        };

        mediaSessionManager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        notificationServiceComponent = new ComponentName(context, NotificationService.class);
        autoPlayManager = AutoPlayManager.getInstance(context);

        btnPlay.setOnClickListener(v -> play());
        findViewById(R.id.btnNext).setOnClickListener(v -> next());
        findViewById(R.id.btnPrev).setOnClickListener(v -> previous());

        buttonStrategy = new ShortcutStrategy(SHORTCUT_TYPE);

        // Les clics ouvrent / choisissent l'app musicale uniquement depuis la zone titre
        layoutTextZone.setOnClickListener(this);
        layoutTextZone.setOnLongClickListener(this);

        showIdle();
    }

    /**
     * Appelée lorsque la vue est attachée à une fenêtre.
     * S'abonne à l'Autoplay, à l'accent et aux sessions média actives.
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();

        AutoPlayManager.addListener(autoPlayListener);
        AccentManager.addListener(getContext(), accentListener);

        if (mediaSessionManager != null) {
            try {
                List<MediaController> controllers = mediaSessionManager.getActiveSessions(notificationServiceComponent);
                updateActiveMediaController(controllers);
                mediaSessionManager.addOnActiveSessionsChangedListener(sessionsChangedListener, notificationServiceComponent);
            } catch (SecurityException e) {
                CarLog.e(TAG, "SecurityException: Notification access permission missing", e);
            } catch (Exception e) {
                CarLog.e(TAG, "Error initializing active media sessions", e);
            }
        }
    }

    /**
     * Sélectionne le premier contrôleur média actif et s'y abonne, ou affiche l'état « aucune
     * musique » si aucune session n'est active.
     *
     * @param controllers Les contrôleurs des sessions actives (peut être null).
     */
    private void updateActiveMediaController(@Nullable List<MediaController> controllers) {
        if (currentMediaController != null) {
            currentMediaController.unregisterCallback(mediaCallback);
        }

        if (controllers != null && !controllers.isEmpty()) {
            currentMediaController = controllers.get(0);
            currentMediaController.registerCallback(mediaCallback);

            updateMediaUI(currentMediaController.getMetadata());
            updatePlaybackStateUI(currentMediaController.getPlaybackState());
        } else {
            currentMediaController = null;
            post(() -> {
                if (AutoPlayManager.isRunning()) {
                    showLoading();
                } else {
                    showIdle();
                }
            });
        }
    }

    /**
     * Met à jour l'icône du bouton central et (re)lance le rafraîchissement de la progression.
     *
     * @param state Le nouvel état de lecture (peut être null).
     */
    private void updatePlaybackStateUI(@Nullable PlaybackState state) {
        boolean isPlaying = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        post(() -> {
            imgPlayIcon.setImageResource(isPlaying ? R.drawable.ic_ui_music_pause : R.drawable.ic_ui_music_play);
            progressHandler.removeCallbacks(progressTicker);
            if (isPlaying) {
                progressHandler.post(progressTicker);
            } else {
                updateProgressUI();
            }
        });
    }

    /**
     * Met à jour titre, artiste et pochette à partir des métadonnées du morceau.
     *
     * @param metadata Les métadonnées (peut être null).
     */
    private void updateMediaUI(@Nullable MediaMetadata metadata) {
        if (metadata == null) {
            post(() -> {
                if (AutoPlayManager.isRunning()) {
                    showLoading();
                } else {
                    showIdle();
                }
            });
            return;
        }

        String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);

        Bitmap cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (cover == null) {
            cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
        }
        final Bitmap finalCover = cover;

        post(() -> {
            if (AutoPlayManager.isRunning()) {
                showLoading();
                return;
            }
            // Session ouverte sans morceau (lecteur lancé mais rien en lecture)
            if (title == null && artist == null && finalCover == null) {
                showIdle();
                return;
            }

            showControls(true);
            txtSongTitle.setText(Objects.requireNonNullElse(title, "Aucune musique"));
            txtSongTitle.setTextColor(getContext().getColor(R.color.ui_text_primary));
            txtArtist.setText(Objects.requireNonNullElse(artist, ""));
            showCover(finalCover);
            updateProgressUI();
        });
    }

    /**
     * État « lancement automatique en cours » : boutons masqués, textes d'attente.
     */
    private void showLoading() {
        txtSongTitle.setText("Lancement de la musique…");
        txtSongTitle.setTextColor(getContext().getColor(R.color.ui_text_tertiary));
        txtArtist.setText("Patientez…");
        showCover(null);
        layoutControls.setVisibility(View.GONE);
        layoutLoading.setVisibility(View.VISIBLE);
        layoutProgress.setVisibility(View.INVISIBLE);
    }

    /**
     * État « aucune lecture » : invite à lancer la musique, ou à choisir l'appli si aucune
     * application musicale n'a encore été choisie.
     */
    private void showIdle() {
        boolean hasApp = !getMusicPackage().isEmpty();
        txtSongTitle.setText(hasApp ? "Aucune musique" : "Aucune appli choisie");
        txtSongTitle.setTextColor(getContext().getColor(R.color.ui_text_tertiary));
        txtArtist.setText(hasApp ? "Appuyez sur lecture pour démarrer" : "Appui long ici pour en choisir une");
        imgPlayIcon.setImageResource(R.drawable.ic_ui_music_play);
        showCover(null);
        showControls(false);
    }

    /**
     * Réaffiche les boutons (fin du lancement automatique).
     *
     * @param withProgress true pour laisser la progression visible (si la durée est connue).
     */
    private void showControls(boolean withProgress) {
        layoutControls.setVisibility(View.VISIBLE);
        layoutLoading.setVisibility(View.GONE);
        if (!withProgress) {
            progressHandler.removeCallbacks(progressTicker);
            layoutProgress.setVisibility(View.INVISIBLE);
        }
    }

    /**
     * Affiche la pochette, ou la pochette par défaut si elle est absente.
     *
     * @param cover La pochette (peut être null).
     */
    private void showCover(@Nullable Bitmap cover) {
        if (cover != null) {
            imgAlbum.setImageBitmap(cover);
            imgAlbum.setVisibility(View.VISIBLE);
            imgDefaultCover.setVisibility(View.GONE);
        } else {
            imgAlbum.setImageDrawable(null);
            imgAlbum.setVisibility(View.GONE);
            imgDefaultCover.setVisibility(View.VISIBLE);
        }
    }

    /**
     * Calcule la position courante du morceau (extrapolée depuis la dernière mise à jour du
     * lecteur) et met à jour la barre et les temps. Masque la progression si la durée est inconnue.
     */
    private void updateProgressUI() {
        MediaController controller = currentMediaController;
        MediaMetadata metadata = controller != null ? controller.getMetadata() : null;
        PlaybackState state = controller != null ? controller.getPlaybackState() : null;
        long duration = metadata != null ? metadata.getLong(MediaMetadata.METADATA_KEY_DURATION) : 0;

        if (duration <= 0 || state == null || state.getPosition() == PlaybackState.PLAYBACK_POSITION_UNKNOWN) {
            layoutProgress.setVisibility(View.INVISIBLE);
            return;
        }

        long position = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING) {
            long elapsedSinceUpdate = SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime();
            position += (long) (elapsedSinceUpdate * state.getPlaybackSpeed());
        }
        position = Math.max(0, Math.min(duration, position));

        progressMusic.setProgress((int) (position * 1000 / duration));
        txtElapsed.setText(formatTime(position));
        txtDuration.setText(formatTime(duration));
        layoutProgress.setVisibility(View.VISIBLE);
    }

    /**
     * @param ms Une durée en millisecondes.
     * @return La durée au format m:ss (ou h:mm:ss au-delà d'une heure).
     */
    private static String formatTime(long ms) {
        long totalSeconds = ms / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        return hours > 0
                ? String.format(Locale.FRANCE, "%d:%02d:%02d", hours, minutes, seconds)
                : String.format(Locale.FRANCE, "%d:%02d", minutes, seconds);
    }

    /**
     * @return Le package de l'application musicale choisie par appui long (vide si aucune).
     */
    private String getMusicPackage() {
        SharedPreferences prefs = getContext().getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
        return prefs.getString(PerfsKey.ShortcutStrategy.getType(SHORTCUT_TYPE), "");
    }

    /**
     * Bascule lecture / pause sur la session active, ou lance l'Autoplay si aucune session.
     */
    public void play() {
        try {
            if (currentMediaController != null) {
                PlaybackState state = currentMediaController.getPlaybackState();
                boolean isPlaying = state != null && state.getState() == PlaybackState.STATE_PLAYING;
                if (isPlaying) {
                    currentMediaController.getTransportControls().pause();
                } else {
                    currentMediaController.getTransportControls().play();
                }
            } else if (autoPlayManager != null) {
                autoPlayManager.startAutoplay();
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error executing play/pause", e);
            if (autoPlayManager != null) autoPlayManager.startAutoplay();
        }
    }

    /**
     * Passe au morceau suivant, ou lance l'Autoplay si aucune session.
     */
    public void next() {
        try {
            if (currentMediaController != null) {
                currentMediaController.getTransportControls().skipToNext();
            } else if (autoPlayManager != null) {
                autoPlayManager.startAutoplay();
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error skipping to next track", e);
            if (autoPlayManager != null) autoPlayManager.startAutoplay();
        }
    }

    /**
     * Revient au morceau précédent, ou lance l'Autoplay si aucune session.
     */
    public void previous() {
        try {
            if (currentMediaController != null) {
                currentMediaController.getTransportControls().skipToPrevious();
            } else if (autoPlayManager != null) {
                autoPlayManager.startAutoplay();
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error skipping to previous track", e);
            if (autoPlayManager != null) autoPlayManager.startAutoplay();
        }
    }

    /**
     * Appelée lorsque la vue est détachée : libère les abonnements et la tâche de progression.
     */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        progressHandler.removeCallbacks(progressTicker);
        AutoPlayManager.removeListener(autoPlayListener);
        AccentManager.removeListener(accentListener);
        if (autoPlayManager != null) autoPlayManager.stop();
        if (currentMediaController != null)
            currentMediaController.unregisterCallback(mediaCallback);
        if (mediaSessionManager != null) {
            try {
                mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsChangedListener);
            } catch (Exception e) {
                CarLog.e(TAG, "Error removing session listener", e);
            }
        }
    }

    /**
     * Tap sur la zone titre : ouvre l'application musicale choisie.
     */
    @Override
    public void onClick(View v) {
        if (buttonStrategy != null) buttonStrategy.onClick(getContext());
    }

    /**
     * Appui long sur la zone titre : choix de l'application musicale.
     */
    @Override
    public boolean onLongClick(View v) {
        return buttonStrategy != null && buttonStrategy.onLongClick(getContext());
    }
}
