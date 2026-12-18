package com.rguilbeau.carlauncher.component;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.AttributeSet;

import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.service.telemetry.TelemetryService;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.function.Consumer;

/**
 * Composant d'interface utilisateur autonome héritant de {@link FrameLayout}.
 * <p>
 * Ce composant affiche la vitesse instantanée du véhicule en km/h au centre d'un arc de régime
 * moteur (RPM) teinté de la couleur d'accent, et l'autonomie restante dans l'ouverture en bas de
 * l'arc.
 * Il s'abonne de manière autonome au {@link TelemetryService} pour lire les
 * trames CANbus en temps réel lorsque la vue est affichée.
 * </p>
 *
 * @author rguilbeau
 * @version 3.0 (CANbus)
 */
public class CardSpeed extends FrameLayout {

    /**
     * Tag d'identification utilisé pour les journaux d'erreurs et de débogage (Logcat).
     */
    private static final String TAG = "CardSpeed";

    /**
     * Composant visuel affichant la vitesse instantanée du véhicule en km/h.
     */
    private final TextView txtSpeed;

    /**
     * Arc affichant visuellement le régime moteur (RPM).
     */
    private final RpmArcView rpmArc;

    /**
     * Autonomie restante en km (« -- » tant qu'elle est inconnue).
     */
    private final TextView txtFuelRange;

    /**
     * Instance stable de l'observateur d'accent, conservée pour pouvoir se désabonner.
     */
    private final AccentManager.AccentListener accentListener;

    /**
     * Référence vers le service de télémétrie de la voiture.
     */
    private TelemetryService telemetryService;

    /**
     * Indicateur d'état précisant si la vue est actuellement connectée (bind) au service de télémétrie.
     */
    private boolean isBound = false;

    /**
     * Instances stables des observateurs, conservées pour pouvoir se désabonner via
     * {@link com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property#unbind} (une
     * référence de méthode réévaluée à chaque appel ne le permettrait pas, voir sa doc).
     */
    private final Consumer<Integer> speedObserver = this::onSpeedChanged;
    private final Consumer<Integer> rpmObserver = this::onRpmChanged;
    private final Consumer<Integer> fuelRangeObserver = this::onFuelRangeChanged;

    /**
     * Gestionnaire de connexion entre la vue et le service de télémétrie.
     */
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        /**
         * Récupère l'instance du service de télémétrie et s'y abonne.
         */
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            TelemetryService.LocalBinder binder = (TelemetryService.LocalBinder) service;
            telemetryService = binder.getService();
            telemetryService.getData().speed.bind(speedObserver);
            telemetryService.getData().rpm.bind(rpmObserver);
            telemetryService.getData().fuelRange.bind(fuelRangeObserver);
            isBound = true;
            CarLog.d(TAG, "Connected to TelemetryService");
        }

        /**
         * Oublie la référence au service de télémétrie devenue invalide.
         */
        @Override
        public void onServiceDisconnected(ComponentName name) {
            isBound = false;
            telemetryService = null;
            CarLog.d(TAG, "Disconnected from TelemetryService");
        }
    };

    /**
     * Constructeur utilisé lors de l'instanciation de la vue depuis un fichier de layout XML.
     * Inflate le layout interne et relie les composants graphiques.
     *
     * @param context Le contexte Android associé à l'environnement d'exécution.
     * @param attrs   Ensemble d'attributs XML passés au composant lors de son gonflage.
     */
    public CardSpeed(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        LayoutInflater.from(context).inflate(R.layout.card_speed, this, true);

        txtSpeed = findViewById(R.id.txtSpeed);
        rpmArc = findViewById(R.id.rpmArc);
        txtFuelRange = findViewById(R.id.txtFuelRange);
        showFuelRange(VehicleData.FUEL_RANGE_UNKNOWN);
        accentListener = rpmArc::setAccentColor;
    }

    /**
     * Mode compact de l'accueil en guidage (docs/maquette/AccueilGuidage.dc.html) : sans le titre
     * « Vitesse », arc de 164 au lieu de 204, vitesse en 44 au lieu de 48, autonomie en plus petit.
     */
    public void setCompact(boolean compact) {
        findViewById(R.id.txtSpeedLabel).setVisibility(compact ? View.GONE : View.VISIBLE);
        View arc = findViewById(R.id.layoutSpeedArc);
        ViewGroup.LayoutParams lp = arc.getLayoutParams();
        lp.width = lp.height = getResources().getDimensionPixelSize(
                compact ? R.dimen.ui_rpm_arc_size_compact : R.dimen.ui_rpm_arc_size);
        arc.setLayoutParams(lp);
        txtSpeed.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(
                compact ? R.dimen.ui_text_speed_compact : R.dimen.ui_text_speed));

        View range = findViewById(R.id.layoutFuelRange);
        MarginLayoutParams rangeLp = (MarginLayoutParams) range.getLayoutParams();
        rangeLp.bottomMargin = getResources().getDimensionPixelSize(compact
                ? R.dimen.ui_fuel_range_margin_bottom_compact : R.dimen.ui_fuel_range_margin_bottom);
        range.setLayoutParams(rangeLp);
        View icon = findViewById(R.id.imgFuel);
        ViewGroup.LayoutParams iconLp = icon.getLayoutParams();
        iconLp.width = iconLp.height = getResources().getDimensionPixelSize(
                compact ? R.dimen.ui_fuel_icon_compact : R.dimen.ui_fuel_icon);
        icon.setLayoutParams(iconLp);
        txtFuelRange.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(
                compact ? R.dimen.ui_text_fuel_range_compact : R.dimen.ui_text_fuel_range));
        this.<TextView>findViewById(R.id.txtFuelRangeUnit).setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(compact
                        ? R.dimen.ui_text_fuel_range_unit_compact : R.dimen.ui_text_fuel_range_unit));
    }

    /**
     * Méthode de cycle de vie appelée lorsque la vue est rattachée à une fenêtre active.
     * Se connecte au service de télémétrie pour écouter les trames en temps réel.
     */
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AccentManager.addListener(getContext(), accentListener);
        try {
            Intent intent = new Intent(getContext(), TelemetryService.class);
            getContext().bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
        } catch (Exception e) {
            CarLog.e(TAG, "Error binding to TelemetryService", e);
        }
    }

    /**
     * Méthode de cycle de vie appelée lorsque la vue est détachée de sa fenêtre parent.
     * Se désabonne du service pour éviter les fuites de mémoire.
     */
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AccentManager.removeListener(accentListener);

        if (isInEditMode()) return;

        try {
            if (isBound) {
                if (telemetryService != null) {
                    telemetryService.getData().speed.unbind(speedObserver);
                    telemetryService.getData().rpm.unbind(rpmObserver);
                    telemetryService.getData().fuelRange.unbind(fuelRangeObserver);
                }
                getContext().unbindService(serviceConnection);
                isBound = false;
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error disconnecting telemetry service", e);
        }
    }

    /**
     * Reçoit la nouvelle vitesse et met à jour l'affichage sur le thread principal (voir la doc de
     * {@link com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property} pour le thread
     * d'appel de cet observateur).
     *
     * @param speed La vitesse instantanée du véhicule en km/h.
     */
    private void onSpeedChanged(Integer speed) {
        post(() -> {
            if (txtSpeed != null) {
                txtSpeed.setText(String.valueOf(speed));
            }
        });
    }

    /**
     * Reçoit le nouveau régime moteur et met à jour l'affichage sur le thread principal (voir la
     * doc de {@link com.rguilbeau.carlauncher.service.telemetry.canbus.data.Property} pour le
     * thread d'appel de cet observateur).
     *
     * @param rpm Le régime moteur en tr/min.
     */
    private void onRpmChanged(Integer rpm) {
        post(() -> rpmArc.setRpm(rpm));
    }

    /**
     * Reçoit la nouvelle autonomie et met à jour l'affichage sur le thread principal (même règle
     * de thread que {@link #onSpeedChanged}).
     *
     * @param rangeKm L'autonomie en km, ou {@link VehicleData#FUEL_RANGE_UNKNOWN}.
     */
    private void onFuelRangeChanged(Integer rangeKm) {
        post(() -> showFuelRange(rangeKm));
    }

    /**
     * Affiche l'autonomie, ou « -- » si elle est inconnue, et la décrit pour TalkBack.
     *
     * @param rangeKm L'autonomie en km, ou {@link VehicleData#FUEL_RANGE_UNKNOWN}.
     */
    private void showFuelRange(int rangeKm) {
        boolean known = rangeKm != VehicleData.FUEL_RANGE_UNKNOWN;
        txtFuelRange.setText(known ? String.valueOf(rangeKm) : "--");
        findViewById(R.id.layoutFuelRange).setContentDescription(
                known ? "Autonomie : " + rangeKm + " km" : "Autonomie inconnue");
    }
}
