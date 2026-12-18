package com.rguilbeau.carlauncher.service.telemetry.canbus.data;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.DoorState;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.VehicleMessage;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Snapshot observable de l'état du véhicule, alimenté en temps réel par les décodeurs
 * {@link com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame} au fil des trames CAN
 * reçues. Chaque champ peut être observé indépendamment via {@link Property#bind(Consumer)}.
 */
public class VehicleData {

    /** Régime moteur, en tours par minute (tr/min). */
    public final Property<Integer> rpm = new Property<>(0);

    /** Vitesse du véhicule, en kilomètres par heure (km/h). */
    public final Property<Integer> speed = new Property<>(0);

    /** État du contact (allumage) du véhicule : {@code true} si mis. */
    public final Property<Boolean> contactOn = new Property<>(false);

    /**
     * État du moteur : {@code true} s'il tourne, c'est-à-dire contact mis et régime supérieur à 0.
     * Mis à jour par les décodeurs des trames portant {@link #rpm} et {@link #contactOn}.
     */
    public final Property<Boolean> engineOn = new Property<>(false);

    /** Kilométrage total du véhicule, en kilomètres (résolution 0,1 km). */
    public final Property<Double> odometer = new Property<>();

    /**
     * Niveau de carburant, en % du réservoir (trame 161). Vide tant qu'aucune trame 161 n'a été
     * reçue.
     */
    public final Property<Integer> fuelLevel = new Property<>();

    /** Valeur de {@link #fuelRange} quand l'ordinateur de bord ne la fournit pas ({@code FFFF}). */
    public static final int FUEL_RANGE_UNKNOWN = -1;

    /**
     * Autonomie restante calculée par l'ordinateur de bord, en km (trame 221), ou
     * {@link #FUEL_RANGE_UNKNOWN}. Vide tant qu'aucune trame 221 n'a été reçue.
     */
    public final Property<Integer> fuelRange = new Property<>();

    /** Température extérieure */
    public final Property<Integer> outsideTemperature = new Property<>();

    /** Message d'information. Si optional est vide, aucun message d'information d'affiché */
    public final Property<VehicleMessage> vehicleMessage = new Property<>();

    /** État de la climatisation (trame 1D0). Vide tant qu'aucune trame clim n'a été reçue */
    public final Property<ClimState> clim = new Property<>();

    /** État des ouvrants (trame 220). Vide tant qu'aucune trame 220 n'a été reçue. */
    public final Property<DoorState> doors = new Property<>();

    /**
     * Instant ({@link System#nanoTime}) de la dernière trame 220 reçue, 0 si aucune. {@link #doors}
     * ne notifie que les changements : cet horodatage permet de voir que la trame n'arrive plus
     * (bus coupé) et que l'état des ouvrants est périmé.
     */
    public final AtomicLong doorsLastFrameNanos = new AtomicLong(0);
}
