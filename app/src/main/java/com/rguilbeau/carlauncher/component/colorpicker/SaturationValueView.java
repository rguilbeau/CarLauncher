package com.rguilbeau.carlauncher.component.colorpicker;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.manager.AccentColors;

/**
 * Carré du sélecteur de couleur (docs/maquette/CouleurAccent.dc.html) : saturation de gauche à
 * droite, luminosité de haut en bas, pour la teinte donnée. Se règle au doigt (appui et glissé).
 */
public class SaturationValueView extends View {

    /**
     * Observateur du choix fait au doigt.
     */
    public interface OnChangeListener {
        void onSaturationValueChanged(float saturation, float value);
    }

    /**
     * Rayon du curseur rond, en dp.
     */
    private static final float THUMB_RADIUS_DP = 15f;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;

    private float hue;
    private float saturation;
    private float value = 1f;
    @Nullable
    private OnChangeListener listener;

    public SaturationValueView(Context context) {
        this(context, null);
    }

    public SaturationValueView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(Color.WHITE);
        ringPaint.setStrokeWidth(3 * density);
        ringPaint.setShadowLayer(3 * density, 0, density, 0x80000000);
        setContentDescription("Saturation et luminosité");
    }

    public void setOnChangeListener(@Nullable OnChangeListener listener) {
        this.listener = listener;
    }

    /**
     * Affiche la couleur courante (sans notifier).
     */
    public void setHsv(float hue, float saturation, float value) {
        this.hue = hue;
        this.saturation = saturation;
        this.value = value;
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        float radius = 18 * density;
        float thumb = THUMB_RADIUS_DP * density;
        // Le carré est en retrait du rayon du curseur : le curseur reste entier sur les bords.
        rect.set(thumb, thumb, getWidth() - thumb, getHeight() - thumb);

        fillPaint.setShader(new LinearGradient(rect.left, 0, rect.right, 0,
                Color.WHITE, AccentColors.hsvToColor(hue, 1f, 1f), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius, radius, fillPaint);
        fillPaint.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, radius, radius, fillPaint);

        float x = rect.left + saturation * rect.width();
        float y = rect.top + (1 - value) * rect.height();
        thumbPaint.setColor(AccentColors.hsvToColor(hue, saturation, value));
        canvas.drawCircle(x, y, thumb, thumbPaint);
        canvas.drawCircle(x, y, thumb - ringPaint.getStrokeWidth() / 2, ringPaint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                // fall through
            case MotionEvent.ACTION_MOVE:
                float thumb = THUMB_RADIUS_DP * density;
                saturation = clamp((event.getX() - thumb) / Math.max(1f, getWidth() - 2 * thumb));
                value = 1 - clamp((event.getY() - thumb) / Math.max(1f, getHeight() - 2 * thumb));
                invalidate();
                if (listener != null) listener.onSaturationValueChanged(saturation, value);
                return true;
            default:
                return true;
        }
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
