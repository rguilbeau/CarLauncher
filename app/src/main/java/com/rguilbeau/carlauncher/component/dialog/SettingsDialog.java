package com.rguilbeau.carlauncher.component.dialog;

import android.content.Context;
import android.content.Intent;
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
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.CarLauncherApp;
import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.activity.LogViewerActivity;
import com.rguilbeau.carlauncher.component.button_strategy.ShortcutStrategy;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.utils.DeviceEnvironment;

import java.util.ArrayList;
import java.util.List;

/**
 * Popup Paramètres du launcher (docs/maquette/Parametres.dc.html) : couleur d'accent avec aperçu
 * en direct, accès aux paramètres de la voiture, à la mise à jour et aux journaux, version de
 * l'application (badge DEV hors production).
 */
public class SettingsDialog {

    /**
     * Type de raccourci (clé de préférence) de l'application « Paramètres de la voiture ».
     * Reprend la clé de l'ancienne tuile Paramètres pour conserver l'application déjà choisie.
     */
    private static final String CAR_SETTINGS_SHORTCUT = "settings";

    private final Context context;
    private final UiDialog dialog;
    private final List<ImageView> rowIcons = new ArrayList<>();
    private final List<FrameLayout> swatches = new ArrayList<>();
    private final List<TextView> swatchLabels = new ArrayList<>();
    private final TextView btnDone;

    /**
     * Instance stable de l'observateur d'accent (aperçu en direct dans la popup elle-même).
     */
    private final AccentManager.AccentListener accentListener = this::applyAccent;

    public SettingsDialog(@NonNull Context context) {
        this.context = context;

        View body = LayoutInflater.from(context).inflate(R.layout.dialog_settings_body, null);
        btnDone = body.findViewById(R.id.btnDone);

        buildSwatches(body.findViewById(R.id.layoutSwatches));

        ShortcutStrategy carSettings = new ShortcutStrategy(CAR_SETTINGS_SHORTCUT);
        View rowCar = bindRow(body.findViewById(R.id.rowCarSettings), R.drawable.ic_ui_car,
                "Paramètres de la voiture", "Appui long pour choisir l'appli", R.drawable.ic_ui_external);
        rowCar.setOnClickListener(v -> carSettings.onClick(context));
        rowCar.setOnLongClickListener(v -> carSettings.onLongClick(context));

        bindRow(body.findViewById(R.id.rowUpdate), R.drawable.ic_ui_download,
                "Mise à jour", "Rechercher une nouvelle version", R.drawable.ic_ui_chevron_right)
                .setOnClickListener(v -> {
                    dismiss();
                    new UpdateDialog(context).show();
                });

        bindRow(body.findViewById(R.id.rowDeveloper), R.drawable.ic_ui_terminal,
                "Développeur", "Afficher et exporter les logs", R.drawable.ic_ui_chevron_right)
                .setOnClickListener(v -> {
                    dismiss();
                    context.startActivity(new Intent(context, LogViewerActivity.class));
                });

        ((TextView) body.findViewById(R.id.txtVersion)).setText("Version " + CarLauncherApp.getCurrentVersion(context));
        body.findViewById(R.id.badgeDev).setVisibility(DeviceEnvironment.isProd() ? View.GONE : View.VISIBLE);

        dialog = new UiDialog(context)
                .setTitle("Paramètres")
                .showCloseButton()
                .setBody(body)
                .setOnDismissListener(() -> AccentManager.removeListener(accentListener));
        btnDone.setOnClickListener(v -> dismiss());
    }

    public void show() {
        AccentManager.addListener(context, accentListener);
        dialog.show();
    }

    public void dismiss() {
        dialog.dismiss();
    }

    /**
     * Crée les 6 pastilles d'accent (pastille ronde + nom) ; un appui applique l'accent partout.
     */
    private void buildSwatches(LinearLayout container) {
        for (AccentManager.Accent accent : AccentManager.Accent.values()) {
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            container.addView(column, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout swatch = new FrameLayout(context);
            swatch.setClickable(true);
            swatch.setFocusable(true);
            swatch.setContentDescription(accent.label);
            swatch.setOnClickListener(v -> AccentManager.setAccent(context, accent));
            column.addView(swatch, new LinearLayout.LayoutParams(dp(70), dp(70)));

            ImageView check = new ImageView(context);
            check.setImageResource(R.drawable.ic_ui_check);
            check.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.ui_text_on_accent)));
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams checkParams = new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER);
            swatch.addView(check, checkParams);

            TextView label = new TextView(context, null, 0, R.style.UiText);
            label.setText(accent.label);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            label.setTypeface(context.getResources().getFont(R.font.inter_medium));
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            labelParams.topMargin = dp(5);
            column.addView(label, labelParams);

            swatches.add(swatch);
            swatchLabels.add(label);
        }
    }

    /**
     * Remplit une ligne de la liste et retourne la vue cliquable.
     */
    private View bindRow(View row, @DrawableRes int icon, String title, String subtitle, @DrawableRes int trailing) {
        ImageView rowIcon = row.findViewById(R.id.rowIcon);
        rowIcon.setImageResource(icon);
        rowIcons.add(rowIcon);
        ((TextView) row.findViewById(R.id.rowTitle)).setText(title);
        ((TextView) row.findViewById(R.id.rowSubtitle)).setText(subtitle);
        ((ImageView) row.findViewById(R.id.rowTrailing)).setImageResource(trailing);
        return row;
    }

    /**
     * Applique l'accent courant aux icônes, au bouton Terminé et à la sélection des pastilles.
     */
    private void applyAccent(@ColorInt int color) {
        ColorStateList tint = ColorStateList.valueOf(color);
        for (ImageView icon : rowIcons) {
            icon.setImageTintList(tint);
        }
        btnDone.setBackgroundTintList(tint);

        AccentManager.Accent selected = AccentManager.getAccent(context);
        AccentManager.Accent[] accents = AccentManager.Accent.values();
        for (int i = 0; i < accents.length; i++) {
            boolean isSelected = accents[i] == selected;
            swatches.get(i).setBackground(swatchBackground(ContextCompat.getColor(context, accents[i].colorRes), isSelected));
            swatches.get(i).getChildAt(0).setVisibility(isSelected ? View.VISIBLE : View.GONE);
            swatches.get(i).setSelected(isSelected);
            swatchLabels.get(i).setTextColor(ContextCompat.getColor(context,
                    isSelected ? R.color.ui_text_primary : R.color.ui_text_secondary));
        }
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
