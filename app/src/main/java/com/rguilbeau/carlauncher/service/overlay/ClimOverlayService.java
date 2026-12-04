package com.rguilbeau.carlauncher.service.overlay;

import android.annotation.SuppressLint;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.component.CardClim;
import com.rguilbeau.carlauncher.manager.HomeVisibility;
import com.rguilbeau.carlauncher.manager.PermissionManager;
import com.rguilbeau.carlauncher.service.telemetry.TelemetryService;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Barre clim affichée en overlay quand l'accueil n'est pas visible (docs/maquette/ClimOverlay.dc.html).
 * <p>
 * Quand une autre application (Maps, Spotify...) est au premier plan et qu'un réglage clim change
 * ({@link #isNotableChange}), la barre clim ({@link CardClim}, la même que sur l'accueil) apparaît
 * en bas de l'écran, à la même place que sur l'accueil, puis disparaît
 * {@value #HIDE_DELAY_MS} ms après le dernier changement ou le dernier appui. L'interrupteur A/C y
 * reste utilisable. Elle se ferme aussitôt quand l'accueil revient ({@link HomeVisibility}).
 * </p>
 * <p>
 * Comme le bandeau des messages véhicule ({@link com.rguilbeau.carlauncher.service.popup.PopupService}),
 * c'est une fenêtre {@link WindowManager.LayoutParams#TYPE_APPLICATION_OVERLAY} sans voile (les
 * appuis à côté passent à l'application), qui demande l'autorisation « Afficher par-dessus les
 * autres applications » ; sans elle, rien ne s'affiche. Même animation que ce bandeau (fondu et
 * glissement, {@value #ANIMATION_DURATION_MS} ms), mais depuis le bas.
 * </p>
 */
public class ClimOverlayService extends Service {

    private static final String TAG = "ClimOverlayService";

    /**
     * Délai (ms) sans changement ni appui au bout duquel la barre se masque.
     */
    static final long HIDE_DELAY_MS = 4000;

    /**
     * Durée (ms) des animations d'apparition et de disparition (comme les messages véhicule).
     */
    private static final long ANIMATION_DURATION_MS = 250;

    private WindowManager windowManager;

    /**
     * Fenêtre de l'overlay : la barre clim, plus un contour pour la détacher de l'application en
     * dessous. Un appui dessus relance le délai de masquage.
     */
    private FrameLayout overlayView;

    private CardClim cardClim;

    /**
     * Indique si {@link #overlayView} est attachée au {@link #windowManager}.
     */
    private boolean isOverlayAttached = false;

    /**
     * Indique si la barre est affichée ou en train d'apparaître (faux pendant l'animation de sortie).
     */
    private boolean isShowing = false;

    /**
     * Dernier état clim reçu (null = aucun).
     */
    @Nullable
    private ClimState lastState;

    private TelemetryService telemetryService;
    private boolean isBound = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Runnable hideRunnable = this::hideOverlay;

    /**
     * Instance stable de l'observateur, conservée pour pouvoir se désabonner (voir
     * {@link com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property#unbind}). Les
     * notifications arrivent du thread de lecture du bus CAN : on repasse sur le thread principal.
     */
    private final Consumer<ClimState> climObserver = state -> mainHandler.post(() -> onClimChanged(state));

    /**
     * L'accueil revient : la barre de l'accueil prend le relais, l'overlay se ferme aussitôt.
     */
    private final HomeVisibility.Listener homeListener = visible -> {
        if (visible) {
            mainHandler.removeCallbacks(hideRunnable);
            removeOverlay();
        }
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            telemetryService = ((TelemetryService.LocalBinder) service).getService();
            telemetryService.getData().clim.bind(climObserver);
            CarLog.d(TAG, "ClimOverlayService connected to CANbus.");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            telemetryService = null;
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        overlayView = buildOverlayView();
        HomeVisibility.addListener(homeListener);
        isBound = bindService(new Intent(this, TelemetryService.class), serviceConnection, Context.BIND_AUTO_CREATE);
    }

    /**
     * Construit la vue de l'overlay : la barre clim, avec le thème de l'application (la vue est
     * créée hors activité) et un contour de 1 dp. Pas d'ombre : la fenêtre a la taille exacte de
     * la barre, une ombre serait coupée (et une fenêtre plus grande capterait les appuis autour).
     */
    @SuppressLint("ClickableViewAccessibility")
    private FrameLayout buildOverlayView() {
        Context themed = new ContextThemeWrapper(this, R.style.Theme_CarLauncher);

        FrameLayout root = new FrameLayout(themed) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && isShowing) {
                    scheduleHide();
                }
                return super.dispatchTouchEvent(event);
            }
        };

        cardClim = new CardClim(themed, null);
        root.addView(cardClim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        GradientDrawable outline = new GradientDrawable();
        outline.setCornerRadius(getResources().getDimension(R.dimen.ui_card_radius));
        outline.setStroke(Math.round(getResources().getDisplayMetrics().density),
                ContextCompat.getColor(this, R.color.ui_inactive));
        root.setForeground(outline);
        return root;
    }

    /**
     * Nouvel état clim : affiche la barre si un réglage a changé et que l'accueil n'est pas visible.
     */
    private void onClimChanged(@Nullable ClimState state) {
        ClimState previous = lastState;
        lastState = state;
        if (HomeVisibility.isVisible() || !isNotableChange(previous, state)) return;
        showOverlay(state);
    }

    /**
     * Dit si le passage de {@code previous} à {@code next} est un changement de réglage à montrer.
     * <p>
     * Seuls comptent les champs connus avant et après : l'arrivée des premières valeurs (démarrage,
     * trames 1E3, 1D0 et 227 reçues l'une après l'autre) et leur perte (bus CAN coupé) ne
     * déclenchent rien.
     * </p>
     */
    @VisibleForTesting
    static boolean isNotableChange(@Nullable ClimState previous, @Nullable ClimState next) {
        if (previous == null || next == null) return false;
        return changed(previous.temperatureLeft, next.temperatureLeft)
                || changed(previous.temperatureRight, next.temperatureRight)
                || changed(previous.distributionLeft, next.distributionLeft)
                || changed(previous.distributionRight, next.distributionRight)
                || changed(previous.distributionAutoLeft, next.distributionAutoLeft)
                || changed(previous.distributionAutoRight, next.distributionAutoRight)
                || changed(previous.fanSpeed, next.fanSpeed)
                || changed(previous.fanAuto, next.fanAuto)
                || changed(previous.airIntake, next.airIntake)
                || changed(previous.windshieldDemist, next.windshieldDemist)
                || changed(previous.rearDemist, next.rearDemist)
                || changed(previous.acOn, next.acOn);
    }

    private static boolean changed(@Nullable Object before, @Nullable Object after) {
        return before != null && after != null && !Objects.equals(before, after);
    }

    /**
     * Affiche la barre (animation d'entrée si elle n'est pas déjà affichée) et relance le délai de
     * masquage.
     */
    private void showOverlay(@NonNull ClimState state) {
        scheduleHide();
        if (isShowing) return;

        if (!isOverlayAttached) {
            if (!PermissionManager.hasOverlayPermission(this)) {
                CarLog.w(TAG, "Overlay permission missing, clim overlay skipped");
                mainHandler.removeCallbacks(hideRunnable);
                return;
            }
            // État affiché tout de suite, sans attendre la liaison de la barre au service
            cardClim.setState(state);
            try {
                windowManager.addView(overlayView, buildLayoutParams());
                isOverlayAttached = true;
            } catch (Exception e) {
                CarLog.e(TAG, "Failed to display clim overlay", e);
                mainHandler.removeCallbacks(hideRunnable);
                return;
            }
            overlayView.setAlpha(0f);
            overlayView.setTranslationY(slideDistance());
        }

        // Annule aussi une animation de sortie en cours (son retrait n'est pas exécuté)
        isShowing = true;
        overlayView.animate().cancel();
        overlayView.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ANIMATION_DURATION_MS)
                .start();
    }

    private void scheduleHide() {
        mainHandler.removeCallbacks(hideRunnable);
        mainHandler.postDelayed(hideRunnable, HIDE_DELAY_MS);
    }

    /**
     * Masque la barre : animation de sortie (fondu et glissement vers le bas), puis retrait.
     */
    private void hideOverlay() {
        if (!isOverlayAttached || !isShowing) return;
        isShowing = false;
        overlayView.animate().cancel();
        overlayView.animate()
                .alpha(0f)
                .translationY(slideDistance())
                .setDuration(ANIMATION_DURATION_MS)
                .withEndAction(this::removeOverlay)
                .start();
    }

    /**
     * Retire immédiatement la barre de l'écran, si elle y est.
     */
    private void removeOverlay() {
        isShowing = false;
        if (!isOverlayAttached) return;
        overlayView.animate().cancel();
        try {
            windowManager.removeView(overlayView);
        } catch (Exception e) {
            CarLog.e(TAG, "Failed to remove clim overlay", e);
        }
        isOverlayAttached = false;
    }

    private float slideDistance() {
        return getResources().getDimension(com.intuit.sdp.R.dimen._20sdp);
    }

    /**
     * Fenêtre en bas de l'écran, à la place de la barre de l'accueil (marges {@code ui_margin}),
     * sans prendre le focus pour ne pas gêner l'application en cours.
     */
    private WindowManager.LayoutParams buildLayoutParams() {
        int margin = getResources().getDimensionPixelSize(R.dimen.ui_margin);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                getResources().getDisplayMetrics().widthPixels - 2 * margin,
                getResources().getDimensionPixelSize(R.dimen.ui_clim_bar_height),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        params.y = margin;
        return params;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        try {
            HomeVisibility.removeListener(homeListener);
            if (isBound) {
                if (telemetryService != null) {
                    telemetryService.getData().clim.unbind(climObserver);
                }
                unbindService(serviceConnection);
                isBound = false;
            }
            mainHandler.removeCallbacksAndMessages(null);
            removeOverlay();
        } catch (Exception e) {
            CarLog.e(TAG, "Erreur nettoyage onDestroy", e);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
