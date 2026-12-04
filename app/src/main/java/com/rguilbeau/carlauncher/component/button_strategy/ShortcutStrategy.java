package com.rguilbeau.carlauncher.component.button_strategy;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.component.dialog.UiDialog;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.provider.apps.AppInfo;
import com.rguilbeau.carlauncher.provider.apps.AppProvider;
import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.List;

/**
 * Stratégie de comportement pour un bouton agissant comme un raccourci configurable.
 * <p>
 * <ul>
 *     <li><b>Clic simple :</b> Tente de récupérer et lancer le package de l'application mémorisée.</li>
 *     <li><b>Appui long :</b> Ouvre une liste avec icônes permettant d'assigner une application.</li>
 * </ul>
 * La récupération des applications est déléguée à {@link AppProvider}.
 * </p>
 *
 * @author rguilbeau
 * @version 1.2
 */
public class ShortcutStrategy implements ButtonStrategy {

    /**
     * Tag d'identification utilisé pour les journaux d'erreurs et de débogage (Logcat).
     */
    private static final String TAG = "ButtonShortcut";

    /**
     * Identifiant unique de ce raccourci, servant de clé dans les SharedPreferences pour mémoriser l'application associée.
     */
    private final String shortcutType;

    /**
     * Nombre d'applications visibles sans défilement dans la popup de choix.
     */
    private static final int MAX_VISIBLE_APPS = 5;

    /**
     * Constructeur initialisant la stratégie de raccourci.
     *
     * @param shortcutType Le type de raccourci (ex: "navigation", "music").
     */
    public ShortcutStrategy(String shortcutType) {
        this.shortcutType = shortcutType;
    }

    /**
     * Gère le clic simple sur le bouton.
     * Lit le nom de paquet de l'application configurée dans les préférences et tente de la lancer.
     *
     * @param context Le contexte Android utilisé pour accéder aux préférences et démarrer l'activité.
     */
    @Override
    public void onClick(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
            String intentPackage = prefs.getString(PerfsKey.ShortcutStrategy.getType(shortcutType), "");

            if (intentPackage.isEmpty()) {
                Toast.makeText(context, "Aucune application assignée. Faites un appui long.", Toast.LENGTH_LONG).show();
                return;
            }

            PackageManager pm = context.getPackageManager();
            Intent launchIntent = pm.getLaunchIntentForPackage(intentPackage);

            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launchIntent);
            } else {
                Toast.makeText(context, "Application non installée", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Failed to launch application for shortcut type: " + shortcutType, e);
            Toast.makeText(context, "Erreur lors du lancement de l'application", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Gère l'appui long sur le bouton.
     * Déclenche la boîte de dialogue permettant à l'utilisateur de sélectionner l'application à assigner à ce raccourci.
     *
     * @param context Le contexte Android courant.
     * @return true pour indiquer que l'événement a été entièrement consommé.
     */
    @Override
    public boolean onLongClick(Context context) {
        showAppSelectionDialog(context);
        return true;
    }

    /**
     * Affiche la popup « Choisir une application » (docs/maquette/AppChooser.dc.html) : liste des
     * applications avec leur icône, l'application actuellement choisie étant cochée. Un appui
     * mémorise l'application dans les préférences et ferme la popup.
     *
     * @param context Le contexte Android courant.
     */
    private void showAppSelectionDialog(Context context) {
        try {
            List<AppInfo> appList = AppProvider.getApps(context);

            if (appList.isEmpty()) {
                Toast.makeText(context, "Aucune application trouvée.", Toast.LENGTH_SHORT).show();
                return;
            }

            SharedPreferences prefs = context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
            String selectedPackage = prefs.getString(PerfsKey.ShortcutStrategy.getType(shortcutType), "");
            int accent = AccentManager.getColor(context);

            UiDialog dialog = new UiDialog(context)
                    .setTitle("Choisir une application")
                    .setSubtitle(getChooserSubtitle());

            LinearLayout list = new LinearLayout(context);
            list.setOrientation(LinearLayout.VERTICAL);
            LayoutInflater inflater = LayoutInflater.from(context);
            for (int i = 0; i < appList.size(); i++) {
                AppInfo app = appList.get(i);
                boolean selected = app.packageName.equals(selectedPackage);

                View row = inflater.inflate(R.layout.item_app_choice, list, false);
                ((ImageView) row.findViewById(R.id.imgAppIcon)).setImageDrawable(app.icon);
                TextView name = row.findViewById(R.id.txtAppName);
                name.setText(app.name);
                if (selected) {
                    name.setTypeface(context.getResources().getFont(R.font.inter_semibold));
                    ImageView check = row.findViewById(R.id.imgAppSelected);
                    check.setImageTintList(ColorStateList.valueOf(accent));
                    check.setVisibility(View.VISIBLE);
                }
                row.findViewById(R.id.dividerApp).setVisibility(i < appList.size() - 1 ? View.VISIBLE : View.GONE);
                row.setOnClickListener(v -> {
                    prefs.edit().putString(PerfsKey.ShortcutStrategy.getType(shortcutType), app.packageName).apply();
                    Toast.makeText(context, app.name + " assignée", Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                });
                list.addView(row);
            }

            // Liste défilante de quelques lignes au plus, pour laisser le bouton Annuler visible
            ScrollView scroll = new ScrollView(context);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setBackgroundResource(R.drawable.bg_ui_surface_list);
            scroll.setClipToOutline(true);
            scroll.addView(list);
            int rowHeight = Math.round(65 * context.getResources().getDisplayMetrics().density);
            scroll.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    rowHeight * Math.min(appList.size(), MAX_VISIBLE_APPS)));

            dialog.setBody(scroll)
                    .addButton("Annuler", UiDialog.ButtonStyle.SECONDARY, null)
                    .show();

        } catch (Exception e) {
            CarLog.e(TAG, "Error while loading or displaying installed applications", e);
            Toast.makeText(context, "Impossible de charger la liste des applications", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * @return Le sous-titre de la popup de choix, selon l'élément qui ouvre l'application.
     */
    @Nullable
    private String getChooserSubtitle() {
        switch (shortcutType) {
            case "phone":
                return "Appli ouverte par la tuile Téléphone";
            case "music":
                return "Appli ouverte par la carte Musique et lancée au contact";
            case "settings":
                return "Appli ouverte par « Paramètres de la voiture »";
            default:
                return null;
        }
    }
}