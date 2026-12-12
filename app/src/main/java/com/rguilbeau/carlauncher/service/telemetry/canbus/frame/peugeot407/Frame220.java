package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.DoorState;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.FrameInfo;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;

import java.util.Locale;

/**
 * Décode la trame CAN 220 (bus Confort, 2 octets, toutes les 500 ms environ) de la Peugeot 407 :
 * état des ouvrants, sur l'octet 0.
 * <p>
 * Positions <b>vérifiées en voiture</b> le 2026-12-12 (sniffer, ouvrant par ouvrant puis tous
 * ensemble : tout ouvert = {@code 220#F800}, tout fermé = {@code 220#0000}). Elles venaient au
 * départ du boîtier CAN Hiworld de l'autoradio (appli {@code com.qf.vehicle},
 * {@code band.peugeot.parse.wc.PeugeotDataParser#parseDoorWindow}) et de PSA-RE.
 * </p>
 * <ul>
 *     <li>bit 7 : porte conducteur, bit 6 : porte passager ;</li>
 *     <li>bit 5 : porte arrière gauche, bit 4 : porte arrière droite ;</li>
 *     <li>bit 3 : coffre.</li>
 * </ul>
 */
@FrameInfo(id = "220", vehicle = Vehicle.PEUGEOT_407)
public class Frame220 implements Frame {

    static final int DRIVER_BIT = 7;
    static final int PASSENGER_BIT = 6;
    static final int REAR_LEFT_BIT = 5;
    static final int REAR_RIGHT_BIT = 4;
    static final int TRUNK_BIT = 3;

    @Override
    public void parse(String dataHex, VehicleData vehicleData) {
        if (dataHex.length() < 2) return;
        int b = Integer.parseInt(dataHex.substring(0, 2), 16);

        vehicleData.doorsLastFrameNanos.set(System.nanoTime());
        vehicleData.doors.set(new DoorState(
                bit(b, DRIVER_BIT), bit(b, PASSENGER_BIT),
                bit(b, REAR_LEFT_BIT), bit(b, REAR_RIGHT_BIT),
                bit(b, TRUNK_BIT)));
    }

    private static boolean bit(int value, int bit) {
        return (value & (1 << bit)) != 0;
    }

    /**
     * Encode {@code state} au format de la trame (inverse de {@link #parse}), pour le simulateur.
     *
     * @return Les 2 octets de données en hexadécimal (le second à zéro).
     */
    public static String encode(DoorState state) {
        int b = (state.driver ? 1 << DRIVER_BIT : 0)
                | (state.passenger ? 1 << PASSENGER_BIT : 0)
                | (state.rearLeft ? 1 << REAR_LEFT_BIT : 0)
                | (state.rearRight ? 1 << REAR_RIGHT_BIT : 0)
                | (state.trunk ? 1 << TRUNK_BIT : 0);
        return String.format(Locale.ROOT, "%02X00", b);
    }
}
