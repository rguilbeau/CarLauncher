package com.rguilbeau.carlauncher.component.dialog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.component.colorpicker.HueBarView;
import com.rguilbeau.carlauncher.component.colorpicker.SaturationValueView;
import com.rguilbeau.carlauncher.manager.AccentColors;
import com.rguilbeau.carlauncher.manager.AccentManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Popup Paramètres › Couleur d'accent (docs/maquette/CouleurAccent.dc.html) : onglets Jour / Nuit,
 * 8 couleurs de base par mode, sélecteur personnalisé (saturation-luminosité + teinte), aperçu et
 * avertissement de lisibilité. Chaque changement est enregistré aussitôt ; pendant l'édition, tout
 * l'écran prend la couleur du mode édité ({@link AccentManager#setPreviewMode}). Le bouton retour
 * rouvre la popup Paramètres.
 */
public class AccentDialog {

    /**
     * Nombre de pastilles par rangée.
     */
    private static final int PRESETS_PER_ROW = 4;

    private final Context context;
    private final UiDialog dialog;
    private final LinearLayout presetsContainer;
    private final TextView txtPresetHint;
    private final SaturationValueView pickerSatVal;
    private final HueBarView pickerHue;
    private final View viewCustomSwatch;
    private final TextView txtHex;
    private final ImageView imgStatus;
    private final TextView txtStatus;
    private final ImageView imgPreviewIcon;
    private final ImageView imgPreviewArc;
    private final TextView txtPreviewButton;
    private final TextView btnDone;
    private final TextView[] tabs = new TextView[2];
    private final View[] tabDots = new View[2];
    private final LinearLayout[] tabViews = new LinearLayout[2];
    private final List<FrameLayout> swatches = new ArrayList<>();
    private final List<TextView> swatchLabels = new ArrayList<>();

    /**
     * Mode édité : true pour la nuit.
     */
    private boolean night;

    /**
     * Couleur éditée en HSV, gardée telle quelle pour ne pas perdre la teinte sur un gris ou un noir.
     */
    private float[] hsv;

    /**
     * @param night Le mode ouvert en premier (tuile Jour ou Nuit des Paramètres).
     */
    public AccentDialog(@NonNull Context context, boolean night) {
        this.context = context;
        this.night = night;

        View body = LayoutInflater.from(context).inflate(R.layout.dialog_accent_body, null);
        presetsContainer = body.findViewById(R.id.layoutPresets);
        txtPresetHint = body.findViewById(R.id.txtPresetHint);
        pickerSatVal = body.findViewById(R.id.pickerSatVal);
        pickerHue = body.findViewById(R.id.pickerHue);
        viewCustomSwatch = body.findViewById(R.id.viewCustomSwatch);
        txtHex = body.findViewById(R.id.txtHex);
        imgStatus = body.findViewById(R.id.imgStatus);
        txtStatus = body.findViewById(R.id.txtStatus);
        imgPreviewIcon = body.findViewById(R.id.imgPreviewIcon);
        imgPreviewArc = body.findViewById(R.id.imgPreviewArc);
        txtPreviewButton = body.findViewById(R.id.txtPreviewButton);
        btnDone = body.findViewById(R.id.btnAccentDone);

        buildPresets();
        pickerSatVal.setOnChangeListener((s, v) -> {
            hsv[1] = s;
            hsv[2] = v;
            save();
        });
        pickerHue.setOnChangeListener(h -> {
            hsv[0] = h;
            save();
        });
        body.findViewById(R.id.btnAccentReset).setOnClickListener(v ->
                pick(AccentManager.getDefaultColor(this.night)));

        dialog = new UiDialog(context)
                .setTitle("Couleur d'accent")
                .setWidth(R.dimen.ui_dialog_width_wide)
                .setHeaderAccessory(buildTabs())
                .showBackButton(() -> new SettingsDialog(context).show())
                .setBody(body)
                .setOnDismissListener(() -> AccentManager.setPreviewMode(context, null));
        btnDone.setOnClickListener(v -> dialog.dismiss());

        selectMode(night);
    }

    public void show() {
        dialog.show();
    }

    /**
     * Onglets Jour / Nuit : icône, nom et pastille de la couleur du mode.
     */
    private View buildTabs() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setBackgroundResource(R.drawable.bg_ui_tab_group);
        group.setPadding(dp(4), dp(4), dp(4), dp(4));

        for (int i = 0; i < 2; i++) {
            boolean tabNight = i == 1;
            LinearLayout tab = new LinearLayout(context);
            tab.setOrientation(LinearLayout.HORIZONTAL);
            tab.setGravity(Gravity.CENTER_VERTICAL);
            tab.setPadding(dp(14), 0, dp(18), 0);
            tab.setClickable(true);
            tab.setFocusable(true);
            tab.setForeground(ContextCompat.getDrawable(context, R.drawable.overlay_ui_pressed_round));
            tab.setOnClickListener(v -> selectMode(tabNight));

            ImageView icon = new ImageView(context);
            icon.setImageResource(tabNight ? R.drawable.ic_ui_moon : R.drawable.ic_ui_sun);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tab.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));

            TextView label = new TextView(context, null, 0, R.style.UiText);
            label.setText(tabNight ? "Nuit" : "Jour");
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
            label.setTypeface(context.getResources().getFont(R.font.inter_semibold));
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            labelLp.setMarginStart(dp(10));
            tab.addView(label, labelLp);

            View dot = new View(context);
            dot.setBackgroundResource(R.drawable.bg_ui_accent_round);
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(16), dp(16));
            dotLp.setMarginStart(dp(10));
            tab.addView(dot, dotLp);

            LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
            if (i > 0) tabLp.setMarginStart(dp(4));
            group.addView(tab, tabLp);

            tabViews[i] = tab;
            tabs[i] = label;
            tabDots[i] = dot;
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        group.setLayoutParams(lp);
        return group;
    }

    /**
     * 2 rangées de 4 pastilles (pastille ronde + nom), remplies selon le mode par {@link #refresh}.
     */
    private void buildPresets() {
        LinearLayout row = null;
        for (int i = 0; i < AccentManager.DAY_PRESETS.length; i++) {
            if (i % PRESETS_PER_ROW == 0) {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) rowLp.topMargin = dp(12);
                presetsContainer.addView(row, rowLp);
            }
            int index = i;
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            row.addView(column, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout swatch = new FrameLayout(context);
            swatch.setClickable(true);
            swatch.setFocusable(true);
            swatch.setForeground(ContextCompat.getDrawable(context, R.drawable.overlay_ui_pressed_round));
            swatch.setOnClickListener(v -> pick(AccentManager.getPresets(night)[index].color));
            column.addView(swatch, new LinearLayout.LayoutParams(dp(70), dp(70)));

            ImageView check = new ImageView(context);
            check.setImageResource(R.drawable.ic_ui_check);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            swatch.addView(check, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));

            TextView label = new TextView(context, null, 0, R.style.UiText);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            label.setTypeface(context.getResources().getFont(R.font.inter_medium));
            column.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            swatches.add(swatch);
            swatchLabels.add(label);
        }
    }

    /**
     * Passe à l'édition du mode Jour ou Nuit ; tout l'écran prend la couleur de ce mode.
     */
    private void selectMode(boolean night) {
        this.night = night;
        hsv = AccentColors.colorToHsv(AccentManager.getColor(context, night));
        AccentManager.setPreviewMode(context, night);
        txtPresetHint.setText(night ? "Plus douces, pour ne pas éblouir" : "Vives, lisibles au soleil");
        refresh();
    }

    /**
     * Applique une couleur de base (ou la couleur par défaut).
     */
    private void pick(@ColorInt int color) {
        hsv = AccentColors.colorToHsv(color);
        save();
    }

    /**
     * Enregistre la couleur éditée (aperçu immédiat partout) et met la popup à jour.
     */
    private void save() {
        AccentManager.setColor(context, night, AccentColors.hsvToColor(hsv[0], hsv[1], hsv[2]));
        refresh();
    }

    private void refresh() {
        @ColorInt int color = AccentColors.hsvToColor(hsv[0], hsv[1], hsv[2]);
        @ColorInt int onColor = AccentColors.onAccent(color);
        ColorStateList tint = ColorStateList.valueOf(color);
        int primary = ContextCompat.getColor(context, R.color.ui_text_primary);
        int secondary = ContextCompat.getColor(context, R.color.ui_text_secondary);

        for (int i = 0; i < 2; i++) {
            boolean selected = (i == 1) == night;
            tabViews[i].setBackgroundResource(selected ? R.drawable.bg_ui_toggle_selected : 0);
            tabViews[i].setSelected(selected);
            tabs[i].setTextColor(selected ? primary : secondary);
            ((ImageView) tabViews[i].getChildAt(0)).setImageTintList(ColorStateList.valueOf(selected ? primary : secondary));
            tabDots[i].setBackgroundTintList(ColorStateList.valueOf(i == 1 && night || i == 0 && !night
                    ? color : AccentManager.getColor(context, i == 1)));
        }

        AccentManager.Preset[] presets = AccentManager.getPresets(night);
        for (int i = 0; i < swatches.size(); i++) {
            AccentManager.Preset preset = presets[i];
            boolean selected = preset.color == color;
            FrameLayout swatch = swatches.get(i);
            swatch.setBackground(swatchBackground(preset.color, selected));
            swatch.setSelected(selected);
            swatch.setContentDescription(preset.label);
            ImageView check = (ImageView) swatch.getChildAt(0);
            check.setVisibility(selected ? View.VISIBLE : View.GONE);
            check.setImageTintList(ColorStateList.valueOf(AccentColors.onAccent(preset.color)));
            TextView label = swatchLabels.get(i);
            label.setText(preset.label);
            label.setTextColor(selected ? primary : secondary);
        }

        pickerSatVal.setHsv(hsv[0], hsv[1], hsv[2]);
        pickerHue.setHue(hsv[0]);
        viewCustomSwatch.setBackgroundTintList(tint);
        txtHex.setText(AccentColors.toHex(color));

        AccentColors.Warning warning = AccentColors.warning(color, night);
        int statusColor = warning == null ? secondary : ContextCompat.getColor(context, R.color.ui_warning);
        imgStatus.setImageResource(warning == null ? R.drawable.ic_ui_check : R.drawable.ic_ui_alert);
        imgStatus.setImageTintList(ColorStateList.valueOf(statusColor));
        txtStatus.setText(warning == null ? "Bien lisible" : warning.message);
        txtStatus.setTextColor(statusColor);

        imgPreviewIcon.setImageTintList(tint);
        imgPreviewArc.setImageTintList(tint);
        txtPreviewButton.setBackgroundTintList(tint);
        txtPreviewButton.setTextColor(onColor);
        btnDone.setBackgroundTintList(tint);
        btnDone.setTextColor(onColor);
    }

    /**
     * Pastille de 56dp ; la pastille choisie est entourée d'un anneau clair séparé par un liseré
     * de la couleur de la carte (comme dans la maquette).
     */
    private Drawable swatchBackground(@ColorInt int color, boolean selected) {
        GradientDrawable dot = oval(color);
        if (!selected) {
            LayerDrawable layers = new LayerDrawable(new Drawable[]{dot});
            layers.setLayerInset(0, dp(7), dp(7), dp(7), dp(7));
            return layers;
        }
        LayerDrawable layers = new LayerDrawable(new Drawable[]{
                oval(ContextCompat.getColor(context, R.color.ui_text_primary)),
                oval(ContextCompat.getColor(context, R.color.ui_card)),
                dot
        });
        layers.setLayerInset(1, dp(3), dp(3), dp(3), dp(3));
        layers.setLayerInset(2, dp(7), dp(7), dp(7), dp(7));
        return layers;
    }

    private static GradientDrawable oval(@ColorInt int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
