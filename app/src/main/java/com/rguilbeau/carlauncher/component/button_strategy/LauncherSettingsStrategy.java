package com.rguilbeau.carlauncher.component.button_strategy;

import android.content.Context;

import com.rguilbeau.carlauncher.component.dialog.SettingsDialog;

/**
 * Stratégie de la tuile « Paramètres » : ouvre la popup des réglages du launcher.
 */
public class LauncherSettingsStrategy implements ButtonStrategy {

    /**
     * Identifiant unique du type de stratégie pour la tuile Paramètres.
     */
    public static final String TYPE = "launcher_settings";

    /**
     * Ouvre la popup Paramètres.
     *
     * @param context Le contexte de l'activité, nécessaire à l'affichage de la popup.
     */
    @Override
    public void onClick(Context context) {
        new SettingsDialog(context).show();
    }

    /**
     * Consomme l'appui long sans action.
     *
     * @param context Le contexte Android.
     * @return true pour indiquer que l'événement a été consommé.
     */
    @Override
    public boolean onLongClick(Context context) {
        return true;
    }
}
