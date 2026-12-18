package com.rguilbeau.carlauncher.component;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.ColorStateList;
import android.os.IBinder;
import android.util.AttributeSet;

import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.component.dialog.UiDialog;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.service.trip.TripListener;
import com.rguilbeau.carlauncher.service.trip.TripService;
import com.rguilbeau.carlauncher.service.trip.TripStats;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.Locale;

/**
 * Composant d'interface utilisateur autonome héritant de {@link FrameLayout}.
 * <p>
 * Ce composant assure l'affichage des données de statistiques de trajet (distance parcourue et temps de conduite).
 * Il s'abonne à {@link TripService} via {@link TripListener} afin de mettre à jour l'affichage en temps réel
 * et permet une réinitialisation manuelle (côté affichage uniquement) via le bouton poubelle.
 * </p>
 *
 * @author rguilbeau
 * @version 1.0
 */
public class CardTrip extends FrameLayout implements TripListener {

    /**
     * Tag d'identification utilisé pour les journaux d'erreurs et de débogage (Logcat).
     */
    private static final String TAG = "CardTrip";

    /**
     * Composant visuel affichant la distance de trajet convertie en kilomètres.
     */
    private final TextView txtTripDistance;

    /**
     * Composant visuel affichant le temps de trajet formaté (heures et minutes).
     */
    private final TextView txtTripTime;

    /**
     * Unité du temps de conduite (« min »), masquée au-delà d'une heure (« 1h06 »).
     */
    private final TextView txtTripTimeUnit;

    /**
     * Icône du titre « Aujourd'hui », teintée de la couleur d'accent.
     */
    private final ImageView imgTripIcon;

    /**
     * Instance stable de l'observateur d'accent, conservée pour pouvoir se désabonner.
     */
    private final AccentManager.AccentListener accentListener;

    /**
     * Référence vers le service de trajet une fois la connexion établie.
     */
    private TripService tripService;

    /**
     * Indicateur d'état précisant si le composant est actuellement attaché au service de trajet.
     */
    private boolean isBound = false;

    /**
     * Gère le cycle de vie de la connexion avec le service de trajet.
     */
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        /**
         * Récupère l'instance du service de trajet et s'y abonne.
         */
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            TripService.LocalBinder binder = (TripService.LocalBinder) service;
            tripService = binder.getService();
            tripService.addListener(CardTrip.this);
        }

        /**
         * Oublie la référence au service de trajet devenue invalide.
         */
        @Override
        public void onServiceDisconnected(ComponentName name) {
            tripService = null;
        }
    };

    /**
     * Constructeur utilisé lors de l'instanciation de la vue depuis un fichier de layout XML.
     * Inflate la vue, relie les composants graphiques et attache l'écouteur de clic pour le reset.
     *
     * @param context Le contexte Android associé à l'environnement d'exécution.
     * @param attrs   Ensemble d'attributs XML passés au composant lors de son gonflage.
     */
    public CardTrip(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        LayoutInflater.from(context).inflate(R.layout.card_trip, this, true);

        txtTripDistance = findViewById(R.id.txtTripDistance);
        txtTripTime = findViewById(R.id.txtTripTime);
        txtTripTimeUnit = findViewById(R.id.txtTripTimeUnit);
        imgTripIcon = findViewById(R.id.imgTripIcon);
        accentListener = color -> imgTripIcon.setImageTintList(ColorStateList.valueOf(color));

        // Bouton poubelle : propose la réinitialisation du trajet du jour
        View btnReset = findViewById(R.id.btnTripReset);
        if (btnReset != null) {
            btnReset.setOnClickListener(v -> reset());
        } else {
            CarLog.e(TAG, "ID btnTripReset not found (CardTrip)");
        }
    }

    /**
     * Mode compact de l'accueil en guidage (docs/maquette/AccueilGuidage.dc.html) : chiffres en 48 et
     * 30 au lieu de 52 et 32, « de conduite » à côté de la durée, espacements resserrés pour tenir
     * dans la carte Conduite de 196.
     */
    public void setCompact(boolean compact) {
        txtTripDistance.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(
                compact ? R.dimen.ui_text_trip_km_compact : R.dimen.ui_text_trip_km));
        txtTripTime.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(
                compact ? R.dimen.ui_text_trip_time_compact : R.dimen.ui_text_trip_time));
        int gap = Math.round((compact ? 8 : 12) * getResources().getDisplayMetrics().density);
        for (int id : new int[]{R.id.tripDivider, R.id.layoutTripTime}) setMarginTop(findViewById(id), gap);
        findViewById(R.id.txtTripTimeLabel).setVisibility(compact ? GONE : VISIBLE);
        findViewById(R.id.txtTripTimeLabelInline).setVisibility(compact ? VISIBLE : GONE);
        // Compact : le bloc km / durée remonte vers la poubelle, pour ne pas descendre au bas de la carte
        float lift = compact ? -10 * getResources().getDisplayMetrics().density : 0;
        for (int id : new int[]{R.id.layoutTripDistance, R.id.tripDivider, R.id.layoutTripTime}) {
            findViewById(id).setTranslationY(lift);
        }
    }

    private static void setMarginTop(View view, int margin) {
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
        lp.topMargin = margin;
        view.setLayoutParams(lp);
    }

    /**
     * Méthode de cycle de vie appelée lorsque la vue est rattachée à une fenêtre active.
     * Établit la connexion avec le service de trajet.
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AccentManager.addListener(getContext(), accentListener);

        Intent intent = new Intent(getContext(), TripService.class);
        isBound = getContext().bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
    }

    /**
     * Callback déclenché à chaque mise à jour des statistiques de trajet par {@link TripService}.
     *
     * @param daily Statistiques affichées (remises à zéro par l'utilisateur).
     * @param full  Statistiques complètes de la journée (non utilisées ici).
     */
    @Override
    public void onTripUpdated(TripStats daily, TripStats full) {
        try {
            float distanceKm = daily.getDistanceMeters() / 1000f;
            int totalDriveTimeMinutes = daily.getDriveTimeMinutes();

            int minutes = totalDriveTimeMinutes % 60;
            int hours = totalDriveTimeMinutes / 60;

            // Formatage du temps de conduite en heure/minute
            String timeFormatted;
            if (hours > 0) {
                timeFormatted = String.format(Locale.FRANCE, "%dh%02d", hours, minutes);
            } else {
                timeFormatted = String.valueOf(minutes);
            }

            // Formatage de la distance selon la valeur (1 décimale sous 1 km, sans décimale au-delà).
            // Seuil à 0,95 plutôt que 1 : la somme en float de 10 × 100 m peut donner 999,99 m,
            // qui s'afficherait "1.0" au lieu de "1".
            String distanceFormatted;
            if (distanceKm > 0f && distanceKm < 0.95f) {
                // Point décimal (et non virgule), comme sur le compteur
                distanceFormatted = String.format(Locale.ROOT, "%.1f", distanceKm);
            } else {
                distanceFormatted = String.format(Locale.FRANCE, "%.0f", distanceKm);
            }

            post(() -> {
                if (txtTripDistance != null && txtTripTime != null) {
                    txtTripDistance.setText(distanceFormatted);
                    txtTripTime.setText(timeFormatted);
                    txtTripTimeUnit.setVisibility(hours > 0 ? View.GONE : View.VISIBLE);
                }
            });
        } catch (Exception e) {
            CarLog.e(TAG, "Error updating trip metrics", e);
        }
    }

    /**
     * Affiche une boîte de dialogue de confirmation pour réinitialiser l'affichage des métriques
     * de trajet (distance et temps). Les statistiques réelles de la journée ({@code full}), utilisées
     * pour la persistance en base, ne sont pas affectées par ce reset.
     */
    public void reset() {
        try {
            new UiDialog(getContext())
                    .setWidth(R.dimen.ui_confirm_width)
                    .setTitle("Effacer le trajet du jour ?")
                    .setMessage("Les kilomètres et le temps de conduite d'aujourd'hui repartent de zéro.")
                    .addButton("Annuler", UiDialog.ButtonStyle.SECONDARY, null)
                    .addButton("Effacer", UiDialog.ButtonStyle.DANGER, () -> {
                        if (tripService != null) {
                            tripService.resetDaily();
                        } else {
                            Toast.makeText(getContext(), "Service non connecté", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .show();
        } catch (Exception e) {
            CarLog.e(TAG, "Error displaying reset confirmation dialog", e);
        }
    }

    /**
     * Méthode de cycle de vie appelée lorsque la vue est détachée de sa fenêtre parent.
     * Désabonne le composant et libère la connexion au service afin d'éviter les fuites de mémoire.
     */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AccentManager.removeListener(accentListener);

        if (isBound) {
            if (tripService != null) {
                tripService.removeListener(this);
            }
            getContext().unbindService(serviceConnection);
            isBound = false;
        }
    }
}
