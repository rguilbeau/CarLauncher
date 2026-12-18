package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.FrameInfo;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;

import java.util.Locale;

/**
 * Décode la trame CAN 221 (bus Confort) de la Peugeot 407, valeurs instantanées de l'ordinateur
 * de bord : seule l'autonomie est lue, en km, sur les octets 3 et 4 (big-endian). {@code FFFF}
 * signifie « non disponible » et donne {@link VehicleData#FUEL_RANGE_UNKNOWN}.
 * <p>
 * Autres champs, non lus : octet 0 drapeaux, octets 1–2 consommation instantanée, octets 5–6
 * distance restante jusqu'à la destination ({@code FFFF} à l'arrêt). Capture du 2026-12-04, à
 * l'arrêt, réservoir presque plein : {@code 00FFFF0244FFFF}, soit 580 km.
 * </p>
 */
@FrameInfo(id = "221", vehicle = Vehicle.PEUGEOT_407)
public class Frame221 implements Frame {

    /** Valeur transmise quand l'autonomie n'est pas disponible. */
    private static final int NOT_AVAILABLE = 0xFFFF;

    @Override
    public void parse(String dataHex, VehicleData vehicleData) {
        // Trame plus courte que prévu (bus bruité, DLC inattendu) : on ignore.
        if (dataHex.length() < 10) return;

        int range = Integer.parseInt(dataHex.substring(6, 10), 16);
        vehicleData.fuelRange.set(range == NOT_AVAILABLE ? VehicleData.FUEL_RANGE_UNKNOWN : range);
    }

    /**
     * Encode une trame 221 (inverse de {@link #parse}) pour le simulateur : seule l'autonomie est
     * renseignée, les autres champs valent « non disponible » comme à l'arrêt.
     *
     * @param rangeKm Autonomie en km, ou {@link VehicleData#FUEL_RANGE_UNKNOWN}.
     * @return Les 7 octets de la trame, en hexadécimal majuscule.
     */
    public static String encode(int rangeKm) {
        int raw = rangeKm < 0 ? NOT_AVAILABLE : Math.min(rangeKm, NOT_AVAILABLE - 1);
        return String.format(Locale.ROOT, "00FFFF%04XFFFF", raw);
    }
}
