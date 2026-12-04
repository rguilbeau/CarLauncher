package com.rguilbeau.carlauncher.service.overlay;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;

import org.junit.Test;

/**
 * Tests de la règle qui décide d'afficher la barre clim en overlay
 * ({@link ClimOverlayService#isNotableChange}).
 */
public class ClimOverlayServiceTest {

    private static final ClimState FULL = new ClimState.Builder()
            .temperatureLeft(21.5).temperatureRight(22.0)
            .distributionLeft(ClimState.Distribution.VENTS).distributionRight(ClimState.Distribution.FEET)
            .distributionAutoLeft(false).distributionAutoRight(false)
            .fanSpeed(3).fanAuto(false)
            .airIntake(ClimState.AirIntake.AUTO).windshieldDemist(false).rearDemist(false)
            .acOn(true)
            .build();

    @Test
    public void noPreviousState_isNotAChange() {
        assertFalse(ClimOverlayService.isNotableChange(null, FULL));
        assertFalse(ClimOverlayService.isNotableChange(FULL, null));
    }

    @Test
    public void sameState_isNotAChange() {
        assertFalse(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().build()));
    }

    @Test
    public void firstValuesArriving_isNotAChange() {
        // Démarrage : 1E3 (températures, répartitions) d'abord, puis 1D0 et 227
        ClimState only1E3 = new ClimState.Builder().temperatureLeft(21.5).temperatureRight(22.0)
                .distributionLeft(ClimState.Distribution.VENTS).build();
        assertFalse(ClimOverlayService.isNotableChange(ClimState.UNKNOWN, only1E3));
        assertFalse(ClimOverlayService.isNotableChange(only1E3, FULL));
    }

    @Test
    public void valuesLost_isNotAChange() {
        assertFalse(ClimOverlayService.isNotableChange(FULL, ClimState.UNKNOWN));
    }

    @Test
    public void settingChanged_isAChange() {
        assertTrue(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().temperatureLeft(22.0).build()));
        assertTrue(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().fanSpeed(4).build()));
        assertTrue(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().fanSpeed(0).build()));
        assertTrue(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().distributionAutoRight(true).build()));
        assertTrue(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().airIntake(ClimState.AirIntake.INTERIOR).build()));
        assertTrue(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().rearDemist(true).build()));
        assertTrue(ClimOverlayService.isNotableChange(FULL, FULL.toBuilder().acOn(false).build()));
    }
}
