package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;

import org.junit.Test;

/**
 * Tests du décodage de la trame clim 1E3 (températures et répartitions affichées), sur des trames
 * réelles relevées pendant la séance du 2026-12-04, avec ce qu'affichait l'écran d'origine.
 */
public class Frame1E3Test {

    @Test
    public void temperature_extremes() {
        assertEquals(ClimState.TEMP_MIN, Frame1E3.decodeTemperature(0x00), 0);
        assertEquals(ClimState.TEMP_MAX, Frame1E3.decodeTemperature(0x16), 0);
    }

    @Test
    public void temperature_relevesSurEcranOrigine() {
        assertEquals(14.0, Frame1E3.decodeTemperature(0x01), 0);
        assertEquals(15.0, Frame1E3.decodeTemperature(0x02), 0);
        assertEquals(18.0, Frame1E3.decodeTemperature(0x05), 0);
        assertEquals(18.5, Frame1E3.decodeTemperature(0x06), 0);
        assertEquals(20.0, Frame1E3.decodeTemperature(0x09), 0);
        assertEquals(20.5, Frame1E3.decodeTemperature(0x0A), 0);
        assertEquals(21.0, Frame1E3.decodeTemperature(0x0B), 0);
        assertEquals(22.0, Frame1E3.decodeTemperature(0x0D), 0);
        assertEquals(23.5, Frame1E3.decodeTemperature(0x10), 0);
        assertEquals(24.0, Frame1E3.decodeTemperature(0x11), 0);
        assertEquals(25.0, Frame1E3.decodeTemperature(0x12), 0);
        assertEquals(28.0, Frame1E3.decodeTemperature(0x15), 0);
    }

    @Test
    public void temperature_outOfRange() {
        assertNull(Frame1E3.decodeTemperature(23));
        assertNull(Frame1E3.decodeTemperature(31));
    }

    @Test
    public void distribution_codes() {
        assertNull(Frame1E3.decodeDistribution(0x0));
        assertEquals(ClimState.Distribution.WINDSHIELD, Frame1E3.decodeDistribution(0x1));
        assertEquals(ClimState.Distribution.FEET, Frame1E3.decodeDistribution(0x2));
        assertEquals(ClimState.Distribution.VENTS, Frame1E3.decodeDistribution(0x3));
        assertEquals(ClimState.Distribution.WINDSHIELD, Frame1E3.decodeDistribution(0x4));
        assertEquals(ClimState.Distribution.VENTS_FEET, Frame1E3.decodeDistribution(0x5));
        assertEquals(ClimState.Distribution.WINDSHIELD_FEET, Frame1E3.decodeDistribution(0x6));
        assertEquals(ClimState.Distribution.ALL, Frame1E3.decodeDistribution(0x8));
        assertNull(Frame1E3.decodeDistribution(0x7));
    }

    /** Repos : 20.5 / 22.0, répartitions auto. */
    @Test
    public void reel_repos() {
        ClimState s = decode("51300A0D000001");
        assertEquals(20.5, s.temperatureLeft, 0);
        assertEquals(22.0, s.temperatureRight, 0);
        assertTrue(s.distributionAutoLeft);
        assertTrue(s.distributionAutoRight);
        assertNull(s.distributionLeft);
    }

    /** Répartitions : conducteur visage, puis passager pare-brise + visage + pieds. */
    @Test
    public void reel_repartitions() {
        ClimState s = decode("51300B0B300001");
        assertEquals(ClimState.Distribution.VENTS, s.distributionLeft);
        assertFalse(s.distributionAutoLeft);
        assertTrue(s.distributionAutoRight);

        s = decode("51300B0B008001");
        assertTrue(s.distributionAutoLeft);
        assertEquals(ClimState.Distribution.ALL, s.distributionRight);
        assertFalse(s.distributionAutoRight);
    }

    /** Désembuage avant : répartitions au code 1 (pare-brise). */
    @Test
    public void reel_desembuageAvant() {
        ClimState s = decode("15B00B0B101000");
        assertEquals(ClimState.Distribution.WINDSHIELD, s.distributionLeft);
        assertEquals(ClimState.Distribution.WINDSHIELD, s.distributionRight);
    }

    /** Butées : 0x20 au minimum, 0x56 au maximum (drapeau ajouté au code). */
    @Test
    public void reel_butees() {
        assertEquals(ClimState.TEMP_MIN, decode("1130200D000001").temperatureLeft, 0);
        assertEquals(ClimState.TEMP_MIN, decode("11300B20000001").temperatureRight, 0);
        assertEquals(ClimState.TEMP_MAX, decode("51300B56000001").temperatureRight, 0);
    }

    /** 1E3 ne touche pas les champs lus dans 1D0 ou 227. */
    @Test
    public void decode_gardeLesAutresChamps() {
        ClimState previous = new ClimState.Builder().fanSpeed(4).acOn(true).rearDemist(true).build();
        ClimState s = Frame1E3.decode(Frame1D0Test.toBytes("51300A0D000001"), previous);
        assertEquals(Integer.valueOf(4), s.fanSpeed);
        assertTrue(s.acOn);
        assertTrue(s.rearDemist);
    }

    @Test
    public void encodeThenParse() {
        VehicleData data = new VehicleData();
        new Frame1E3().parse(Frame1E3.encode(12, 22, 6, 0), data);
        ClimState s = data.clim.get().get();
        assertEquals(21.5, s.temperatureLeft, 0);
        assertEquals(ClimState.TEMP_MAX, s.temperatureRight, 0);
        assertEquals(ClimState.Distribution.WINDSHIELD_FEET, s.distributionLeft);
        assertTrue(s.distributionAutoRight);
    }

    private static ClimState decode(String hex) {
        return Frame1E3.decode(Frame1D0Test.toBytes(hex), ClimState.UNKNOWN);
    }
}
