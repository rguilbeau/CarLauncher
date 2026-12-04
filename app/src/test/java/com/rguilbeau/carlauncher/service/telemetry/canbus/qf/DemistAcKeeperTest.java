package com.rguilbeau.carlauncher.service.telemetry.canbus.qf;

import static org.junit.Assert.assertEquals;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407.Frame1D0;

import org.junit.Test;

/**
 * Tests de {@link DemistAcKeeper} sur les trames 1D0 réelles de la séance du 2026-12-04 après-midi.
 */
public class DemistAcKeeperTest {

    /** AUTO, A/C coupée. */
    private static final String AC_OFF = "02000000000B0B";
    /** AUTO, A/C allumée. */
    private static final String AC_ON = "00000000000B0B";
    /** Désembuage avant (A/C forcée). */
    private static final String DEMIST = "11000011100B0B";
    /** Clim éteinte. */
    private static final String CLIM_OFF = "A2000F00000B0B";

    private int requests;
    private final DemistAcKeeper keeper = new DemistAcKeeper(() -> requests++);

    @Test
    public void desembuage_avecAcCoupee_rallumeAc() {
        feed(AC_OFF, DEMIST, DEMIST);
        assertEquals(1, requests);
    }

    @Test
    public void desembuage_avecAcAllumee_neFaitRien() {
        feed(AC_ON, DEMIST, AC_ON);
        assertEquals(0, requests);
    }

    /** Le boîtier a recoupé avant que la commande passe : nouvel appui, nouvelle demande. */
    @Test
    public void desembuageRetombe_nouvelAppui_redemande() {
        feed(AC_OFF, DEMIST, AC_OFF, DEMIST);
        assertEquals(2, requests);
    }

    /** Clim éteinte : c'est l'état A/C d'avant l'extinction qui compte. */
    @Test
    public void depuisClimEteinte_gardeEtatAvantExtinction() {
        feed(AC_ON, CLIM_OFF, DEMIST);
        assertEquals(0, requests);
        feed(AC_OFF, CLIM_OFF, DEMIST);
        assertEquals(1, requests);
    }

    /** Démarrage de l'appli en plein désembuage : état A/C inconnu, rien n'est envoyé. */
    @Test
    public void demarrageEnDesembuage_neFaitRien() {
        feed(DEMIST, AC_OFF);
        assertEquals(0, requests);
    }

    /** Fait passer les trames par le décodeur et la propriété observée, comme en voiture. */
    private void feed(String... frames) {
        VehicleData data = new VehicleData();
        data.clim.bind(keeper);
        for (String frame : frames) {
            new Frame1D0().parse(frame, data);
        }
    }
}
