package com.rguilbeau.carlauncher.activity;

import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.view.AppDrawerAdapter;
import com.rguilbeau.carlauncher.provider.apps.AppInfo;
import com.rguilbeau.carlauncher.provider.apps.AppProvider;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Activité chargée d'afficher la grille complète des applications installées sur le système
 * (docs/maquette/AppDrawer.dc.html).
 * Gère le chargement asynchrone des applications pour éviter les blocages de l'interface graphique.
 * La mise à jour et les journaux sont accessibles depuis la popup Paramètres.
 *
 * @author rguilbeau
 */
public class AppDrawerActivity extends AppCompatActivity {

    /**
     * Tag utilisé pour l'identification des messages de journalisation (logs) de cette classe.
     */
    private static final String TAG = "AppDrawerActivity";

    /**
     * Nombre de colonnes de la grille.
     */
    private static final int GRID_COLUMNS = 6;

    /**
     * Initialise l'interface de la grille d'applications.
     * Configure le bouton retour et lance le chargement asynchrone des applications.
     *
     * @param savedInstanceState L'état précédemment sauvegardé de l'activité, si existant.
     */
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_app_drawer);

        try {
            ImageView btnBack = findViewById(R.id.btnBack);
            btnBack.setOnClickListener(v -> finish());

            RecyclerView rvApps = findViewById(R.id.rvApps);
            ProgressBar progressLoadingApps = findViewById(R.id.progressLoadingApps);
            progressLoadingApps.setIndeterminateTintList(ColorStateList.valueOf(AccentManager.getColor(this)));

            rvApps.setLayoutManager(new GridLayoutManager(this, GRID_COLUMNS));
            rvApps.addItemDecoration(new GridSpacingDecoration(
                    getResources().getDimensionPixelSize(R.dimen.ui_gap), GRID_COLUMNS));
            loadAppsAsynchronously(rvApps, progressLoadingApps);

        } catch (Exception e) {
            CarLog.e(TAG, "Error initializing the AppDrawer", e);
        }
    }

    /**
     * Réapplique le mode immersif (barres système masquées), comme sur l'accueil.
     */
    @Override
    protected void onResume() {
        super.onResume();
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    /**
     * Exécute la récupération des applications installées sur un thread d'arrière-plan,
     * puis met à jour l'interface utilisateur une fois le processus terminé.
     *
     * @param rvApps              Le composant RecyclerView devant recevoir la liste.
     * @param progressLoadingApps Le composant ProgressBar à masquer à la fin du chargement.
     */
    private void loadAppsAsynchronously(RecyclerView rvApps, ProgressBar progressLoadingApps) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                // Opération lourde traitée en arrière-plan
                List<AppInfo> installedApps = AppProvider.getApps(AppDrawerActivity.this);

                // Retour sur le thread principal pour modifier l'interface
                handler.post(() -> {
                    AppDrawerAdapter adapter = new AppDrawerAdapter(AppDrawerActivity.this, installedApps);
                    rvApps.setAdapter(adapter);

                    TextView txtAppCount = findViewById(R.id.txtAppCount);
                    txtAppCount.setText(installedApps.size() + " applications");

                    progressLoadingApps.setVisibility(View.GONE);
                    rvApps.setVisibility(View.VISIBLE);
                });
            } catch (Exception e) {
                CarLog.e(TAG, "Error during asynchronous app retrieval", e);
            }
        });
    }

    /**
     * Espacement régulier entre les tuiles de la grille (16dp entre colonnes et entre lignes,
     * sans marge sur les bords).
     */
    private static class GridSpacingDecoration extends RecyclerView.ItemDecoration {

        private final int spacing;
        private final int columns;

        GridSpacingDecoration(int spacing, int columns) {
            this.spacing = spacing;
            this.columns = columns;
        }

        @Override
        public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            int position = parent.getChildAdapterPosition(view);
            int column = position % columns;
            outRect.left = column * spacing / columns;
            outRect.right = spacing - (column + 1) * spacing / columns;
            outRect.top = position >= columns ? spacing : 0;
        }
    }
}
