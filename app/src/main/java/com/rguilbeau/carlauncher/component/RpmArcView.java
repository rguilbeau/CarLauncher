package com.rguilbeau.carlauncher.component;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;

/**
 * Arc de régime moteur de la carte Conduite (docs/maquette/Main.dc.html) : piste grise de 270°
 * ouverte vers le bas, remplie en couleur d'accent proportionnellement au régime.
 */
public class RpmArcView extends View {

    /**
     * Régime correspondant à l'arc plein (tr/min).
     */
    public static final int MAX_RPM = 6500;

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
        for (Paint paint : new Paint[]{trackPaint, progressPaint}) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(stroke);
        }
        trackPaint.setColor(ContextCompat.getColor(context, R.color.ui_track));
        progressPaint.setColor(ContextCompat.getColor(context, R.color.accent_mint));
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
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE, false, trackPaint);
        if (rpm > 0) {
            canvas.drawArc(arcBounds, START_ANGLE, SWEEP_ANGLE * rpm / MAX_RPM, false, progressPaint);
        }
    }
}
