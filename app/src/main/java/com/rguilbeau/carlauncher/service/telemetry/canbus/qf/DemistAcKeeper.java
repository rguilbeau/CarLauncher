package com.rguilbeau.carlauncher.service.telemetry.canbus.qf;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;

import java.util.function.Consumer;

/**
 * Rallume l'A/C quand le désembuage avant s'allume alors qu'elle était coupée.
 * <p>
 * Le boîtier CAN de l'autoradio QF (mode « Remove ») impose l'état A/C choisi en dernier dans
 * l'appli QF ou CarLauncher (trame 1ED). Le désembuage avant force l'A/C ; si elle était coupée,
 * le boîtier la recoupe en ~400 ms et la clim sort aussitôt du désembuage (constaté en voiture le
 * 2026-12-04, docs/can-session.md). Avec l'A/C allumée, le désembuage tient : on l'allume donc via
 * {@link QfClimCommand} à l'entrée en désembuage. L'A/C reste allumée à la sortie du désembuage.
 * </p>
 * <p>
 * Observateur de {@code VehicleData.clim}, appelé sur le thread de lecture du bus CAN. Pure logique
 * (sans Android) : l'action et sa journalisation sont fournies par {@code TelemetryService}.
 * </p>
 */
public class DemistAcKeeper implements Consumer<ClimState> {

    private final Runnable turnAcOn;

    /** Désembuage avant à l'état précédent (null = inconnu). */
    private Boolean lastDemist;
    /** État de l'A/C hors désembuage, clim allumée (null = inconnu). */
    private Boolean acOutsideDemist;

    /**
     * @param turnAcOn Action qui allume l'A/C (en voiture : {@link QfClimCommand#setAcOn}).
     */
    public DemistAcKeeper(Runnable turnAcOn) {
        this.turnAcOn = turnAcOn;
    }

    @Override
    public synchronized void accept(ClimState state) {
        Boolean demist = state.windshieldDemist;
        if (demist == null) return;

        if (demist && Boolean.FALSE.equals(lastDemist) && Boolean.FALSE.equals(acOutsideDemist)) {
            acOutsideDemist = true; // une seule demande par entrée en désembuage
            turnAcOn.run();
        } else if (!demist && !state.isOff() && state.acOn != null) {
            // En désembuage, 1D0 montre l'A/C forcée : seul l'état hors désembuage reflète le
            // choix gardé par le boîtier.
            acOutsideDemist = state.acOn;
        }
        lastDemist = demist;
    }
}
