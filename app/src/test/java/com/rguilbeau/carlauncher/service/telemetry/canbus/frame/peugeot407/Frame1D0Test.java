package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;

import org.junit.Test;

/**
 * Tests du décodage de la trame clim 1D0 (état appliqué), sur des trames réelles relevées pendant
 * la séance du 2026-12-04 (docs/can-session.md), avec ce qu'affichait l'écran d'origine.
 */
public class Frame1D0Test {

    /** Repos : soufflerie manuelle cran 2, A/C coupée. */
    @Test
    public void reel_repos() {
        ClimState s = decode("22000100000A0D");
        assertEquals(Integer.valueOf(2), s.fanSpeed);
        assertFalse(s.fanAuto);
        assertEquals(ClimState.AirIntake.AUTO, s.airIntake);
        assertFalse(s.windshieldDemist);
        assertFalse(s.acOn);
        assertFalse(s.isOff());
    }

    /** Clim éteinte (soufflerie OFF). */
    @Test
    public void reel_climEteinte() {
        ClimState s = decode("A2000F00000B0B");
        assertTrue(s.isOff());
        assertEquals(Integer.valueOf(0), s.fanSpeed);
    }

    /** Soufflerie au maximum (8 crans). */
    @Test
    public void reel_soufflerieMax() {
        assertEquals(Integer.valueOf(ClimState.FAN_MAX), decode("22000700000B0B").fanSpeed);
    }

    /** AUTO avec A/C : soufflerie automatique, niveau choisi par la clim. */
    @Test
    public void reel_auto() {
        ClimState s = decode("00000700000B0B");
        assertTrue(s.fanAuto);
        assertEquals(Integer.valueOf(8), s.fanSpeed);
        assertTrue(s.acOn);
    }

    @Test
    public void reel_fluxAir() {
        assertEquals(ClimState.AirIntake.INTERIOR, decode("00000230300B0B").airIntake);
        assertEquals(ClimState.AirIntake.EXTERIOR, decode("00000230200B0B").airIntake);
        assertEquals(ClimState.AirIntake.AUTO, decode("00000230000B0B").airIntake);
    }

    /** Désembuage avant : rallume la clim. */
    @Test
    public void reel_desembuageAvant() {
        ClimState s = decode("11000011100B0B");
        assertTrue(s.windshieldDemist);
        assertFalse(s.isOff());
        assertEquals(ClimState.AirIntake.AUTO, s.airIntake);
    }

    /** Températures et répartitions sont lues dans 1E3 : 1D0 (en retard) ne les touche pas. */
    @Test
    public void decode_gardeTemperaturesRepartitionsEtLunette() {
        ClimState previous = new ClimState.Builder()
                .temperatureLeft(19.0).temperatureRight(22.0)
                .distributionLeft(ClimState.Distribution.FEET).distributionAutoLeft(false)
                .rearDemist(true).build();
        ClimState s = decode("22000130000A0D", previous);

        assertEquals(19.0, s.temperatureLeft, 0);
        assertEquals(22.0, s.temperatureRight, 0);
        assertEquals(ClimState.Distribution.FEET, s.distributionLeft);
        assertTrue(s.rearDemist);
    }

    @Test
    public void encode_matchesRealFrames() {
        assertEquals("22000100000A0D", Frame1D0.encode(2, false, ClimState.AirIntake.AUTO,
                false, false, 0x0A, 0x0D, 0, 0));
        assertEquals("00000230300B0B", Frame1D0.encode(3, true, ClimState.AirIntake.INTERIOR,
                false, true, 0x0B, 0x0B, 3, 0));
    }

    @Test
    public void frame227_lunette() {
        VehicleData data = new VehicleData();
        new Frame227().parse("00040000", data);
        assertTrue(data.clim.get().get().rearDemist);
        new Frame227().parse("00000000", data);
        assertFalse(data.clim.get().get().rearDemist);

        // 1D0 ne perd pas ce que 227 a posé
        new Frame227().parse("00040000", data);
        new Frame1D0().parse("22000100000A0D", data);
        assertTrue(data.clim.get().get().rearDemist);
    }

    private static ClimState decode(String hex) {
        return decode(hex, ClimState.UNKNOWN);
    }

    private static ClimState decode(String hex, ClimState previous) {
        return Frame1D0.decode(toBytes(hex), previous);
    }

    static int[] toBytes(String hex) {
        int[] bytes = new int[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }
}
