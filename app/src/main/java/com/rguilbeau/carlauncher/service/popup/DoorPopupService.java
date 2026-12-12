package com.rguilbeau.carlauncher.service.popup;

import android.animation.ValueAnimator;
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
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.component.DoorCarView;
import com.rguilbeau.carlauncher.manager.PermissionManager;
import com.rguilbeau.carlauncher.manager.VehicleAlertVisibility;
import com.rguilbeau.carlauncher.service.telemetry.TelemetryService;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.DoorState;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.function.Consumer;

/**
 * Popup ouvrants (trame CAN 220), qui remplace celle de l'autoradio (coupée par
 * {@code settings put system KeyDoorNotShow 1}, voir install.bat). Maquette :
 * docs/maquette/DoorPopup.dc.html et DoorStates.dc.html.
 * <p>
 * Règles, toutes contact mis (moteur démarré ou non) ; contact coupé, rien ne s'affiche :
 * </p>
 * <ul>
 *     <li><b>Affichage</b> : à chaque nouvelle ouverture d'un ouvrant ({@link #shouldShow}), y
 *     compris s'il est déjà ouvert à la première trame reçue ou quand le contact est mis.
 *     Par-dessus tout, accueil compris. Pendant l'affichage, le dessin suit l'état sans rejouer
 *     l'animation.</li>
 *     <li><b>Masquage automatique</b> : tout refermé, « Tout est fermé » pendant
 *     {@value #ALL_CLOSED_DELAY_MS} ms, puis disparition (annulée si un ouvrant se rouvre). Aucun
 *     délai tant qu'un ouvrant reste ouvert. Disparition immédiate si le contact est coupé ou si
 *     la trame 220 n'arrive plus depuis {@value #STALE_AFTER_MS} ms (bus coupé).</li>
 *     <li><b>Masquage manuel</b> : le bouton × la ferme.</li>
 *     <li><b>Réaffichage</b> : seulement à une nouvelle ouverture, jamais sur une fermeture.</li>
 * </ul>
 * <p>
 * Comme le bandeau des messages véhicule ({@link PopupService}) : fenêtre
 * {@link WindowManager.LayoutParams#TYPE_APPLICATION_OVERLAY} sous la bande overlay, centrée,
 * sans voile, même animation. Si un message véhicule est affiché, la popup se place
 * {@code ui_gap} dessous ({@link VehicleAlertVisibility}) et remonte quand il disparaît.
 * </p>
 */
public class DoorPopupService extends Service {

    private static final String TAG = "DoorPopupService";

    /** Durée (ms) de « Tout est fermé » avant la disparition. */
    static final long ALL_CLOSED_DELAY_MS = 2000;

    /** Sans trame 220 depuis ce délai (ms), l'état des ouvrants est périmé : la popup se ferme. */
    static final long STALE_AFTER_MS = 2000;

    /** Période (ms) de la vérification de fraîcheur pendant l'affichage. */
    private static final long STALE_CHECK_MS = 1000;

    /** Durée (ms) des animations (comme les messages véhicule). */
    private static final long ANIMATION_DURATION_MS = 250;

    private WindowManager windowManager;
    private View popupView;
    private DoorCarView carView;
    private TextView kickerView;
    private TextView titleView;
    private TextView detailView;

    /** Paramètres de la fenêtre attachée (null si elle ne l'est pas). */
    @Nullable
    private WindowManager.LayoutParams params;

    /** La fenêtre est attachée au {@link #windowManager}. */
    private boolean isAttached = false;

    /** La popup est affichée ou en train d'apparaître (faux pendant l'animation de sortie). */
    private boolean isShowing = false;

    /** Dernier état des ouvrants reçu (null = aucun). */
    @Nullable
    private DoorState lastDoors;

    /** Contact mis. */
    private boolean contactOn = false;

    @Nullable
    private ValueAnimator moveAnimator;

    private TelemetryService telemetryService;
    private boolean isBound = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Runnable allClosedRunnable = this::hidePopup;

    private final Runnable staleCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isShowing) return;
            if (!isFresh()) {
                CarLog.d(TAG, "Trame 220 absente, popup ouvrants fermée");
                hidePopup();
                return;
            }
            mainHandler.postDelayed(this, STALE_CHECK_MS);
        }
    };

    /** Observateurs conservés pour pouvoir se désabonner ; repassent sur le thread principal. */
    private final Consumer<DoorState> doorsObserver = s -> mainHandler.post(() -> onDoorsChanged(s));
    private final Consumer<Boolean> contactObserver = on -> mainHandler.post(() -> onContactChanged(on));

    private final VehicleAlertVisibility.Listener alertListener = height -> moveToTarget();

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            telemetryService = ((TelemetryService.LocalBinder) service).getService();
            telemetryService.getData().contactOn.bind(contactObserver);
            telemetryService.getData().doors.bind(doorsObserver);
            CarLog.d(TAG, "DoorPopupService connected to CANbus.");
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

        Context themed = new ContextThemeWrapper(this, R.style.Theme_CarLauncher);
        popupView = LayoutInflater.from(themed).inflate(R.layout.popup_doors, null);
        carView = popupView.findViewById(R.id.doors_car);
        kickerView = popupView.findViewById(R.id.doors_kicker);
        titleView = popupView.findViewById(R.id.doors_title);
        detailView = popupView.findViewById(R.id.doors_detail);
        popupView.findViewById(R.id.doors_close).setOnClickListener(v -> hidePopup());

        VehicleAlertVisibility.addListener(alertListener);
        isBound = bindService(new Intent(this, TelemetryService.class), serviceConnection, Context.BIND_AUTO_CREATE);
    }

    /**
     * Dit s'il faut faire apparaître la popup (masquée) pour le passage de {@code previous} à
     * {@code next} : un ouvrant vient de s'ouvrir. Sans état précédent (première trame), tout
     * ouvrant ouvert compte.
     */
    @VisibleForTesting
    static boolean shouldShow(@Nullable DoorState previous, @NonNull DoorState next) {
        return next.anyOpen() && next.hasNewOpening(previous);
    }

    private void onDoorsChanged(@NonNull DoorState next) {
        DoorState previous = lastDoors;
        lastDoors = next;
        if (!contactOn) return;

        if (isShowing) {
            bind(next);
            mainHandler.removeCallbacks(allClosedRunnable);
            if (!next.anyOpen()) mainHandler.postDelayed(allClosedRunnable, ALL_CLOSED_DELAY_MS);
            return;
        }
        if (shouldShow(previous, next)) showPopup(next);
    }

    private void onContactChanged(boolean on) {
        boolean wasOn = contactOn;
        contactOn = on;
        if (!on) {
            hidePopup();
            return;
        }
        // Contact mis avec un ouvrant déjà ouvert (porte conducteur, coffre oublié...)
        if (!wasOn && lastDoors != null && lastDoors.anyOpen() && isFresh()) {
            showPopup(lastDoors);
        }
    }

    /** La dernière trame 220 date de moins de {@link #STALE_AFTER_MS}. */
    private boolean isFresh() {
        if (telemetryService == null) return false;
        long last = telemetryService.getData().doorsLastFrameNanos.get();
        return last != 0 && (System.nanoTime() - last) / 1_000_000L <= STALE_AFTER_MS;
    }

    /**
     * Remplit la popup avec {@code state} : dessin, titre, détail, contour ambre si un ouvrant est
     * ouvert.
     */
    private void bind(@NonNull DoorState state) {
        boolean open = state.anyOpen();
        int accent = ContextCompat.getColor(this, open ? R.color.ui_warning : R.color.ui_inactive);

        carView.setState(state);
        titleView.setText(state.title());
        String detail = state.detail();
        detailView.setText(detail);
        detailView.setVisibility(detail == null ? View.GONE : View.VISIBLE);
        kickerView.setTextColor(ContextCompat.getColor(this, open ? R.color.ui_warning : R.color.ui_text_secondary));

        GradientDrawable card = new GradientDrawable();
        card.setColor(ContextCompat.getColor(this, R.color.ui_card));
        card.setCornerRadius(getResources().getDimension(R.dimen.ui_card_radius));
        card.setStroke(Math.round(2 * getResources().getDisplayMetrics().density), accent);
        popupView.setBackground(card);
    }

    private void showPopup(@NonNull DoorState state) {
        mainHandler.removeCallbacks(allClosedRunnable);
        bind(state);

        if (!isAttached) {
            if (!PermissionManager.hasOverlayPermission(this)) {
                CarLog.w(TAG, "Overlay permission missing, door popup skipped: " + state);
                return;
            }
            params = buildLayoutParams();
            try {
                windowManager.addView(popupView, params);
                isAttached = true;
            } catch (Exception e) {
                CarLog.e(TAG, "Failed to display door popup", e);
                params = null;
                return;
            }
            popupView.setAlpha(0f);
            popupView.setTranslationY(-slideDistance());
        }

        // Annule aussi une animation de sortie en cours (son retrait n'est pas exécuté)
        isShowing = true;
        popupView.animate().cancel();
        popupView.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(ANIMATION_DURATION_MS)
                .start();

        mainHandler.removeCallbacks(staleCheckRunnable);
        mainHandler.postDelayed(staleCheckRunnable, STALE_CHECK_MS);
    }

    /**
     * Masque la popup : animation de sortie (fondu et glissement vers le haut), puis retrait.
     */
    private void hidePopup() {
        mainHandler.removeCallbacks(allClosedRunnable);
        mainHandler.removeCallbacks(staleCheckRunnable);
        if (!isAttached || !isShowing) return;
        isShowing = false;
        popupView.animate().cancel();
        popupView.animate()
                .alpha(0f)
                .translationY(-slideDistance())
                .setDuration(ANIMATION_DURATION_MS)
                .withEndAction(this::removePopup)
                .start();
    }

    private void removePopup() {
        isShowing = false;
        if (moveAnimator != null) moveAnimator.cancel();
        if (!isAttached) return;
        popupView.animate().cancel();
        try {
            windowManager.removeView(popupView);
        } catch (Exception e) {
            CarLog.e(TAG, "Failed to remove door popup", e);
        }
        isAttached = false;
        params = null;
    }

    /**
     * Position verticale de la fenêtre : sous la bande overlay, ou sous le message véhicule s'il
     * est affiché.
     */
    private int targetY() {
        int top = getResources().getDimensionPixelSize(R.dimen.ui_vehicle_alert_top);
        int alertHeight = VehicleAlertVisibility.getHeight();
        return alertHeight > 0
                ? top + alertHeight + getResources().getDimensionPixelSize(R.dimen.ui_gap)
                : top;
    }

    /**
     * Le message véhicule apparaît ou disparaît : la fenêtre glisse à sa nouvelle place.
     */
    private void moveToTarget() {
        if (!isAttached || params == null) return;
        int from = params.y;
        int to = targetY();
        if (moveAnimator != null) moveAnimator.cancel();
        if (from == to) return;

        moveAnimator = ValueAnimator.ofInt(from, to);
        moveAnimator.setDuration(ANIMATION_DURATION_MS);
        moveAnimator.addUpdateListener(a -> {
            if (!isAttached || params == null) return;
            params.y = (int) a.getAnimatedValue();
            try {
                windowManager.updateViewLayout(popupView, params);
            } catch (Exception e) {
                CarLog.e(TAG, "Failed to move door popup", e);
            }
        });
        moveAnimator.start();
    }

    private float slideDistance() {
        return getResources().getDimension(com.intuit.sdp.R.dimen._20sdp);
    }

    private WindowManager.LayoutParams buildLayoutParams() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                getResources().getDimensionPixelSize(R.dimen.ui_vehicle_alert_width),
                getResources().getDimensionPixelSize(R.dimen.ui_door_popup_height),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = targetY();
        return p;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        try {
            VehicleAlertVisibility.removeListener(alertListener);
            if (isBound) {
                if (telemetryService != null) {
                    telemetryService.getData().doors.unbind(doorsObserver);
                    telemetryService.getData().contactOn.unbind(contactObserver);
                }
                unbindService(serviceConnection);
                isBound = false;
            }
            mainHandler.removeCallbacksAndMessages(null);
            removePopup();
        } catch (Exception e) {
            CarLog.e(TAG, "Erreur nettoyage onDestroy", e);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
