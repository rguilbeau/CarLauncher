package com.rguilbeau.carlauncher.component.dialog;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.CarLauncherApp;
import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.activity.LogViewerActivity;
import com.rguilbeau.carlauncher.component.button_strategy.ShortcutStrategy;
import com.rguilbeau.carlauncher.manager.AccentColors;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.AutoPlayManager;
import com.rguilbeau.carlauncher.manager.maps.MapsSettings;
import com.rguilbeau.carlauncher.utils.DeviceEnvironment;

import java.util.ArrayList;
import java.util.List;

/**
 * Popup Paramètres du launcher (docs/maquette/Parametres.dc.html) : couleurs d'accent du jour et
 * de la nuit (ouvrent {@link AccentDialog}), accès aux paramètres de la voiture, à la carte sur
 * l'accueil, à la mise à jour et aux journaux, version de l'application (badge DEV hors production).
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
    private final View tileDay;
    private final View tileNight;
    private final TextView btnDone;
    private final View rowAutoplayFast;

    /**
     * Instance stable de l'observateur d'accent (aperçu en direct dans la popup elle-même).
     */
    private final AccentManager.AccentListener accentListener = this::applyAccent;

    public SettingsDialog(@NonNull Context context) {
        this.context = context;

        View body = LayoutInflater.from(context).inflate(R.layout.dialog_settings_body, null);
        btnDone = body.findViewById(R.id.btnDone);
        // Les retours d'appui des lignes restent dans les coins arrondis de la liste.
        body.findViewById(R.id.layoutSettingsList).setClipToOutline(true);

        tileDay = body.findViewById(R.id.tileAccentDay);
        tileNight = body.findViewById(R.id.tileAccentNight);
        bindAccentTile(tileDay, false);
        bindAccentTile(tileNight, true);

        ShortcutStrategy carSettings = new ShortcutStrategy(CAR_SETTINGS_SHORTCUT);
        View rowCar = bindRow(body.findViewById(R.id.rowCarSettings), R.drawable.ic_ui_car,
                "Paramètres de la voiture", "Appui long pour choisir l'appli", R.drawable.ic_ui_external);
        rowCar.setOnClickListener(v -> carSettings.onClick(context));
        rowCar.setOnLongClickListener(v -> carSettings.onLongClick(context));

        int dpi = MapsSettings.getDpi(context);
        String mapsState = MapsSettings.isEnabled(context) ? "Activée · " + dpi + " dpi" : "Désactivée";
        bindRow(body.findViewById(R.id.rowMapsHome), R.drawable.ic_ui_map,
                "Carte sur l'accueil", mapsState, R.drawable.ic_ui_chevron_right)
                .setOnClickListener(v -> {
                    dismiss();
                    new MapsSettingsDialog(context).show();
                });

        // Lecture auto rapide : réglage direct par l'interrupteur de la ligne
        rowAutoplayFast = body.findViewById(R.id.rowAutoplayFast);
        bindRow(rowAutoplayFast, R.drawable.ic_ui_bolt, "Lecture auto rapide", "", R.drawable.ic_ui_chevron_right);
        rowAutoplayFast.findViewById(R.id.rowTrailing).setVisibility(View.GONE);
        rowAutoplayFast.findViewById(R.id.rowSwitchTrack).setVisibility(View.VISIBLE);
        rowAutoplayFast.setOnClickListener(v -> {
            AutoPlayManager.setFast(context, !AutoPlayManager.isFast(context));
            refreshAutoplayFast();
        });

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
        body.findViewById(R.id.btnRestart).setOnClickListener(v -> {
            dismiss();
            new RestartDialog(context).show();
        });
    }

    public void show() {
        AccentManager.addListener(context, accentListener);
        dialog.show();
    }

    public void dismiss() {
        dialog.dismiss();
    }

    /**
     * Prépare la tuile Jour ou Nuit : un appui ouvre la popup Couleur d'accent sur ce mode.
     */
    private void bindAccentTile(View tile, boolean night) {
        ((ImageView) tile.findViewById(R.id.tileIcon)).setImageResource(night ? R.drawable.ic_ui_moon : R.drawable.ic_ui_sun);
        ((TextView) tile.findViewById(R.id.tileTitle)).setText(night ? "Nuit" : "Jour");
        tile.setOnClickListener(v -> {
            dismiss();
            new AccentDialog(context, night).show();
        });
    }

    /**
     * Met à jour la pastille et le nom (« Menthe · #5EEAD4 ») d'une tuile d'accent.
     */
    private void refreshAccentTile(View tile, boolean night) {
        @ColorInt int color = AccentManager.getColor(context, night);
        ImageView icon = tile.findViewById(R.id.tileIcon);
        icon.setBackgroundTintList(ColorStateList.valueOf(color));
        icon.setImageTintList(ColorStateList.valueOf(AccentColors.onAccent(color)));
        String label = AccentManager.presetLabel(color, night);
        ((TextView) tile.findViewById(R.id.tileSubtitle)).setText(
                (label != null ? label : "Personnalisée") + " · " + AccentColors.toHex(color));
        tile.setContentDescription("Couleur " + (night ? "de nuit" : "de jour") + " : "
                + (label != null ? label : AccentColors.toHex(color)));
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
     * Applique l'accent courant aux icônes, au bouton Terminé et aux tuiles Jour / Nuit.
     */
    private void applyAccent(@ColorInt int color) {
        ColorStateList tint = ColorStateList.valueOf(color);
        for (ImageView icon : rowIcons) {
            icon.setImageTintList(tint);
        }
        btnDone.setBackgroundTintList(tint);
        btnDone.setTextColor(AccentColors.onAccent(color));
        refreshAccentTile(tileDay, false);
        refreshAccentTile(tileNight, true);
        refreshAutoplayFast();
    }

    /**
     * Applique l'état de la Lecture auto rapide à sa ligne : sous-titre et interrupteur.
     */
    private void refreshAutoplayFast() {
        boolean fast = AutoPlayManager.isFast(context);
        ((TextView) rowAutoplayFast.findViewById(R.id.rowSubtitle)).setText(fast
                ? "Musique lancée sans ouvrir l'appli" : "Ouvre l'appli musicale (plus lent)");
        @ColorInt int accent = AccentManager.getColor(context);
        View track = rowAutoplayFast.findViewById(R.id.rowSwitchTrack);
        View knob = rowAutoplayFast.findViewById(R.id.rowSwitchKnob);
        track.setBackgroundTintList(fast ? ColorStateList.valueOf(accent) : null);
        knob.setBackgroundTintList(ColorStateList.valueOf(fast
                ? AccentColors.onAccent(accent) : ContextCompat.getColor(context, R.color.ui_text_secondary)));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) knob.getLayoutParams();
        lp.gravity = fast ? Gravity.END : Gravity.START;
        knob.setLayoutParams(lp);
        rowAutoplayFast.setContentDescription("Lecture auto rapide : " + (fast ? "activée" : "désactivée"));
    }
}
