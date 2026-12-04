package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.FrameInfo;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;

/**
 * Décode la trame CAN 227 (bus Confort, émise par le BSI) de la Peugeot 407 : seul l'état de la
 * lunette arrière chauffante en est tiré (octet 1, bit 2), relevé pendant la séance du 2026-12-04
 * (docs/can-session.md). Le même état se retrouve dans les trames 24C et 28C (octet 4, bit 5).
 */
@FrameInfo(id = "227", vehicle = Vehicle.PEUGEOT_407)
public class Frame227 implements Frame {

    /** Octet et bit « lunette arrière chauffante ». */
    static final int REAR_DEMIST_BYTE = 1;
    static final int REAR_DEMIST_BIT = 2;

    @Override
    public void parse(String dataHex, VehicleData vehicleData) {
        if (dataHex.length() < (REAR_DEMIST_BYTE + 1) * 2) return;
        int value = Integer.parseInt(dataHex.substring(REAR_DEMIST_BYTE * 2, REAR_DEMIST_BYTE * 2 + 2), 16);

        ClimState previous = vehicleData.clim.get().orElse(ClimState.UNKNOWN);
        boolean rearDemist = (value & (1 << REAR_DEMIST_BIT)) != 0;
        if (Boolean.valueOf(rearDemist).equals(previous.rearDemist)) return;
        vehicleData.clim.set(previous.toBuilder().rearDemist(rearDemist).build());
    }
}
