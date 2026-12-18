package com.rguilbeau.carlauncher.component;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.maps.MapsEmbed;
import com.rguilbeau.carlauncher.manager.maps.MapsSettings;
import com.rguilbeau.carlauncher.service.notification.MapsGuidance;
import com.rguilbeau.carlauncher.utils.log.CarLog;

/**
 * Colonne de droite de l'accueil, et bascule de tout l'accueil en mode guidage
 * (docs/maquette/AccueilGuidage.dc.html, AccueilCarteMasquee.dc.html, AccueilTransition.dc.html).
 * <p>
 * Contient deux enfants : {@code homeRight} (musique et tuiles) et la zone carte {@code mapsZone},
 * sur toute la hauteur. La zone carte reste toujours VISIBLE (sa surface doit exister pour que Maps
 * soit posé dans l'écran virtuel) : hors guidage elle est seulement poussée hors de l'écran, à droite.
 * </p>
 * <p>
 * Carte affichée, la colonne de gauche se resserre (horloge 148, conduite plus petite) et reçoit la
 * musique compacte en bas ; plus de tuiles ni de raccourcis. Ce sont les mêmes vues que l'accueil
 * normal (une seule météo, un seul GPS), passées en mode compact pendant qu'elles sont invisibles.
 * </p>
 * <p>
 * La barre « Masquer » de la carte ramène l'accueil classique pour ce guidage seulement : la tuile
 * Navigation affiche alors la manœuvre et la rouvre ({@link #reopenMap()}). Le guidage suivant
 * réaffiche la carte d'office. Arrivée (fin de la notification de guidage) : bandeau « Arrivé »,
 * retour à l'accueil après 5 s.
 * </p>
 */
public class HomeRightColumn extends FrameLayout implements MapsGuidance.Listener, MapsSettings.Listener {

    private static final String TAG = "HomeRightColumn";

    private static final PathInterpolator ENTER = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final PathInterpolator EXIT = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    /** Fondu de sortie de l'accueil d'un mode, avant l'entrée de l'autre. */
    private static final int FADE_MS = 400;
    /** Montée des cartes de gauche, décalées de {@link #STAGGER_MS}. */
    private static final int RISE_MS = 400;
    private static final int STAGGER_MS = 100;
    private static final int RISE_DP = 30;
    /** Entrée / sortie de la carte par la droite. */
    private static final int MAP_IN_MS = 600;
    private static final int MAP_OUT_MS = 400;

    /** Durée du bandeau « Arrivé » avant le retour à l'accueil. */
    private static final int ARRIVAL_SECONDS = 5;

    private View homeRight;
    private CardMapsZone mapsZone;

    // Colonne de gauche (même rangée)
    private CardWeather cardWeather;
    private View cardDriving;
    private CardSpeed cardSpeed;
    private CardTrip cardTrip;
    private View leftMusic;

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Carte affichée (guidage en cours, ou bandeau d'arrivée). */
    private boolean shown;
    private boolean inArrival;

    /** Carte masquée par la barre « Masquer » : jusqu'à la fin de ce guidage ou la tuile Navigation. */
    private boolean masked;
    private int arrivalLeft;

    /** Seconde phase d'une transition (après le fondu de sortie). */
    @Nullable
    private Runnable pendingPhase;

    private final Runnable arrivalTick = new Runnable() {
        @Override
        public void run() {
            arrivalLeft--;
            if (arrivalLeft <= 0) {
                inArrival = false;
                hide(true);
            } else {
                mapsZone.showArrival(arrivalLeft);
                handler.postDelayed(this, 1000);
            }
        }
    };

    public HomeRightColumn(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        homeRight = findViewById(R.id.homeRight);
        mapsZone = findViewById(R.id.mapsZone);
        mapsZone.setOnHide(this::maskMap);
        // La carte démarre hors de l'écran ; position précise dès la première mise en page
        mapsZone.setTranslationX(10_000);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed && !shown) mapsZone.setTranslationX(offscreenX());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        bindLeftColumn();
        MapsSettings.addListener(this);
        MapsGuidance.addListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        MapsSettings.removeListener(this);
        MapsGuidance.removeListener(this);
        handler.removeCallbacksAndMessages(null);
        pendingPhase = null;
    }

    /** La colonne de gauche est une sœur : elle n'existe qu'une fois la rangée assemblée. */
    private void bindLeftColumn() {
        if (cardWeather != null) return;
        View row = (View) getParent();
        cardWeather = row.findViewById(R.id.cardWeather);
        cardDriving = row.findViewById(R.id.cardDriving);
        cardSpeed = row.findViewById(R.id.cardSpeed);
        cardTrip = row.findViewById(R.id.cardTrip);
        leftMusic = row.findViewById(R.id.leftMusic);
    }

    @Override
    public void onGuidanceChanged(@NonNull MapsGuidance.Snapshot snapshot) {
        boolean enabled = MapsSettings.isEnabled(getContext());
        if (snapshot.navigating) {
            if (inArrival) {
                // Nouveau trajet pendant le compte à rebours
                inArrival = false;
                handler.removeCallbacks(arrivalTick);
            }
            mapsZone.showGuidance();
            if (enabled && !shown && !masked) show(isLaidOut());
            return;
        }
        if (masked) {
            // Fin du guidage masqué : le prochain réaffichera la carte
            CarLog.i(TAG, "Guidance ended while map hidden");
            masked = false;
        }
        if (shown && !inArrival) {
            CarLog.i(TAG, "Guidance ended: arrival banner");
            inArrival = true;
            arrivalLeft = ARRIVAL_SECONDS;
            mapsZone.showArrival(arrivalLeft);
            handler.postDelayed(arrivalTick, 1000);
        }
    }

    @Override
    public void onMapsSettingsChanged(boolean enabled, int dpi) {
        if (!enabled) {
            inArrival = false;
            handler.removeCallbacks(arrivalTick);
            if (shown) hide(false);
            MapsEmbed.get(getContext()).release();
        } else if (MapsGuidance.get().navigating && !masked && !shown) {
            show(false);
        }
    }

    /**
     * Barre « Masquer » : accueil classique pour ce guidage ; la tuile Navigation le montre.
     */
    private void maskMap() {
        masked = true;
        inArrival = false;
        handler.removeCallbacks(arrivalTick);
        if (shown) hide(true);
    }

    /**
     * Tuile Navigation pendant un guidage dont la carte est masquée : la rouvre.
     *
     * @return true si la carte a été rouverte (sinon la tuile ouvre Maps en plein écran)
     */
    public boolean reopenMap() {
        if (!masked || !MapsGuidance.get().navigating || !MapsSettings.isEnabled(getContext())) return false;
        CarLog.i(TAG, "Map reopened from the navigation tile");
        masked = false;
        if (!shown) show(true);
        return true;
    }

    // ---------------------------------------------------------------------------------------------
    // Transitions (docs/maquette/AccueilTransition.dc.html)
    // ---------------------------------------------------------------------------------------------

    /**
     * Fondu de tout l'accueil (sauf la clim), puis la carte entre par la droite et les cartes de
     * gauche, resserrées, montent l'une après l'autre.
     */
    private void show(boolean animate) {
        shown = true;
        CarLog.i(TAG, "Map shown on home");
        MapsEmbed.get(getContext()).setZoneShown(true);
        cancelAnimations();
        if (!animate) {
            homeRight.setVisibility(INVISIBLE);
            setLeftCompact(true);
            for (View v : leftCards()) resetView(v);
            mapsZone.setTranslationX(0);
            return;
        }
        for (View v : new View[]{homeRight, cardWeather, cardDriving}) {
            v.animate().alpha(0f).setDuration(FADE_MS);
        }
        runAfterFade(() -> {
            homeRight.setVisibility(INVISIBLE);
            setLeftCompact(true);
            rise(leftCards());
            mapsZone.setTranslationX(offscreenX());
            mapsZone.animate().translationX(0).setDuration(MAP_IN_MS).setInterpolator(ENTER);
        });
    }

    /**
     * Les cartes de gauche et la carte sortent, puis l'accueil classique revient en fondu.
     */
    private void hide(boolean animate) {
        shown = false;
        CarLog.i(TAG, "Map hidden from home");
        cancelAnimations();
        if (!animate) {
            setLeftCompact(false);
            homeRight.setVisibility(VISIBLE);
            for (View v : new View[]{homeRight, cardWeather, cardDriving}) resetView(v);
            finishHide();
            return;
        }
        for (View v : leftCards()) {
            v.animate().alpha(0f).translationY(dp(RISE_DP)).setDuration(FADE_MS - 100).setInterpolator(EXIT);
        }
        mapsZone.animate().translationX(offscreenX()).setDuration(MAP_OUT_MS).setInterpolator(EXIT);
        runAfterFade(() -> {
            setLeftCompact(false);
            homeRight.setVisibility(VISIBLE);
            for (View v : new View[]{homeRight, cardWeather, cardDriving}) {
                v.setTranslationY(0);
                v.setAlpha(0f);
                v.animate().alpha(1f).setDuration(FADE_MS);
            }
            finishHide();
        });
    }

    private void finishHide() {
        mapsZone.setTranslationX(offscreenX());
        MapsEmbed.get(getContext()).setZoneShown(false);
    }

    /**
     * Colonne de gauche du mode guidage : horloge compacte, conduite resserrée, musique compacte.
     * Appelée pendant que les cartes sont invisibles.
     */
    private void setLeftCompact(boolean compact) {
        cardWeather.setCompact(compact);
        ViewGroup.LayoutParams lp = cardWeather.getLayoutParams();
        lp.height = getResources().getDimensionPixelSize(
                compact ? R.dimen.ui_clock_card_height_compact : R.dimen.ui_clock_card_height);
        cardWeather.setLayoutParams(lp);
        cardSpeed.setCompact(compact);
        cardTrip.setCompact(compact);
        // Marge en haut et en bas : sinon la poubelle du trajet touche le bord de la carte
        int pad = compact ? Math.round(dp(16)) : 0;
        cardDriving.setPadding(cardDriving.getPaddingLeft(), pad, cardDriving.getPaddingRight(), pad);
        leftMusic.setVisibility(compact ? VISIBLE : GONE);
    }

    private View[] leftCards() {
        return new View[]{cardWeather, cardDriving, leftMusic};
    }

    /** Montée en fondu, décalée d'une carte à l'autre. */
    private void rise(View[] views) {
        for (int i = 0; i < views.length; i++) {
            View v = views[i];
            v.setAlpha(0f);
            v.setTranslationY(dp(RISE_DP));
            v.animate().alpha(1f).translationY(0).setStartDelay((long) i * STAGGER_MS)
                    .setDuration(RISE_MS).setInterpolator(ENTER);
        }
    }

    private void runAfterFade(Runnable phase) {
        pendingPhase = () -> {
            pendingPhase = null;
            phase.run();
        };
        handler.postDelayed(pendingPhase, FADE_MS);
    }

    private void cancelAnimations() {
        if (pendingPhase != null) {
            handler.removeCallbacks(pendingPhase);
            pendingPhase = null;
        }
        for (View v : new View[]{homeRight, mapsZone, cardWeather, cardDriving, leftMusic}) {
            v.animate().cancel();
            v.animate().setStartDelay(0).setListener(null);
        }
    }

    private static void resetView(View v) {
        v.setAlpha(1f);
        v.setTranslationY(0);
    }

    /** Décalage qui pousse la carte juste hors de l'écran, à droite. */
    private float offscreenX() {
        int[] p = new int[2];
        getLocationOnScreen(p);
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        return screenWidth - p[0] - mapsZone.getLeft();
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
