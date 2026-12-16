package com.rguilbeau.carlauncher.component.dialog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.RestartManager;

/**
 * Popup Paramètres › Redémarrer (docs/maquette/Redemarrer.dc.html) : relancer l'application ou
 * redémarrer la tablette. Le choix s'applique aussitôt (le bouton « Redémarrer… » des Paramètres
 * sert déjà de garde-fou) ; la popup affiche ensuite « Redémarrage… », ou l'échec si le démon
 * root ne répond pas. Le bouton retour rouvre la popup Paramètres.
 */
public class RestartDialog {

    private final Context context;
    private final UiDialog dialog;
    private final View layoutChoices;
    private final View layoutRestarting;
    private final ProgressBar progress;
    private final ImageView imgError;
    private final TextView txtTitle;
    private final TextView txtText;

    public RestartDialog(@NonNull Context context) {
        this.context = context;

        View body = LayoutInflater.from(context).inflate(R.layout.dialog_restart_body, null);
        layoutChoices = body.findViewById(R.id.layoutRestartChoices);
        layoutRestarting = body.findViewById(R.id.layoutRestarting);
        progress = body.findViewById(R.id.progressRestart);
        imgError = body.findViewById(R.id.imgRestartError);
        txtTitle = body.findViewById(R.id.txtRestartTitle);
        txtText = body.findViewById(R.id.txtRestartText);

        // Les retours d'appui des lignes restent dans les coins arrondis de la liste.
        layoutChoices.setClipToOutline(true);
        ((ImageView) body.findViewById(R.id.imgRestartApp))
                .setImageTintList(ColorStateList.valueOf(AccentManager.getColor(context)));

        body.findViewById(R.id.rowRestartApp).setOnClickListener(v -> {
            showRestarting(false);
            RestartManager.restartApp(context);
        });
        body.findViewById(R.id.rowRestartTablet).setOnClickListener(v -> {
            showRestarting(true);
            RestartManager.rebootTablet(this::showRebootFailed);
        });

        dialog = new UiDialog(context)
                .setTitle("Redémarrer")
                .showBackButton(() -> new SettingsDialog(context).show())
                .setBody(body)
                .addButton("Annuler", UiDialog.ButtonStyle.SECONDARY, () -> new SettingsDialog(context).show());
    }

    public void show() {
        dialog.show();
    }

    /**
     * Remplace les choix par l'écran « Redémarrage… » (sans en-tête ni bouton, non fermable).
     */
    private void showRestarting(boolean tablet) {
        layoutChoices.setVisibility(View.GONE);
        layoutRestarting.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        imgError.setVisibility(View.GONE);
        progress.setIndeterminateTintList(ColorStateList.valueOf(tablet
                ? ContextCompat.getColor(context, R.color.ui_danger) : AccentManager.getColor(context)));
        txtTitle.setText(tablet ? "Redémarrage de la tablette…" : "Redémarrage de l'application…");
        txtText.setText(tablet
                ? "L'écran va s'éteindre puis se rallumer sur l'accueil."
                : "L'accueil revient dans quelques secondes.");
        dialog.setHeaderVisible(false).clearButtons().setCancelable(false);
    }

    /**
     * Le démon root ne répond pas : la tablette ne peut pas être redémarrée d'ici.
     */
    private void showRebootFailed() {
        if (!dialog.isShowing()) return;
        progress.setVisibility(View.GONE);
        imgError.setVisibility(View.VISIBLE);
        txtTitle.setText("Redémarrage impossible");
        txtText.setText("Le service root ne répond pas.\nRedémarrez la tablette avec son bouton.");
        dialog.setCancelable(true).addButton("Fermer", UiDialog.ButtonStyle.SECONDARY, null);
    }
}
