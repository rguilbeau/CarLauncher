package com.rguilbeau.carlauncher.component.dialog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.CarLauncherApp;
import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.selfupdate.GitHubUpdater;
import com.rguilbeau.carlauncher.selfupdate.ReleaseItem;
import com.rguilbeau.carlauncher.selfupdate.UpdateListener;

import java.util.List;
import java.util.Locale;

/**
 * Popup de mise à jour de l'application depuis les releases GitHub
 * (docs/maquette/UpdateStates.dc.html) : recherche des versions, choix de la version,
 * téléchargement, installation, puis succès ou erreur.
 * <p>
 * Les callbacks de {@link GitHubUpdater} arrivent sur le thread principal.
 * </p>
 */
public class UpdateDialog implements UpdateListener {

    /**
     * Nombre de versions visibles sans défilement.
     */
    private static final int MAX_VISIBLE_VERSIONS = 5;

    private final Context context;
    private final UiDialog dialog;
    private final GitHubUpdater updater;
    private final View progressBody;
    private final ImageView imgResult;
    private final TextView txtStatus;
    private final TextView txtPercent;
    private final ProgressBar progressBar;
    private final TextView txtNote;
    private final String currentVersion;

    public UpdateDialog(@NonNull Context context) {
        this.context = context;
        this.currentVersion = CarLauncherApp.getCurrentVersion(context);

        progressBody = LayoutInflater.from(context).inflate(R.layout.dialog_update_progress, null);
        imgResult = progressBody.findViewById(R.id.imgUpdateResult);
        txtStatus = progressBody.findViewById(R.id.txtUpdateStatus);
        txtPercent = progressBody.findViewById(R.id.txtUpdatePercent);
        progressBar = progressBody.findViewById(R.id.progressUpdate);
        txtNote = progressBody.findViewById(R.id.txtUpdateNote);

        ColorStateList accent = ColorStateList.valueOf(AccentManager.getColor(context));
        progressBar.setProgressTintList(accent);
        progressBar.setIndeterminateTintList(accent);

        dialog = new UiDialog(context)
                .setTitle("Mise à jour")
                .setCancelable(false)
                .setBody(progressBody);
        showStatus("Connexion à GitHub…");
        dialog.addButton("Fermer", UiDialog.ButtonStyle.SECONDARY, null);

        updater = new GitHubUpdater(context);
        updater.setUpdateListener(this);
    }

    /**
     * Affiche la popup et lance la recherche des versions.
     */
    public void show() {
        dialog.show();
        updater.fetchVersions();
    }

    /**
     * Étape 2 : liste des versions disponibles, la version installée étant signalée.
     */
    @Override
    public void onVersionsFetched(List<ReleaseItem> releases) {
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);

        LayoutInflater inflater = LayoutInflater.from(context);
        for (int i = 0; i < releases.size(); i++) {
            ReleaseItem release = releases.get(i);
            View row = inflater.inflate(R.layout.item_dialog_version, list, false);
            ((TextView) row.findViewById(R.id.txtVersion)).setText(release.version);
            row.findViewById(R.id.badgeInstalled).setVisibility(release.version.equals(currentVersion) ? View.VISIBLE : View.GONE);
            row.findViewById(R.id.dividerVersion).setVisibility(i < releases.size() - 1 ? View.VISIBLE : View.GONE);
            row.setOnClickListener(v -> startUpdate(release));
            list.addView(row);
        }

        // Au-delà de quelques versions, la liste défile pour laisser les boutons visibles
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundResource(R.drawable.bg_ui_surface_list);
        scroll.setClipToOutline(true);
        scroll.addView(list);
        int rowHeight = Math.round(57 * context.getResources().getDisplayMetrics().density);
        scroll.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                rowHeight * Math.min(releases.size(), MAX_VISIBLE_VERSIONS)));

        dialog.setTitle("Choisir une version")
                .setSubtitle("Installée : " + currentVersion)
                .setBody(scroll)
                .clearButtons()
                .addButton("Annuler", UiDialog.ButtonStyle.SECONDARY, null);
    }

    /**
     * Étapes 3-4 : téléchargement puis installation de la version choisie.
     */
    private void startUpdate(ReleaseItem release) {
        dialog.setTitle("Mise à jour")
                .setSubtitle("Version " + release.version)
                .setBody(progressBody)
                .clearButtons();
        showStatus("Téléchargement…");
        txtNote.setText("Ne coupez pas le contact pendant la mise à jour.");
        txtNote.setVisibility(View.VISIBLE);
        updater.update(release);
    }

    @Override
    public void onStatusUpdate(String status) {
        txtStatus.setText(status);
    }

    @Override
    public void onProgress(int progress) {
        progressBar.setIndeterminate(false);
        progressBar.setProgress(progress);
        txtStatus.setText("Téléchargement");
        txtPercent.setText(String.format(Locale.FRANCE, "%d %%", progress));
        txtPercent.setVisibility(View.VISIBLE);
    }

    /**
     * Erreur : message en rouge, la popup devient fermable.
     */
    @Override
    public void onError(String error) {
        showResult(false, "Erreur : " + error);
        dialog.setBody(progressBody)
                .setCancelable(true)
                .clearButtons()
                .addButton("Fermer", UiDialog.ButtonStyle.SECONDARY, null);
    }

    /**
     * Étape 5 : mise à jour installée.
     */
    @Override
    public void onSuccess() {
        showResult(true, "Mise à jour installée !");
        dialog.setCancelable(true)
                .clearButtons()
                .addButton("Terminé", UiDialog.ButtonStyle.PRIMARY, null);
    }

    /**
     * Affiche un statut en cours (barre indéterminée, sans pourcentage).
     */
    private void showStatus(String status) {
        imgResult.setVisibility(View.GONE);
        txtStatus.setText(status);
        txtStatus.setTextColor(ContextCompat.getColor(context, R.color.ui_text_tertiary));
        txtPercent.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(true);
    }

    /**
     * Affiche le résultat final (succès en accent, erreur en rouge) à la place de la progression.
     */
    private void showResult(boolean success, String message) {
        int color = success ? AccentManager.getColor(context) : ContextCompat.getColor(context, R.color.ui_danger);
        imgResult.setImageResource(success ? R.drawable.ic_ui_check : R.drawable.ic_ui_error);
        imgResult.setImageTintList(ColorStateList.valueOf(color));
        imgResult.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(context,
                success ? R.color.ui_surface : R.color.ui_danger_background)));
        imgResult.setVisibility(View.VISIBLE);
        txtStatus.setText(message);
        txtStatus.setTextColor(success ? ContextCompat.getColor(context, R.color.ui_text_primary) : color);
        txtPercent.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        txtNote.setVisibility(View.GONE);
    }
}
