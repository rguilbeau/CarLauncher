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
 * Barre de teinte du sélecteur de couleur (docs/maquette/CouleurAccent.dc.html) : arc-en-ciel de
 * 28dp de haut, curseur rond de 36dp. Se règle au doigt (appui et glissé).
 */
public class HueBarView extends View {

    /**
     * Observateur du choix fait au doigt.
     */
    public interface OnChangeListener {
        void onHueChanged(float hue);
    }

    private static final int[] RAINBOW = {
            0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000
    };

    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;

    private float hue;
    @Nullable
    private OnChangeListener listener;

    public HueBarView(Context context) {
        this(context, null);
    }

    public HueBarView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setColor(Color.WHITE);
        ringPaint.setStrokeWidth(3 * density);
        ringPaint.setShadowLayer(3 * density, 0, density, 0x80000000);
        setContentDescription("Teinte");
    }

    public void setOnChangeListener(@Nullable OnChangeListener listener) {
        this.listener = listener;
    }

    /**
     * Affiche la teinte courante (sans notifier).
     */
    public void setHue(float hue) {
        this.hue = hue;
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        float thumb = 18 * density;
        float barHeight = 28 * density;
        float top = (getHeight() - barHeight) / 2;
        rect.set(thumb, top, getWidth() - thumb, top + barHeight);
        barPaint.setShader(new LinearGradient(rect.left, 0, rect.right, 0, RAINBOW, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, barHeight / 2, barHeight / 2, barPaint);

        float x = rect.left + hue / 360f * rect.width();
        float y = getHeight() / 2f;
        thumbPaint.setColor(AccentColors.hsvToColor(hue, 1f, 1f));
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
                float thumb = 18 * density;
                float fraction = (event.getX() - thumb) / Math.max(1f, getWidth() - 2 * thumb);
                hue = Math.min(359.9f, 360f * Math.max(0f, Math.min(1f, fraction)));
                invalidate();
                if (listener != null) listener.onHueChanged(hue);
                return true;
            default:
                return true;
        }
    }
}
