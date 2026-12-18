package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;

import org.junit.Test;

/**
 * Tests du décodage de l'autonomie (trame 221). La trame réelle vient des captures du 2026-12-04
 * (à l'arrêt, réservoir presque plein).
 */
public class Frame221Test {

    @Test
    public void reel_580km() {
        assertEquals(580, decode("00FFFF0244FFFF"));
    }

    @Test
    public void ffff_inconnue() {
        assertEquals(VehicleData.FUEL_RANGE_UNKNOWN, decode("00FFFFFFFFFFFF"));
    }

    @Test
    public void autresChamps_ignores() {
        assertEquals(42, decode("A1012C002A0010"));
    }

    @Test
    public void encode_estLInverseDuDecodage() {
        assertEquals("00FFFF0244FFFF", Frame221.encode(580));
        assertEquals(0, decode(Frame221.encode(0)));
        assertEquals(VehicleData.FUEL_RANGE_UNKNOWN, decode(Frame221.encode(VehicleData.FUEL_RANGE_UNKNOWN)));
    }

    @Test
    public void trameTropCourte_ignoree() {
        VehicleData data = new VehicleData();
        new Frame221().parse("00FFFF02", data);
        assertFalse(data.fuelRange.get().isPresent());
    }

    private static int decode(String dataHex) {
        VehicleData data = new VehicleData();
        new Frame221().parse(dataHex, data);
        return data.fuelRange.get().orElseThrow();
    }
}
