package com.rguilbeau.carlauncher.component;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.maps.MapsEmbed;
import com.rguilbeau.carlauncher.manager.maps.MapsSettings;
import com.rguilbeau.carlauncher.service.notification.MapsGuidance;
import com.rguilbeau.carlauncher.service.notification.NotificationService;
import com.rguilbeau.carlauncher.utils.log.CarLog;

/**
 * Colonne de droite de l'accueil : musique et tuiles, remplacées par la carte Google Maps, le
 * bandeau musique compact et le panneau de raccourcis pendant un guidage
 * (docs/maquette/AccueilGuidage.dc.html, AccueilTransition.dc.html).
 * <p>
 * Contient deux enfants : {@code homeRight} (accueil normal) et {@code guidanceRight} (guidage), qui
 * contient la zone carte {@code mapsZone} et la rangée {@code guidanceRow}. La zone carte reste
 * toujours VISIBLE (sa surface doit exister pour que Maps soit posé dans l'écran virtuel) : hors
 * guidage elle est seulement poussée hors de l'écran, à droite.
 * </p>
 * Arrivée (fin de la notification de guidage) : bandeau « Arrivé », retour à l'accueil après 5 s.
 * ✕ (confirmé) arrête le guidage Maps et retire aussitôt la carte.
 */
public class HomeRightColumn extends FrameLayout implements MapsGuidance.Listener, MapsSettings.Listener {

    private static final String TAG = "HomeRightColumn";

    private static final PathInterpolator ENTER = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final PathInterpolator EXIT = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

    /** Durée du bandeau « Arrivé » avant le retour à l'accueil. */
    private static final int ARRIVAL_SECONDS = 5;

    private View homeRight;
    private CardMapsZone mapsZone;
    private View guidanceRow;

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Carte affichée (guidage en cours, ou bandeau d'arrivée). */
    private boolean shown;
    private boolean inArrival;

    /**
     * Carte fermée par ✕ : elle ne revient pas tant que le guidage arrêté n'a pas disparu (les
     * dernières mises à jour de sa notification peuvent arriver après l'arrêt).
     */
    private boolean dismissed;
    private int arrivalLeft;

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
        guidanceRow = findViewById(R.id.guidanceRow);
        guidanceRow.setVisibility(INVISIBLE);
        mapsZone.setOnQuit(this::closeMap);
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
        MapsSettings.addListener(this);
        MapsGuidance.addListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        MapsSettings.removeListener(this);
        MapsGuidance.removeListener(this);
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onGuidanceChanged(@NonNull MapsGuidance.Snapshot snapshot) {
        boolean enabled = MapsSettings.isEnabled(getContext());
        if (!snapshot.navigating && dismissed) {
            CarLog.i(TAG, "Guidance stopped after ✕");
            dismissed = false;
            return;
        }
        if (snapshot.navigating) {
            if (dismissed) return;
            if (inArrival) {
                // Nouveau trajet pendant le compte à rebours
                inArrival = false;
                handler.removeCallbacks(arrivalTick);
            }
            mapsZone.showGuidance(snapshot);
            if (enabled && !shown) show(isLaidOut());
        } else if (shown && !inArrival) {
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
        } else if (MapsGuidance.get().navigating && !dismissed && !shown) {
            show(false);
        }
    }

    /**
     * ✕ confirmé : arrête le guidage Maps et retire la carte de l'accueil, sans bandeau d'arrivée.
     */
    private void closeMap() {
        inArrival = false;
        handler.removeCallbacks(arrivalTick);
        if (MapsGuidance.get().navigating) {
            dismissed = true;
            NotificationService.stopNavigation();
        }
        if (shown) hide(true);
    }

    // ---------------------------------------------------------------------------------------------
    // Transitions (docs/maquette/AccueilTransition.dc.html)
    // ---------------------------------------------------------------------------------------------

    private void show(boolean animate) {
        shown = true;
        CarLog.i(TAG, "Map shown on home");
        MapsEmbed.get(getContext()).setZoneShown(true);
        cancelAnimations();
        if (!animate) {
            homeRight.setAlpha(0f);
            homeRight.setVisibility(INVISIBLE);
            mapsZone.setTranslationX(0);
            guidanceRow.setVisibility(VISIBLE);
            guidanceRow.setAlpha(1f);
            guidanceRow.setTranslationY(0);
            return;
        }
        homeRight.animate().alpha(0f).setDuration(400).withEndAction(() -> homeRight.setVisibility(INVISIBLE));
        mapsZone.setTranslationX(offscreenX());
        mapsZone.animate().translationX(0).setStartDelay(200).setDuration(600).setInterpolator(ENTER);
        guidanceRow.setVisibility(VISIBLE);
        guidanceRow.setAlpha(0f);
        guidanceRow.setTranslationY(dp(40));
        guidanceRow.animate().alpha(1f).translationY(0).setStartDelay(600).setDuration(500).setInterpolator(ENTER);
    }

    private void hide(boolean animate) {
        shown = false;
        CarLog.i(TAG, "Map hidden from home");
        cancelAnimations();
        homeRight.setVisibility(VISIBLE);
        if (!animate) {
            finishHide();
            return;
        }
        guidanceRow.animate().alpha(0f).translationY(dp(40)).setDuration(300).setInterpolator(EXIT);
        mapsZone.animate().translationX(offscreenX()).setStartDelay(150).setDuration(400).setInterpolator(EXIT)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        mapsZone.animate().setListener(null);
                        if (!shown) finishHide();
                    }
                });
        homeRight.setAlpha(0f);
        homeRight.animate().alpha(1f).setStartDelay(450).setDuration(400);
    }

    private void finishHide() {
        homeRight.setAlpha(1f);
        mapsZone.setTranslationX(offscreenX());
        guidanceRow.setVisibility(INVISIBLE);
        MapsEmbed.get(getContext()).setZoneShown(false);
    }

    private void cancelAnimations() {
        for (View v : new View[]{homeRight, mapsZone, guidanceRow}) {
            v.animate().cancel();
            v.animate().setStartDelay(0).setListener(null);
        }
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
