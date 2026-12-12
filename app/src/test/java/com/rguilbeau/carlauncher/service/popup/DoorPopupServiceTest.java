package com.rguilbeau.carlauncher.service.popup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.DoorState;

import org.junit.Test;

/**
 * Tests de la règle d'apparition de la popup ouvrants ({@link DoorPopupService#shouldShow}) et des
 * textes de {@link DoorState}.
 */
public class DoorPopupServiceTest {

    private static final DoorState DRIVER = new DoorState(true, false, false, false, false);
    private static final DoorState TRUNK = new DoorState(false, false, false, false, true);
    private static final DoorState DRIVER_TRUNK = new DoorState(true, false, false, false, true);

    @Test
    public void premiereTrame_ouvrantOuvert_affiche() {
        assertTrue(DoorPopupService.shouldShow(null, TRUNK));
    }

    @Test
    public void premiereTrame_toutFerme_rien() {
        assertFalse(DoorPopupService.shouldShow(null, DoorState.CLOSED));
    }

    @Test
    public void nouvelleOuverture_affiche() {
        assertTrue(DoorPopupService.shouldShow(DoorState.CLOSED, DRIVER));
        assertTrue(DoorPopupService.shouldShow(TRUNK, DRIVER_TRUNK));
    }

    @Test
    public void fermeture_neReaffichePas() {
        assertFalse(DoorPopupService.shouldShow(DRIVER_TRUNK, TRUNK));
        assertFalse(DoorPopupService.shouldShow(TRUNK, DoorState.CLOSED));
    }

    @Test
    public void memeEtat_neReaffichePas() {
        assertFalse(DoorPopupService.shouldShow(TRUNK, TRUNK));
    }

    @Test
    public void echange_unSeFermeUnSOuvre_affiche() {
        assertTrue(DoorPopupService.shouldShow(TRUNK, DRIVER));
    }

    @Test
    public void textes() {
        assertEquals("Porte conducteur ouverte", DRIVER.title());
        assertNull(DRIVER.detail());
        assertEquals("Coffre ouvert", TRUNK.title());
        assertEquals("Porte arrière droite ouverte", new DoorState(false, false, false, true, false).title());
        assertEquals("2 ouvrants ouverts", DRIVER_TRUNK.title());
        assertEquals("Conducteur, coffre", DRIVER_TRUNK.detail());
        assertEquals("Tout est fermé", DoorState.CLOSED.title());
    }
}
