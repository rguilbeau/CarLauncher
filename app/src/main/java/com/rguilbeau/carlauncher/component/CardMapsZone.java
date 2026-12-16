package com.rguilbeau.carlauncher.component;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TextAppearanceSpan;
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
import com.rguilbeau.carlauncher.component.dialog.UiDialog;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.maps.MapsEmbed;
import com.rguilbeau.carlauncher.manager.maps.MapsSettings;
import com.rguilbeau.carlauncher.service.notification.MapsGuidance;
import com.rguilbeau.carlauncher.utils.log.CarLog;

/**
 * Zone carte de l'accueil en guidage (docs/maquette/AccueilGuidage.dc.html, CarteEtats.dc.html) :
 * l'image de Google Maps (écran virtuel de {@link MapsEmbed}), nos bandeaux de guidage et les
 * boutons ⛶ (plein écran) et ✕ (quitter la navigation).
 * <p>
 * La surface déborde de la zone du rognage du mode épuré ({@link MapsEmbed#cropFor(int)}) : les
 * bandeaux et boutons de Maps restent hors de la zone. Les coins arrondis sont dessinés par un
 * masque de la couleur du fond (une surface ne se découpe pas en arrondi sous Android 10).
 * Le contenu du guidage est fourni par {@link HomeRightColumn}.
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
    private final TextView txtEta;
    /** Bandeau du haut : seulement pour « Arrivé » (le guidage, c'est celui de Maps). */
    private final View layoutBanner;
    private final ImageView imgLoading;
    private final ImageView imgRelaunch;
    private final View[] dots;

    private final MapsEmbed mapsEmbed;

    @Nullable
    private SurfaceView surfaceView;
    private int surfaceDpi;

    @Nullable
    private MapsGuidance.Snapshot lastGuidance;

    /** Action de ✕ une fois confirmée (fournie par la colonne de droite). */
    @Nullable
    private Runnable onQuit;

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
        txtEta = findViewById(R.id.txtMapEta);
        imgLoading = findViewById(R.id.imgMapLoading);
        imgRelaunch = findViewById(R.id.imgMapRelaunch);
        dots = new View[]{findViewById(R.id.mapDot1), findViewById(R.id.mapDot2), findViewById(R.id.mapDot3)};

        // Masque des coins juste au-dessus de la surface, sous les bandeaux
        addView(new CornerMask(context), 1, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        mapsEmbed = MapsEmbed.get(context);

        findViewById(R.id.btnMapFullscreen).setOnClickListener(v -> mapsEmbed.fullscreen());
        findViewById(R.id.btnMapQuit).setOnClickListener(v -> confirmQuit());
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
     * Taille la surface sur la zone plus le rognage de la densité courante.
     */
    private void layoutSurface() {
        if (surfaceView == null || getWidth() == 0) return;
        surfaceDpi = MapsSettings.getDpi(getContext());
        int[] crop = MapsEmbed.cropFor(surfaceDpi);
        LayoutParams lp = (LayoutParams) surfaceView.getLayoutParams();
        lp.width = getWidth() + crop[0] + crop[2];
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

    // ---------------------------------------------------------------------------------------------
    // États et guidage
    // ---------------------------------------------------------------------------------------------

    @Override
    public void onMapsStateChanged(@NonNull MapsEmbed.State state) {
        layoutLoading.setVisibility(state == MapsEmbed.State.LOADING ? VISIBLE : GONE);
        layoutUnavailable.setVisibility(state == MapsEmbed.State.UNAVAILABLE ? VISIBLE : GONE);
    }

    /**
     * Affiche le guidage en cours : flèche, distance, rue, arrivée.
     */
    public void showGuidance(@NonNull MapsGuidance.Snapshot guidance) {
        lastGuidance = guidance;
        // Pas de bandeau maison pendant le guidage : celui de Maps est visible (carte non rognée)
        layoutBanner.setVisibility(GONE);
        imgManeuver.setPadding(0, 0, 0, 0);
        if (guidance.turnIcon != null) {
            imgManeuver.setImageIcon(guidance.turnIcon);
            imgManeuver.setPadding(dp(11), dp(11), dp(11), dp(11));
        } else {
            imgManeuver.setImageResource(R.drawable.ic_ui_navigation);
            imgManeuver.setPadding(dp(16), dp(16), dp(16), dp(16));
        }
        boolean hasDistance = guidance.distance != null && !guidance.distance.isEmpty();
        txtDistance.setVisibility(hasDistance ? VISIBLE : GONE);
        txtDistance.setText(hasDistance ? guidance.distance : "");
        boolean hasStreet = guidance.instruction != null && !guidance.instruction.isEmpty();
        txtStreet.setVisibility(hasStreet ? VISIBLE : GONE);
        txtStreet.setText(hasStreet ? guidance.instruction : "");
        CharSequence eta = formatEta(guidance);
        // Pastille masquée : le panneau de temps de trajet de Maps reste visible en bas
        txtEta.setVisibility(GONE);
        txtEta.setText(eta);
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
        txtEta.setVisibility(GONE);
    }

    public void setOnQuit(@Nullable Runnable onQuit) {
        this.onQuit = onQuit;
    }

    /**
     * « 13 min · 6,8 km · Arrivée 10:47 », le temps restant en accent.
     */
    private CharSequence formatEta(MapsGuidance.Snapshot g) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (g.timeRemaining != null && !g.timeRemaining.isEmpty()) {
            sb.append(g.timeRemaining);
            sb.setSpan(new ForegroundColorSpan(AccentManager.getColor(getContext())), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new TextAppearanceSpan(getContext(), R.style.UiText_EtaTime), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (g.distanceRemaining != null && !g.distanceRemaining.isEmpty()) {
            sb.append(sb.length() > 0 ? " · " : "").append(g.distanceRemaining);
        }
        if (g.eta != null && !g.eta.isEmpty()) {
            sb.append(sb.length() > 0 ? " · " : "").append("Arrivée ").append(g.eta);
        }
        return sb;
    }

    private void applyAccent(int color) {
        ColorStateList tint = ColorStateList.valueOf(color);
        imgManeuver.setImageTintList(tint);
        imgLoading.setImageTintList(tint);
        imgRelaunch.setImageTintList(tint);
        for (View dot : dots) dot.setBackgroundTintList(tint);
        if (lastGuidance != null && txtDistance.getText().length() > 0 && !"Arrivé".contentEquals(txtDistance.getText())) {
            txtEta.setText(formatEta(lastGuidance));
        }
    }

    /**
     * ✕ : confirmation « Arrêter le guidage ? » (docs/maquette/QuitterGuidage.dc.html), puis arrêt
     * du guidage Maps et retrait de la carte de l'accueil.
     */
    private void confirmQuit() {
        new UiDialog(getContext())
                .setTitle("Arrêter le guidage ?")
                .setMessage("La navigation Google Maps s'arrête et la carte quitte l'accueil.")
                .setWidth(R.dimen.ui_confirm_width)
                .addButton("Annuler", UiDialog.ButtonStyle.SECONDARY, null)
                .addButton("Arrêter", UiDialog.ButtonStyle.DANGER,
                        () -> {
                            CarLog.i(TAG, "Stop navigation confirmed");
                            if (onQuit != null) onQuit.run();
                        })
                .show();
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
