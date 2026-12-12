package com.rguilbeau.carlauncher.component;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.DoorState;

/**
 * Vue de dessus de la voiture, avant en haut (conducteur à gauche), pour la popup ouvrants
 * (docs/maquette/DoorPopup.dc.html). Une porte ouverte est dessinée écartée de la caisse en
 * ambre ; le coffre ouvert s'allume.
 * <p>
 * Le dessin reprend le SVG de la maquette, dans son repère de {@value #VIEW_W} × {@value #VIEW_H}
 * unités, mis à l'échelle de la vue (rapport conservé, centré).
 * </p>
 */
public class DoorCarView extends View {

    private static final float VIEW_W = 140f;
    private static final float VIEW_H = 250f;

    private final int colorOpen;
    private final int colorLine;
    private final int colorBody;
    private final int colorGlass;
    private final int colorOpenSoft;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF rect = new RectF();
    private final Path windshield = new Path();
    private final Path rearWindow = new Path();
    private final Path bonnetSeam = new Path();
    private final Path trunkSeam = new Path();

    @NonNull
    private DoorState state = DoorState.CLOSED;

    public DoorCarView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        colorOpen = ContextCompat.getColor(context, R.color.ui_warning);
        colorLine = 0xFF3A424D;
        colorBody = ContextCompat.getColor(context, R.color.ui_surface_list);
        colorGlass = ContextCompat.getColor(context, R.color.ui_card);
        colorOpenSoft = ColorUtils.setAlphaComponent(colorOpen, Math.round(255 * 0.24f));

        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);

        windshield.moveTo(40, 98);
        windshield.quadTo(70, 86, 100, 98);
        windshield.lineTo(96, 117);
        windshield.quadTo(70, 109, 44, 117);
        windshield.close();

        rearWindow.moveTo(44, 164);
        rearWindow.quadTo(70, 158, 96, 164);
        rearWindow.lineTo(100, 179);
        rearWindow.quadTo(70, 187, 40, 179);
        rearWindow.close();

        bonnetSeam.moveTo(38, 80);
        bonnetSeam.quadTo(70, 73, 102, 80);

        trunkSeam.moveTo(38, 188);
        trunkSeam.quadTo(70, 195, 102, 188);
    }

    /**
     * Met à jour le dessin.
     */
    public void setState(@NonNull DoorState state) {
        if (state.equals(this.state)) return;
        this.state = state;
        setContentDescription(state.title());
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth() / VIEW_W, getHeight() / VIEW_H);
        if (scale <= 0) return;

        canvas.save();
        canvas.translate((getWidth() - VIEW_W * scale) / 2f, (getHeight() - VIEW_H * scale) / 2f);
        canvas.scale(scale, scale);

        // Caisse
        rect.set(30, 30, 110, 230);
        fill.setColor(colorBody);
        canvas.drawRoundRect(rect, 28, 28, fill);
        strokeWith(colorLine, 3);
        canvas.drawRoundRect(rect, 28, 28, stroke);

        // Coffre ouvert : surbrillance (le capot n'est pas suivi : ligne décorative seulement)
        fill.setColor(colorOpenSoft);
        if (state.trunk) {
            rect.set(35, 191, 105, 225);
            canvas.drawRoundRect(rect, 18, 18, fill);
        }
        strokeWith(colorLine, 2.5f);
        canvas.drawPath(bonnetSeam, stroke);
        strokeWith(state.trunk ? colorOpen : colorLine, state.trunk ? 5 : 2.5f);
        canvas.drawPath(trunkSeam, stroke);

        // Vitres
        fill.setColor(colorGlass);
        canvas.drawPath(windshield, fill);
        canvas.drawPath(rearWindow, fill);

        // Rétroviseurs
        fill.setColor(colorLine);
        rect.set(20, 102, 31, 110);
        canvas.drawRoundRect(rect, 3, 3, fill);
        rect.set(109, 102, 120, 110);
        canvas.drawRoundRect(rect, 3, 3, fill);

        // Jointures des portes
        strokeWith(colorLine, 2.5f);
        for (float y : new float[]{98, 140, 180}) {
            canvas.drawLine(30, y, 38, y, stroke);
            canvas.drawLine(110, y, 102, y, stroke);
        }

        // Portes : bord de caisse, puis battant écarté depuis la charnière avant si ouverte
        drawDoor(canvas, state.driver, 30, 99, 139, 4, 131);
        drawDoor(canvas, state.rearLeft, 30, 141, 179, 7, 169);
        drawDoor(canvas, state.passenger, 110, 99, 139, 136, 131);
        drawDoor(canvas, state.rearRight, 110, 141, 179, 133, 169);

        canvas.restore();
    }

    private void drawDoor(Canvas canvas, boolean open, float x, float top, float bottom,
                          float openX, float openY) {
        strokeWith(open ? colorOpen : colorLine, open ? 5 : 3);
        canvas.drawLine(x, top, x, bottom, stroke);
        if (open) {
            strokeWith(colorOpen, 6);
            canvas.drawLine(x, top, openX, openY, stroke);
        }
    }

    private void strokeWith(int color, float width) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
    }
}
