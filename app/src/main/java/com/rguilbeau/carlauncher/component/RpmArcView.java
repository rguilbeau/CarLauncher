package com.rguilbeau.carlauncher.component;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;

/**
 * Arc de régime moteur de la carte Conduite (docs/maquette/Main.dc.html) : piste grise de 270°
 * ouverte vers le bas, remplie en couleur d'accent proportionnellement au régime. La fin de la
 * piste, de {@link #LIMIT_ZONE_RPM} à {@link #MAX_RPM}, est grillagée en gris.
 */
public class RpmArcView extends View {

    /**
     * Régime correspondant à l'arc plein (tr/min) : 7000, comme le compte-tours de la 407.
     */
    public static final int MAX_RPM = 7000;

    /**
     * Début de la zone grillagée de l'arc (tr/min), jusqu'à {@link #MAX_RPM} : le moteur coupe
     * vers 6500 tr/min.
     */
    public static final int LIMIT_ZONE_RPM = 6000;

    /**
     * Grillage de la maquette, sur une boîte de 160 : mailles de 4,5, traits de 1,3.
     */
    private static final float GRID_CELL = 4.5f;
    private static final float GRID_LINE = 1.3f;

    /**
     * Taille en pixels du motif de base, mis ensuite à l'échelle par la matrice du shader (un
     * motif dessiné directement à 5–6 px arrondirait les traits).
     */
    private static final int GRID_TILE_PX = 45;

    /**
     * Angle de départ de l'arc (bas gauche), en degrés dans le repère Android.
     */
    private static final float START_ANGLE = 135f;

    /**
     * Ouverture totale de l'arc, en degrés.
     */
    private static final float SWEEP_ANGLE = 270f;

    /**
     * Peinture de la piste (partie non remplie).
     */
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * Peinture du remplissage (régime courant).
     */
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * Peinture de la zone {@link #LIMIT_ZONE_RPM}–{@link #MAX_RPM} : grillage en diagonale,
     * transparent entre les traits pour laisser voir la piste.
     */
    private final Paint limitZonePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    /**
     * Motif du grillage ({@link #GRID_TILE_PX} de côté, un trait vertical et un horizontal).
     */
    private final BitmapShader gridShader;

    /**
     * Rectangle de l'arc, recalculé à chaque changement de taille.
     */
    private final RectF arcBounds = new RectF();

    /**
     * Régime affiché, borné entre 0 et {@link #MAX_RPM}.
     */
    private int rpm = 0;

    public RpmArcView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        float stroke = getResources().getDimension(R.dimen.ui_rpm_arc_stroke);
        for (Paint paint : new Paint[]{trackPaint, progressPaint, limitZonePaint}) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(stroke);
        }
        trackPaint.setColor(ContextCompat.getColor(context, R.color.ui_track));
        progressPaint.setColor(ContextCompat.getColor(context, R.color.accent_mint));

        Bitmap tile = Bitmap.createBitmap(GRID_TILE_PX, GRID_TILE_PX, Bitmap.Config.ARGB_8888);
        Paint gridLine = new Paint();
        gridLine.setColor(ContextCompat.getColor(context, R.color.ui_rpm_limit_grid));
        float line = GRID_TILE_PX * GRID_LINE / GRID_CELL;
        Canvas tileCanvas = new Canvas(tile);
        tileCanvas.drawRect(0, 0, line, GRID_TILE_PX, gridLine);
        tileCanvas.drawRect(0, 0, GRID_TILE_PX, line, gridLine);
        gridShader = new BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        limitZonePaint.setShader(gridShader);
    }

    /**
     * @param rpm Le régime moteur en tr/min (borné à {@link #MAX_RPM}).
     */
    public void setRpm(int rpm) {
        int bounded = Math.max(0, Math.min(MAX_RPM, rpm));
        if (bounded != this.rpm) {
            this.rpm = bounded;
            invalidate();
        }
    }

    /**
     * @param color La couleur d'accent du remplissage.
     */
    public void setAccentColor(@ColorInt int color) {
        progressPaint.setColor(color);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // Proportions de la maquette : rayon 66 et trait 10 sur une boîte de 160
        float size = Math.min(w, h);
        float radius = size * 66f / 160f;
        float cx = w / 2f;
        float cy = h / 2f;
        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);

        // Grillage à l'échelle de la maquette, tourné de 45° comme dans l'arc SVG
        Matrix matrix = new Matrix();
        float scale = (size * GRID_CELL / 160f) / GRID_TILE_PX;
        matrix.setScale(scale, scale);
        matrix.postRotate(45f);
        gridShader.setLocalMatrix(matrix);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE, false, trackPaint);

        // Zone grillagée : le bout arrondi du trait couvre celui de la piste ; le début est
        // décalé d'un demi-trait pour que l'arrondi commence pile à LIMIT_ZONE_RPM.
        if (arcBounds.width() > 0) {
            float capDegrees = (float) Math.toDegrees(
                    limitZonePaint.getStrokeWidth() / 2f / (arcBounds.width() / 2f));
            float zoneStart = SWEEP_ANGLE * LIMIT_ZONE_RPM / MAX_RPM + capDegrees;
            float zoneSweep = SWEEP_ANGLE - zoneStart;
            if (zoneSweep > 0) {
                canvas.drawArc(arcBounds, START_ANGLE + zoneStart, zoneSweep, false, limitZonePaint);
            }
        }

        if (rpm > 0) {
            canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE * rpm / MAX_RPM, false, progressPaint);
        }
    }
}
