package com.rguilbeau.carlauncher.component;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.maps.MapsEmbed;
import com.rguilbeau.carlauncher.manager.maps.MapsSettings;
import com.rguilbeau.carlauncher.utils.log.CarLog;

/**
 * Zone carte de l'accueil en guidage (docs/maquette/AccueilGuidage.dc.html, CarteEtats.dc.html) :
 * la barre « Masquer » à gauche, puis l'image de Google Maps (écran virtuel de {@link MapsEmbed}),
 * notre bandeau « Arrivé » et le bouton ⛶ (plein écran). Maps s'affiche en entier, avec son propre
 * bandeau de guidage, son panneau de trajet et son ✕ pour arrêter le guidage.
 * <p>
 * La surface peut déborder de la zone (rognage, {@link MapsEmbed#cropFor(int)}, nul aujourd'hui) :
 * elle est découpée par son conteneur. Les coins arrondis sont dessinés par un masque de la
 * couleur du fond (une surface ne se découpe pas en arrondi sous Android 10).
 * Le guidage et le masquage sont pilotés par {@link HomeRightColumn}.
 * </p>
 */
@SuppressLint("SetTextI18n")
public class CardMapsZone extends FrameLayout implements MapsEmbed.Listener, MapsSettings.Listener {

    private static final String TAG = "CardMapsZone";

    private final FrameLayout surfaceHost;
    private final View layoutLoading;
    private final View layoutUnavailable;
    private final ImageView imgManeuver;
    private final TextView txtDistance;
    private final TextView txtStreet;
    /** Bandeau du haut : seulement pour « Arrivé » (le guidage, c'est celui de Maps). */
    private final View layoutBanner;
    private final ImageView imgLoading;
    private final ImageView imgRelaunch;
    private final ImageView[] imgHide;
    private final View[] dots;

    private final MapsEmbed mapsEmbed;

    @Nullable
    private SurfaceView surfaceView;
    private int surfaceDpi;

    /** Action de la barre « Masquer » (fournie par la colonne de droite). */
    @Nullable
    private Runnable onHide;

    private final AccentManager.AccentListener accentListener = this::applyAccent;

    private final SurfaceHolder.Callback surfaceCallback = new SurfaceHolder.Callback() {
        @Override
        public void surfaceCreated(@NonNull SurfaceHolder holder) {
            // La taille définitive arrive dans surfaceChanged
        }

        @Override
        public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
            mapsEmbed.onSurfaceAvailable(holder.getSurface(), width, height, CardMapsZone.this);
        }

        @Override
        public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
            mapsEmbed.onSurfaceDestroyed();
        }
    };

    public CardMapsZone(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.card_maps_zone, this, true);

        surfaceHost = findViewById(R.id.mapSurfaceHost);
        layoutLoading = findViewById(R.id.layoutMapLoading);
        layoutUnavailable = findViewById(R.id.layoutMapUnavailable);
        layoutBanner = findViewById(R.id.layoutMapBanner);
        imgManeuver = findViewById(R.id.imgMapManeuver);
        txtDistance = findViewById(R.id.txtMapDistance);
        txtStreet = findViewById(R.id.txtMapStreet);
        imgLoading = findViewById(R.id.imgMapLoading);
        imgRelaunch = findViewById(R.id.imgMapRelaunch);
        imgHide = new ImageView[]{findViewById(R.id.imgMapHideTop), findViewById(R.id.imgMapHideBottom)};
        dots = new View[]{findViewById(R.id.mapDot1), findViewById(R.id.mapDot2), findViewById(R.id.mapDot3)};

        // Masque des coins par-dessus tout (barre, surface, états) : bandeau et ⛶ sont loin des coins
        addView(new CornerMask(context), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        mapsEmbed = MapsEmbed.get(context);

        findViewById(R.id.btnMapFullscreen).setOnClickListener(v -> mapsEmbed.fullscreen());
        findViewById(R.id.btnMapHide).setOnClickListener(v -> {
            CarLog.i(TAG, "Map hidden for this guidance");
            if (onHide != null) onHide.run();
        });
        findViewById(R.id.btnMapRelaunch).setOnClickListener(v -> mapsEmbed.relaunch());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AccentManager.addListener(getContext(), accentListener);
        MapsSettings.addListener(this);
        mapsEmbed.addListener(this);
        if (getWidth() > 0 && MapsSettings.isEnabled(getContext())) createSurface();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AccentManager.removeListener(accentListener);
        MapsSettings.removeListener(this);
        mapsEmbed.removeListener(this);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // La surface n'est créée qu'une fois la zone mesurée : l'écran virtuel naît à la bonne taille
        if (surfaceView != null) {
            post(this::layoutSurface);
        } else if (w > 0 && MapsSettings.isEnabled(getContext())) {
            post(this::createSurface);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Surface
    // ---------------------------------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    private void createSurface() {
        if (surfaceView != null || getWidth() == 0 || !isAttachedToWindow()) return;
        SurfaceView view = new SurfaceView(getContext());
        view.getHolder().addCallback(surfaceCallback);
        view.setOnTouchListener((v, event) -> {
            mapsEmbed.sendTouch(event);
            return true;
        });
        surfaceView = view;
        surfaceHost.addView(view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        layoutSurface();
    }

    private void removeSurface() {
        if (surfaceView == null) return;
        surfaceHost.removeView(surfaceView);
        surfaceView = null;
    }

    /**
     * Taille la surface sur la partie carte de la zone (sans la barre « Masquer ») plus le rognage
     * de la densité courante.
     */
    private void layoutSurface() {
        if (surfaceView == null || getWidth() == 0) return;
        surfaceDpi = MapsSettings.getDpi(getContext());
        int[] crop = MapsEmbed.cropFor(surfaceDpi);
        LayoutParams lp = (LayoutParams) surfaceView.getLayoutParams();
        lp.width = mapWidth() + crop[0] + crop[2];
        lp.height = getHeight() + crop[1] + crop[3];
        lp.leftMargin = -crop[0];
        lp.topMargin = -crop[1];
        surfaceView.setLayoutParams(lp);
        CarLog.d(TAG, "Surface " + lp.width + "x" + lp.height + " (crop " + crop[0] + "," + crop[1] + "," + crop[2] + "," + crop[3] + ", " + surfaceDpi + " dpi)");
    }

    @Override
    public void onMapsSettingsChanged(boolean enabled, int dpi) {
        if (!enabled) {
            removeSurface();
        } else if (surfaceView == null) {
            createSurface();
            if (surfaceView == null) requestLayout();
        } else if (dpi != surfaceDpi) {
            layoutSurface();
        }
    }

    /** Largeur de la carte : la zone moins la barre « Masquer ». */
    private int mapWidth() {
        return getWidth() - getResources().getDimensionPixelSize(R.dimen.ui_map_strip_width);
    }

    // ---------------------------------------------------------------------------------------------
    // États et guidage
    // ---------------------------------------------------------------------------------------------

    @Override
    public void onMapsStateChanged(@NonNull MapsEmbed.State state) {
        layoutLoading.setVisibility(state == MapsEmbed.State.LOADING ? VISIBLE : GONE);
        layoutUnavailable.setVisibility(state == MapsEmbed.State.UNAVAILABLE ? VISIBLE : GONE);
    }

    /**
     * Guidage en cours : pas de bandeau maison, celui de Maps est visible (carte non rognée).
     */
    public void showGuidance() {
        layoutBanner.setVisibility(GONE);
    }

    /**
     * Bandeau d'arrivée : « Arrivé / Retour à l'accueil dans N s ».
     */
    public void showArrival(int secondsLeft) {
        layoutBanner.setVisibility(VISIBLE);
        imgManeuver.setImageResource(R.drawable.ic_ui_flag);
        imgManeuver.setPadding(dp(15), dp(15), dp(15), dp(15));
        txtDistance.setVisibility(VISIBLE);
        txtDistance.setText("Arrivé");
        txtStreet.setVisibility(VISIBLE);
        txtStreet.setText("Retour à l'accueil dans " + secondsLeft + " s");
    }

    public void setOnHide(@Nullable Runnable onHide) {
        this.onHide = onHide;
    }

    private void applyAccent(int color) {
        ColorStateList tint = ColorStateList.valueOf(color);
        imgManeuver.setImageTintList(tint);
        imgLoading.setImageTintList(tint);
        imgRelaunch.setImageTintList(tint);
        for (ImageView img : imgHide) img.setImageTintList(tint);
        for (View dot : dots) dot.setBackgroundTintList(tint);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    /**
     * Coins arrondis de la zone (rayon des cartes), peints de la couleur du fond de l'écran.
     */
    private static final class CornerMask extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final float radius;

        CornerMask(Context context) {
            super(context);
            paint.setColor(ContextCompat.getColor(context, R.color.ui_background));
            radius = context.getResources().getDimension(R.dimen.ui_card_radius);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            path.reset();
            path.setFillType(Path.FillType.EVEN_ODD);
            path.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
            path.addRoundRect(0, 0, getWidth(), getHeight(), radius, radius, Path.Direction.CW);
            canvas.drawPath(path, paint);
        }
    }
}
