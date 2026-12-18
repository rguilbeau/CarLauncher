package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;

import org.junit.Test;

/**
 * Tests du décodage du niveau de carburant (trame 161). Les trames réelles viennent des captures
 * du 2026-12-04 (réservoir presque plein).
 */
public class Frame161Test {

    @Test
    public void reel_98pourcent() {
        assertEquals(98, decode("00007B62000062"));
    }

    @Test
    public void reel_97pourcent() {
        assertEquals(97, decode("00007C61000064"));
    }

    @Test
    public void valeurHorsPlage_bornee() {
        assertEquals(100, decode("000078FF000064"));
    }

    @Test
    public void encode_estLInverseDuDecodage() {
        assertEquals(0, decode(Frame161.encode(0)));
        assertEquals(75, decode(Frame161.encode(75)));
        assertEquals(100, decode(Frame161.encode(120)));
    }

    @Test
    public void trameTropCourte_ignoree() {
        VehicleData data = new VehicleData();
        new Frame161().parse("00007B", data);
        assertFalse(data.fuelLevel.get().isPresent());
    }

    private static int decode(String dataHex) {
        VehicleData data = new VehicleData();
        new Frame161().parse(dataHex, data);
        return data.fuelLevel.get().orElseThrow();
    }
}
