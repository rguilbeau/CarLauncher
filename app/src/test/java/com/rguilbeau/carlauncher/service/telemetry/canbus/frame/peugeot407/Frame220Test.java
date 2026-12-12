package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.DoorState;

import org.junit.Test;

/**
 * Tests du décodage de la trame ouvrants 220. Seule la trame « tout fermé » est réelle (captures du
 * 2026-12-04) ; les positions des bits restent à vérifier en voiture (voir {@link Frame220}).
 */
public class Frame220Test {

    @Test
    public void reel_toutFerme() {
        DoorState s = decode("0000");
        assertEquals(DoorState.CLOSED, s);
        assertFalse(s.anyOpen());
    }

    @Test
    public void bits_ouvrants() {
        assertEquals(new DoorState(true, false, false, false, false), decode("8000"));
        assertEquals(new DoorState(false, true, false, false, false), decode("4000"));
        assertEquals(new DoorState(false, false, true, false, false), decode("2000"));
        assertEquals(new DoorState(false, false, false, true, false), decode("1000"));
        assertEquals(new DoorState(false, false, false, false, true), decode("0800"));
    }

    @Test
    public void reel_toutOuvert() {
        assertEquals(new DoorState(true, true, true, true, true), decode("F800"));
    }

    @Test
    public void bitsInconnus_ignores() {
        assertEquals(DoorState.CLOSED, decode("0700"));
    }

    @Test
    public void encode_estLInverseDuDecodage() {
        DoorState s = new DoorState(true, false, true, false, true);
        assertEquals(s, decode(Frame220.encode(s)));
        assertEquals("0000", Frame220.encode(DoorState.CLOSED));
    }

    @Test
    public void trameTropCourte_ignoree() {
        VehicleData data = new VehicleData();
        new Frame220().parse("", data);
        assertNull(data.doors.get().orElse(null));
        assertEquals(0, data.doorsLastFrameNanos.get());
    }

    @Test
    public void horodatage_misAJourAChaqueTrame() {
        VehicleData data = new VehicleData();
        new Frame220().parse("0000", data);
        assertTrue(data.doorsLastFrameNanos.get() != 0);
    }

    private static DoorState decode(String hex) {
        VehicleData data = new VehicleData();
        new Frame220().parse(hex, data);
        return data.doors.get().orElseThrow(AssertionError::new);
    }
}
