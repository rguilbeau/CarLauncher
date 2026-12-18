package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.FrameInfo;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;

import java.util.Locale;

/**
 * Décode la trame CAN 161 (bus Confort) de la Peugeot 407 : seul le niveau de carburant est lu,
 * en % du réservoir, sur l'octet 3.
 * <p>
 * Autres champs, non lus : octet 2 température d'huile (+ 40 °C), octet 6 inconnu. Captures du
 * 2026-12-04, réservoir presque plein : {@code 00007B62000062} (98 %), puis {@code 61} (97 %)
 * après une heure de ralenti. L'octet vaut 98 pour un réservoir d'environ 66 L : ce ne sont donc
 * pas des litres. Position et unité non encore vérifiées sur toute la plage.
 * </p>
 */
@FrameInfo(id = "161", vehicle = Vehicle.PEUGEOT_407)
public class Frame161 implements Frame {

    @Override
    public void parse(String dataHex, VehicleData vehicleData) {
        // Trame plus courte que prévu (bus bruité, DLC inattendu) : on ignore.
        if (dataHex.length() < 8) return;

        int level = Integer.parseInt(dataHex.substring(6, 8), 16);
        vehicleData.fuelLevel.set(Math.min(level, 100));
    }

    /**
     * Encode une trame 161 (inverse de {@link #parse}) pour le simulateur : seul le niveau est
     * renseigné, la température d'huile est fixée à 80 °C comme moteur chaud.
     *
     * @param levelPercent Niveau de carburant en %, borné entre 0 et 100.
     * @return Les 7 octets de la trame, en hexadécimal majuscule.
     */
    public static String encode(int levelPercent) {
        int level = Math.max(0, Math.min(100, levelPercent));
        return String.format(Locale.ROOT, "000078%02X000064", level);
    }
}
