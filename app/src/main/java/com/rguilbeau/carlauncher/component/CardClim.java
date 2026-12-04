package com.rguilbeau.carlauncher.component;

import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.ColorStateList;
import android.os.IBinder;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.service.telemetry.TelemetryService;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;
import com.rguilbeau.carlauncher.service.telemetry.canbus.qf.QfClimCommand;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Barre clim de l'accueil (docs/maquette/ClimBar.dc.html), en lecture seule.
 * <p>
 * Affiche le {@link ClimState} lu sur le bus CAN via le {@link TelemetryService} : températures, répartition de chaque côté (bonhomme + flèches,
 * badge AUTO), soufflerie (8 barres, AUTO ou OFF), pictogrammes affichés seulement quand ils
 * sont actifs (air intérieur / extérieur forcé, désembuage avant / arrière) et interrupteur A/C.
 * Les informations encore inconnues sont affichées « -- ».
 * </p>
 * <p>
 * L'interrupteur A/C reflète l'état lu ; un appui demande l'inverse à l'autoradio QF
 * ({@link QfClimCommand}), qui le relaie au boîtier CAN. En attendant que le module clim le
 * confirme sur le bus (1D0), l'interrupteur est « en attente » : bouton au milieu qui clignote,
 * piste en accent atténué, libellé « ON… » / « OFF… ». Sans confirmation au bout de
 * {@value #AC_PENDING_TIMEOUT_MS} ms, il revient à l'état lu.
 * </p>
 */
public class CardClim extends FrameLayout {

    /**
     * Tag d'identification utilisé pour les journaux d'erreurs et de débogage (Logcat).
     */
    private static final String TAG = "CardClim";

    /**
     * Hauteurs des 8 barres de soufflerie (dp), de la plus basse à la plus haute.
     */
    private static final int[] FAN_BAR_HEIGHTS_DP = {6, 8, 10, 12, 14, 16, 18, 20};

    /**
     * Délai (ms) au-delà duquel une commande A/C non confirmée par le bus est abandonnée.
     */
    static final long AC_PENDING_TIMEOUT_MS = 3000;

    /**
     * Durée (ms) du glissement du bouton et du fondu de couleur de la piste.
     */
    private static final long SWITCH_ANIMATION_MS = 200;

    /**
     * Demi-période (ms) du clignotement du bouton en attente (cycle complet de 0,9 s).
     */
    private static final long SWITCH_BLINK_HALF_PERIOD_MS = 450;

    /**
     * Opacité minimale du bouton qui clignote.
     */
    private static final float SWITCH_BLINK_MIN_ALPHA = 0.35f;

    /**
     * Opacité de la piste en attente (accent à 38 %).
     */
    private static final int SWITCH_PENDING_TRACK_ALPHA = Math.round(255 * 0.38f);

    /**
     * Course du bouton (dp) : piste de 60, bouton de 26, marges de 4.
     */
    private static final float SWITCH_TRAVEL_DP = 60 - 26 - 2 * 4;

    private final TextView txtTempLeft;
    private final TextView txtTempRight;
    private final ImageView imgSeatLeft;
    private final ImageView imgSeatRight;
    private final ImageView[] arrowsLeft;
    private final ImageView[] arrowsRight;
    private final TextView badgeAutoLeft;
    private final TextView badgeAutoRight;
    private final ImageView imgFan;
    private final LinearLayout layoutFanBars;
    private final TextView txtFan;
    private final TextView badgeFanAuto;
    private final View chipAirInterior;
    private final View chipAirExterior;
    private final View chipDemistFront;
    private final View chipDemistRear;
    /** Calques teintés en accent (voiture, pictogrammes de désembuage). */
    private final ImageView[] chipAccentLayers;
    /** Calques teintés du fond de la pastille (flèches « découpées » dans la voiture). */
    private final ImageView[] chipCutLayers;
    private final View btnAc;

    /**
     * État A/C demandé et pas encore confirmé par le bus (null = aucune commande en attente).
     */
    @Nullable
    private Boolean acPendingTarget;

    /**
     * Abandon de la commande A/C en attente, faute de confirmation.
     */
    private final Runnable acPendingTimeout = () -> {
        CarLog.w(TAG, "A/C command not confirmed after " + AC_PENDING_TIMEOUT_MS + " ms");
        clearAcPending();
        render();
    };

    /**
     * Position (translation X, px) visée par le bouton de l'interrupteur (NaN = jamais placé).
     */
    private float switchKnobTarget = Float.NaN;

    /**
     * Couleur visée par la piste de l'interrupteur (null = jamais colorée).
     */
    @Nullable
    private Integer switchTrackTarget;

    private ValueAnimator switchTrackAnimator;

    private ObjectAnimator switchBlinkAnimator;

    /**
     * Instance stable de l'observateur d'accent, conservée pour pouvoir se désabonner.
     */
    private final AccentManager.AccentListener accentListener = color -> {
        accentColor = color;
        render();
    };

    /**
     * Couleur d'accent courante.
     */
    @ColorInt
    private int accentColor;

    /**
     * État affiché.
     */
    private ClimState state = ClimState.UNKNOWN;

    /**
     * Référence vers le service de télémétrie de la voiture.
     */
    private TelemetryService telemetryService;

    /**
     * Indicateur d'état précisant si la vue est actuellement connectée (bind) au service de télémétrie.
     */
    private boolean isBound = false;

    /**
     * Instance stable de l'observateur, conservée pour pouvoir se désabonner via
     * {@link com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property#unbind}.
     */
    private final Consumer<ClimState> climObserver = climState -> post(() -> setState(climState));

    /**
     * Gestionnaire de connexion entre la vue et le service de télémétrie.
     */
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            TelemetryService.LocalBinder binder = (TelemetryService.LocalBinder) service;
            telemetryService = binder.getService();
            telemetryService.getData().clim.bind(climObserver);
            isBound = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            isBound = false;
            telemetryService = null;
        }
    };

    public CardClim(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        LayoutInflater.from(context).inflate(R.layout.card_clim, this, true);

        txtTempLeft = findViewById(R.id.txtTempLeft);
        txtTempRight = findViewById(R.id.txtTempRight);
        imgSeatLeft = findViewById(R.id.imgSeatLeft);
        imgSeatRight = findViewById(R.id.imgSeatRight);
        arrowsLeft = new ImageView[]{findViewById(R.id.arrowWindshieldLeft), findViewById(R.id.arrowVentsLeft), findViewById(R.id.arrowFeetLeft)};
        arrowsRight = new ImageView[]{findViewById(R.id.arrowWindshieldRight), findViewById(R.id.arrowVentsRight), findViewById(R.id.arrowFeetRight)};
        badgeAutoLeft = findViewById(R.id.badgeAutoLeft);
        badgeAutoRight = findViewById(R.id.badgeAutoRight);
        imgFan = findViewById(R.id.imgFan);
        layoutFanBars = findViewById(R.id.layoutFanBars);
        txtFan = findViewById(R.id.txtFan);
        badgeFanAuto = findViewById(R.id.badgeFanAuto);
        chipAirInterior = findViewById(R.id.chipAirInterior);
        chipAirExterior = findViewById(R.id.chipAirExterior);
        chipDemistFront = findViewById(R.id.chipDemistFront);
        chipDemistRear = findViewById(R.id.chipDemistRear);
        chipAccentLayers = new ImageView[]{findViewById(R.id.imgAirInteriorCar), findViewById(R.id.imgAirExteriorCar),
                findViewById(R.id.imgAirExteriorIn), findViewById(R.id.imgDemistFront), findViewById(R.id.imgDemistRear)};
        chipCutLayers = new ImageView[]{findViewById(R.id.imgAirInteriorCut), findViewById(R.id.imgAirExteriorCut)};
        btnAc = findViewById(R.id.btnAc);
        setupSwitch(btnAc, R.drawable.ic_clim_ac, "A/C");
        btnAc.setOnClickListener(v -> {
            // État inconnu, clim éteinte ou commande déjà en attente : rien à basculer
            if (state.acOn == null || state.isOff() || acPendingTarget != null) return;
            acPendingTarget = !state.acOn;
            QfClimCommand.setAcOn(getContext(), acPendingTarget);
            postDelayed(acPendingTimeout, AC_PENDING_TIMEOUT_MS);
            render();
        });

        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < FAN_BAR_HEIGHTS_DP.length; i++) {
            View bar = new View(context);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    Math.round(5 * density), Math.round(FAN_BAR_HEIGHTS_DP[i] * density));
            if (i > 0) params.setMarginStart(Math.round(3 * density));
            bar.setLayoutParams(params);
            bar.setBackgroundResource(R.drawable.bg_ui_badge_dev);
            layoutFanBars.addView(bar);
        }

        accentColor = ContextCompat.getColor(context, AccentManager.DEFAULT_ACCENT.colorRes);
        render();
    }

    /**
     * Affiche un nouvel état de la clim. À appeler sur le thread principal.
     *
     * @param state Le nouvel état (null = inconnu).
     */
    public void setState(@Nullable ClimState state) {
        this.state = state != null ? state : ClimState.UNKNOWN;
        // Commande A/C confirmée par le bus, ou devenue sans objet (clim éteinte, état perdu)
        if (acPendingTarget != null && (this.state.acOn == null || this.state.isOff()
                || acPendingTarget.equals(this.state.acOn))) {
            clearAcPending();
        }
        render();
    }

    private void clearAcPending() {
        acPendingTarget = null;
        removeCallbacks(acPendingTimeout);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AccentManager.addListener(getContext(), accentListener);
        try {
            getContext().bindService(new Intent(getContext(), TelemetryService.class), serviceConnection, Context.BIND_AUTO_CREATE);
        } catch (Exception e) {
            CarLog.e(TAG, "Error binding to TelemetryService", e);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AccentManager.removeListener(accentListener);
        // Vue détachée (overlay masqué...) : on oublie la commande en attente et les animations
        clearAcPending();
        if (switchTrackAnimator != null) switchTrackAnimator.cancel();
        if (switchBlinkAnimator != null) switchBlinkAnimator.cancel();
        btnAc.findViewById(R.id.switchKnob).setAlpha(1f);
        switchKnobTarget = Float.NaN;
        switchTrackTarget = null;
        if (isInEditMode()) return;
        try {
            if (isBound) {
                if (telemetryService != null) {
                    telemetryService.getData().clim.unbind(climObserver);
                }
                getContext().unbindService(serviceConnection);
                isBound = false;
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error disconnecting telemetry service", e);
        }
    }

    /**
     * Applique {@link #state} et {@link #accentColor} à toutes les vues.
     */
    private void render() {
        Context context = getContext();
        int textPrimary = ContextCompat.getColor(context, R.color.ui_text_primary);
        int textSecondary = ContextCompat.getColor(context, R.color.ui_text_secondary);
        int textOff = ContextCompat.getColor(context, R.color.ui_text_off);
        int inactive = ContextCompat.getColor(context, R.color.ui_inactive);
        int card = ContextCompat.getColor(context, R.color.ui_card);
        int accentSoft = ColorUtils.setAlphaComponent(accentColor, 36);

        boolean off = state.isOff();

        // Températures
        int tempColor = off ? textOff : textPrimary;
        txtTempLeft.setText(formatTemperature(state.temperatureLeft));
        txtTempLeft.setTextColor(tempColor);
        txtTempRight.setText(formatTemperature(state.temperatureRight));
        txtTempRight.setTextColor(tempColor);

        // Répartition
        int seatColor = off ? 0xFF3A424D : ContextCompat.getColor(context, R.color.ui_text_tertiary);
        imgSeatLeft.setImageTintList(ColorStateList.valueOf(seatColor));
        imgSeatRight.setImageTintList(ColorStateList.valueOf(seatColor));
        renderDistribution(arrowsLeft, badgeAutoLeft, state.distributionLeft, state.distributionAutoLeft, off, inactive, accentSoft);
        renderDistribution(arrowsRight, badgeAutoRight, state.distributionRight, state.distributionAutoRight, off, inactive, accentSoft);

        // Soufflerie
        boolean fanAuto = !off && Boolean.TRUE.equals(state.fanAuto);
        int fan = state.fanSpeed != null ? Math.max(0, Math.min(ClimState.FAN_MAX, state.fanSpeed)) : 0;
        imgFan.setImageTintList(ColorStateList.valueOf(off ? textOff : textSecondary));
        layoutFanBars.setVisibility(fanAuto ? View.GONE : View.VISIBLE);
        for (int i = 0; i < layoutFanBars.getChildCount(); i++) {
            layoutFanBars.getChildAt(i).setBackgroundTintList(ColorStateList.valueOf(i < fan ? accentColor : inactive));
        }
        badgeFanAuto.setVisibility(fanAuto ? View.VISIBLE : View.GONE);
        styleAutoBadge(badgeFanAuto, accentSoft);
        txtFan.setVisibility(fanAuto ? View.GONE : View.VISIBLE);
        if (off) {
            txtFan.setText("OFF");
            txtFan.setTextColor(textSecondary);
            txtFan.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            txtFan.setTypeface(ResourcesCompat.getFont(context, R.font.inter_bold));
        } else {
            txtFan.setTypeface(ResourcesCompat.getFont(context, R.font.compteur_407));
            txtFan.setText(state.fanSpeed != null ? String.valueOf(fan) : "--");
            txtFan.setTextColor(textPrimary);
            txtFan.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        }

        // Pictogrammes d'état : visibles seulement quand ils sont actifs
        boolean airInterior = !off && state.airIntake == ClimState.AirIntake.INTERIOR;
        boolean airExterior = !off && state.airIntake == ClimState.AirIntake.EXTERIOR;
        chipAirInterior.setVisibility(airInterior ? View.VISIBLE : View.GONE);
        chipAirExterior.setVisibility(airExterior ? View.VISIBLE : View.GONE);
        chipDemistFront.setVisibility(!off && Boolean.TRUE.equals(state.windshieldDemist) ? View.VISIBLE : View.GONE);
        chipDemistRear.setVisibility(!off && Boolean.TRUE.equals(state.rearDemist) ? View.VISIBLE : View.GONE);
        // Fond plein (accent à 14 % sur la carte) : les flèches découpées en reprennent la couleur
        int chipSolid = ColorUtils.compositeColors(accentSoft, card);
        for (View chip : new View[]{chipAirInterior, chipAirExterior, chipDemistFront, chipDemistRear}) {
            chip.setBackgroundTintList(ColorStateList.valueOf(chipSolid));
        }
        for (ImageView layer : chipAccentLayers) layer.setImageTintList(ColorStateList.valueOf(accentColor));
        for (ImageView layer : chipCutLayers) layer.setImageTintList(ColorStateList.valueOf(chipSolid));

        // A/C
        renderSwitch(btnAc, state.acOn != null, !off && Boolean.TRUE.equals(state.acOn), acPendingTarget, textSecondary, inactive);
    }

    /**
     * Prépare un interrupteur (layout view_clim_switch) : icône et libellé.
     */
    private static void setupSwitch(View button, int iconRes, String label) {
        ((ImageView) button.findViewById(R.id.imgSwitchIcon)).setImageResource(iconRes);
        ((TextView) button.findViewById(R.id.txtSwitchLabel)).setText(label);
        button.setContentDescription(label);
    }

    /**
     * Affiche l'état d'un interrupteur : ON / OFF (ou « -- » si inconnu), icône et piste en accent
     * quand il est activé, bouton à droite. En attente d'une commande ({@code pendingTarget} non
     * null) : libellé « ON… » / « OFF… », bouton au milieu qui clignote, piste en accent atténué.
     * Le bouton glisse et la piste change de couleur en fondu.
     */
    private void renderSwitch(View button, boolean known, boolean on, @Nullable Boolean pendingTarget,
                              int textSecondary, int inactive) {
        boolean pending = pendingTarget != null;
        ((ImageView) button.findViewById(R.id.imgSwitchIcon)).setImageTintList(
                ColorStateList.valueOf(on && !pending ? accentColor : textSecondary));
        String label = pending ? (pendingTarget ? "ON…" : "OFF…") : known ? (on ? "ON" : "OFF") : "--";
        ((TextView) button.findViewById(R.id.txtSwitchState)).setText(label);

        int trackColor = pending ? ColorUtils.setAlphaComponent(accentColor, SWITCH_PENDING_TRACK_ALPHA)
                : on ? accentColor : inactive;
        animateSwitchTrack(button.findViewById(R.id.switchTrack), trackColor);

        View knob = button.findViewById(R.id.switchKnob);
        float travel = SWITCH_TRAVEL_DP * getResources().getDisplayMetrics().density;
        if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) travel = -travel;
        animateSwitchKnob(knob, pending ? travel / 2 : on ? travel : 0f);
        blinkSwitchKnob(knob, pending);

        ViewCompat.setStateDescription(button, pending ? "en cours" : known ? (on ? "activé" : "désactivé") : "inconnu");
    }

    /**
     * Fait glisser le bouton de l'interrupteur vers {@code target} (translation X). Placé sans
     * animation la première fois.
     */
    private void animateSwitchKnob(View knob, float target) {
        if (target == switchKnobTarget) return;
        boolean first = Float.isNaN(switchKnobTarget);
        switchKnobTarget = target;
        knob.animate().cancel();
        if (first) {
            knob.setTranslationX(target);
        } else {
            knob.animate().translationX(target).setDuration(SWITCH_ANIMATION_MS)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    /**
     * Change la couleur de la piste en fondu vers {@code color}. Colorée sans animation la
     * première fois.
     */
    private void animateSwitchTrack(View track, @ColorInt int color) {
        if (switchTrackTarget != null && switchTrackTarget == color) return;
        Integer from = switchTrackTarget;
        switchTrackTarget = color;
        if (switchTrackAnimator != null) switchTrackAnimator.cancel();
        if (from == null) {
            track.setBackgroundTintList(ColorStateList.valueOf(color));
            return;
        }
        // Part de la couleur réellement affichée (une animation en cours a pu être interrompue)
        ColorStateList current = track.getBackgroundTintList();
        int start = current != null ? current.getDefaultColor() : from;
        switchTrackAnimator = ValueAnimator.ofObject(new ArgbEvaluator(), start, color);
        switchTrackAnimator.setDuration(SWITCH_ANIMATION_MS);
        switchTrackAnimator.addUpdateListener(a ->
                track.setBackgroundTintList(ColorStateList.valueOf((int) a.getAnimatedValue())));
        switchTrackAnimator.start();
    }

    /**
     * Fait clignoter le bouton (opacité 100 % ↔ 35 %) tant que {@code blink} est vrai.
     */
    private void blinkSwitchKnob(View knob, boolean blink) {
        boolean running = switchBlinkAnimator != null && switchBlinkAnimator.isStarted();
        if (blink == running) return;
        if (blink) {
            switchBlinkAnimator = ObjectAnimator.ofFloat(knob, View.ALPHA, 1f, SWITCH_BLINK_MIN_ALPHA);
            switchBlinkAnimator.setDuration(SWITCH_BLINK_HALF_PERIOD_MS);
            switchBlinkAnimator.setRepeatMode(ValueAnimator.REVERSE);
            switchBlinkAnimator.setRepeatCount(ValueAnimator.INFINITE);
            switchBlinkAnimator.start();
        } else {
            switchBlinkAnimator.cancel();
            knob.setAlpha(1f);
        }
    }

    /**
     * Colore les 3 flèches d'un côté (active = accent, inactive = gris) ou les masque en AUTO.
     */
    private void renderDistribution(ImageView[] arrows, TextView badgeAuto, @Nullable ClimState.Distribution distribution,
                                    @Nullable Boolean auto, boolean off, int inactive, int accentSoft) {
        boolean isAuto = !off && Boolean.TRUE.equals(auto);
        boolean windshieldForced = !off && Boolean.TRUE.equals(state.windshieldDemist);
        boolean[] active = distribution == null || off
                ? new boolean[]{false, false, false}
                : new boolean[]{distribution.windshield || windshieldForced, distribution.vents, distribution.feet};

        for (int i = 0; i < arrows.length; i++) {
            arrows[i].setVisibility(isAuto ? View.INVISIBLE : View.VISIBLE);
            arrows[i].setImageTintList(ColorStateList.valueOf(active[i] ? accentColor : inactive));
        }
        badgeAuto.setVisibility(isAuto ? View.VISIBLE : View.GONE);
        styleAutoBadge(badgeAuto, accentSoft);
    }

    private void styleAutoBadge(TextView badge, int accentSoft) {
        badge.setTextColor(accentColor);
        badge.setBackgroundTintList(ColorStateList.valueOf(accentSoft));
    }

    /**
     * @param celsius La température de consigne (null = inconnue).
     * @return « 21.5° », « 22° », « MIN », « MAX » ou « -- ».
     */
    static String formatTemperature(@Nullable Double celsius) {
        if (celsius == null) return "--";
        if (celsius == ClimState.TEMP_MIN) return "MIN";
        if (celsius == ClimState.TEMP_MAX) return "MAX";
        if (celsius == Math.rint(celsius)) return String.format(Locale.FRANCE, "%d°", celsius.longValue());
        // Point décimal (et non virgule), comme sur le compteur
        return String.format(Locale.ROOT, "%.1f°", celsius);
    }
}
