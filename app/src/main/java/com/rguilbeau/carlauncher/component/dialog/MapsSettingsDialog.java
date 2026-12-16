package com.rguilbeau.carlauncher.component.dialog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentColors;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.maps.MapsSettings;

import java.util.ArrayList;
import java.util.List;

/**
 * Popup Paramètres › Carte sur l'accueil (docs/maquette/CarteParametres.dc.html) : interrupteur de
 * la carte en guidage et densité de l'écran virtuel de Google Maps. Les changements s'appliquent
 * aussitôt ({@link MapsSettings}). Le bouton retour rouvre la popup Paramètres.
 */
public class MapsSettingsDialog {

    private final Context context;
    private final UiDialog dialog;
    private final View switchTrack;
    private final View switchKnob;
    private final View layoutDpi;
    private final TextView btnDone;
    private final List<View> chips = new ArrayList<>();
    private final List<TextView[]> chipTexts = new ArrayList<>();

    private final AccentManager.AccentListener accentListener = color -> refresh();

    public MapsSettingsDialog(@NonNull Context context) {
        this.context = context;

        View body = LayoutInflater.from(context).inflate(R.layout.dialog_maps_settings_body, null);
        switchTrack = body.findViewById(R.id.mapsSwitchTrack);
        switchKnob = body.findViewById(R.id.mapsSwitchKnob);
        layoutDpi = body.findViewById(R.id.layoutMapsDpi);
        btnDone = body.findViewById(R.id.btnMapsDone);

        body.findViewById(R.id.rowMapsSwitch).setOnClickListener(v -> {
            MapsSettings.setEnabled(context, !MapsSettings.isEnabled(context));
            refresh();
        });
        buildChips(body.findViewById(R.id.layoutMapsDpiChips));

        dialog = new UiDialog(context)
                .setTitle("Carte sur l'accueil")
                .showBackButton(() -> new SettingsDialog(context).show())
                .setBody(body)
                .setOnDismissListener(() -> AccentManager.removeListener(accentListener));
        btnDone.setOnClickListener(v -> dialog.dismiss());
    }

    public void show() {
        AccentManager.addListener(context, accentListener);
        dialog.show();
    }

    /**
     * Les 5 densités proposées, à parts égales : « 120 » au-dessus de « dpi ».
     */
    private void buildChips(LinearLayout container) {
        for (int i = 0; i < MapsSettings.DPI_CHOICES.length; i++) {
            int dpi = MapsSettings.DPI_CHOICES[i];
            LinearLayout chip = new LinearLayout(context);
            chip.setOrientation(LinearLayout.VERTICAL);
            chip.setGravity(Gravity.CENTER);
            chip.setBackgroundResource(R.drawable.bg_ui_dpi_chip);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setForeground(ContextCompat.getDrawable(context, R.drawable.overlay_ui_pressed_chip));
            chip.setContentDescription(dpi + " dpi");
            chip.setOnClickListener(v -> {
                if (!MapsSettings.isEnabled(context)) return;
                MapsSettings.setDpi(context, dpi);
                refresh();
            });

            TextView value = new TextView(context, null, 0, R.style.UiText);
            value.setText(String.valueOf(dpi));
            value.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
            value.setTypeface(context.getResources().getFont(R.font.inter_semibold));
            chip.addView(value, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            TextView unit = new TextView(context, null, 0, R.style.UiText);
            unit.setText("dpi");
            unit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            unit.setAlpha(0.8f);
            LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            unitLp.topMargin = dp(2);
            chip.addView(unit, unitLp);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) lp.setMarginStart(dp(10));
            container.addView(chip, lp);
            chips.add(chip);
            chipTexts.add(new TextView[]{value, unit});
        }
    }

    /**
     * Applique l'état courant (interrupteur, densité choisie, accent).
     */
    private void refresh() {
        @ColorInt int accent = AccentManager.getColor(context);
        boolean enabled = MapsSettings.isEnabled(context);
        int dpi = MapsSettings.getDpi(context);

        switchTrack.setBackgroundTintList(enabled ? ColorStateList.valueOf(accent) : null);
        @ColorInt int onAccent = AccentColors.onAccent(accent);
        switchKnob.setBackgroundTintList(ColorStateList.valueOf(enabled
                ? onAccent : ContextCompat.getColor(context, R.color.ui_text_secondary)));
        FrameLayout.LayoutParams knob = (FrameLayout.LayoutParams) switchKnob.getLayoutParams();
        knob.gravity = enabled ? Gravity.END : Gravity.START;
        switchKnob.setLayoutParams(knob);
        switchTrack.setContentDescription(enabled ? "Activée" : "Désactivée");

        layoutDpi.setAlpha(enabled ? 1f : 0.4f);
        for (int i = 0; i < chips.size(); i++) {
            boolean selected = MapsSettings.DPI_CHOICES[i] == dpi;
            View chip = chips.get(i);
            chip.setSelected(selected);
            chip.setBackgroundTintList(selected ? ColorStateList.valueOf(accent) : null);
            int textColor = selected ? onAccent : ContextCompat.getColor(context, R.color.ui_text_primary);
            for (TextView text : chipTexts.get(i)) text.setTextColor(textColor);
        }
        btnDone.setBackgroundTintList(ColorStateList.valueOf(accent));
        btnDone.setTextColor(onAccent);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
