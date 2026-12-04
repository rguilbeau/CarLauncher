package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.FrameInfo;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;

import java.util.Locale;

/**
 * Décode la trame CAN 1D0 (bus Confort, état appliqué par le module clim, 7 octets, toutes les
 * 500 ms environ) de la Peugeot 407.
 * <p>
 * Positions relevées sur la voiture pendant la séance du 2026-12-04 (docs/can-session.md,
 * capture can_captures/20261204_seance_clim) :
 * </p>
 * <ul>
 *     <li>octet 0 : bit 7 = clim éteinte, bit 6 = impulsion du bouton lunette arrière (non
 *     utilisée : l'état de la lunette est lu dans la trame 227), bit 5 = soufflerie manuelle,
 *     bit 4 = désembuage avant, bit 1 = A/C coupée, bit 0 = vu seulement pendant le désembuage
 *     avant (non utilisé) ;</li>
 *     <li>octet 2, bits 0-3 : soufflerie, 0 à 7 = crans 1 à 8, 0xF = arrêt (sans délai : en
 *     AUTO, c'est le niveau choisi par la clim) ;</li>
 *     <li>octet 3 : répartitions conducteur (bits 4-7) et passager (bits 0-3) ;</li>
 *     <li>octet 4, bits 4-5 : flux d'air (0 = auto, 3 = air intérieur forcé, 2 = air extérieur
 *     forcé ; 1 n'apparaît que pendant le désembuage avant, traité comme auto) ;</li>
 *     <li>octets 5 et 6 : températures conducteur et passager.</li>
 * </ul>
 * <b>Températures et répartitions ne sont pas lues ici</b> : ce sont les valeurs appliquées, qui
 * arrivent environ 1,2 s après l'affichage. Elles sont lues dans la trame affichée
 * {@link Frame1E3}, sans délai. Le même codage est utilisé ici (simulateur). La lunette arrière
 * est lue dans {@link Frame227}. Ces champs sont repris de l'état précédent.
 */
@FrameInfo(id = "1D0", vehicle = Vehicle.PEUGEOT_407)
public class Frame1D0 implements Frame {

    // --- Positions des champs ---------------------------------------------------------------

    /** Octet des drapeaux d'état. */
    static final int FLAGS_BYTE = 0;
    /** Bit « clim éteinte ». */
    static final int OFF_BIT = 7;
    /** Bit « soufflerie en manuel » (0 = soufflerie automatique). */
    static final int FAN_MANUAL_BIT = 5;
    /** Bit « désembuage avant ». */
    static final int WINDSHIELD_DEMIST_BIT = 4;
    /** Bit « A/C coupée ». */
    static final int AC_OFF_BIT = 1;

    /** Soufflerie : octet et décalage du champ de 4 bits. */
    static final int FAN_BYTE = 2;
    static final int FAN_SHIFT = 0;
    /** Code de soufflerie « arrêt ». */
    static final int FAN_CODE_OFF = 0xF;

    /** Répartitions appliquées (non lues, voir {@link Frame1E3}). */
    static final int DISTRIBUTION_BYTE = 3;

    /** Flux d'air : octet et décalage du champ de 2 bits. */
    static final int AIR_INTAKE_BYTE = 4;
    static final int AIR_INTAKE_SHIFT = 4;
    static final int AIR_INTAKE_CODE_AUTO = 0;
    static final int AIR_INTAKE_CODE_EXTERIOR = 2;
    static final int AIR_INTAKE_CODE_INTERIOR = 3;

    /** Températures appliquées (non lues, voir {@link Frame1E3}). */
    static final int TEMP_LEFT_BYTE = 5;
    static final int TEMP_RIGHT_BYTE = 6;

    /** Taille de la trame (en octets). */
    static final int LENGTH = 7;

    @Override
    public void parse(String dataHex, VehicleData vehicleData) {
        // Trame plus courte que prévu (bus bruité, DLC inattendu) : on ignore plutôt que de
        // lever une exception d'index.
        if (dataHex.length() < LENGTH * 2) return;

        int[] bytes = new int[dataHex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = Integer.parseInt(dataHex.substring(i * 2, i * 2 + 2), 16);
        }

        ClimState previous = vehicleData.clim.get().orElse(ClimState.UNKNOWN);
        vehicleData.clim.set(decode(bytes, previous));
    }

    /**
     * Décode les octets de la trame. Les champs lus dans d'autres trames (températures,
     * répartitions, lunette arrière) sont repris de l'état précédent.
     *
     * @param bytes    Les octets de la trame (au moins {@link #LENGTH}).
     * @param previous L'état précédent.
     * @return Le nouvel état de la clim.
     */
    static ClimState decode(int[] bytes, ClimState previous) {
        int fanCode = field(bytes, FAN_BYTE, FAN_SHIFT, 4);
        boolean off = bit(bytes, FLAGS_BYTE, OFF_BIT) || fanCode == FAN_CODE_OFF;

        return previous.toBuilder()
                .fanSpeed(off ? 0 : Math.min(fanCode + 1, ClimState.FAN_MAX))
                .fanAuto(!bit(bytes, FLAGS_BYTE, FAN_MANUAL_BIT))
                .airIntake(decodeAirIntake(field(bytes, AIR_INTAKE_BYTE, AIR_INTAKE_SHIFT, 2)))
                .windshieldDemist(bit(bytes, FLAGS_BYTE, WINDSHIELD_DEMIST_BIT))
                .acOn(!bit(bytes, FLAGS_BYTE, AC_OFF_BIT))
                .build();
    }

    /**
     * Convertit le code de flux d'air (2 bits).
     */
    static ClimState.AirIntake decodeAirIntake(int code) {
        switch (code) {
            case AIR_INTAKE_CODE_INTERIOR: return ClimState.AirIntake.INTERIOR;
            case AIR_INTAKE_CODE_EXTERIOR: return ClimState.AirIntake.EXTERIOR;
            default: return ClimState.AirIntake.AUTO;
        }
    }

    /**
     * Encode une trame 1D0 (7 octets, en hexadécimal) selon les positions relevées. Sert au
     * simulateur et aux tests. Températures et répartitions sont données en codes (voir
     * {@link Frame1E3}).
     *
     * @param fan              Soufflerie (0 = clim éteinte, 1 à {@link ClimState#FAN_MAX}).
     * @param fanAuto          Soufflerie automatique.
     * @param airIntake        Flux d'air.
     * @param windshieldDemist Désembuage avant.
     * @param acOn             A/C en marche.
     * @param tempLeftCode     Code de température conducteur (0 à 22).
     * @param tempRightCode    Code de température passager (0 à 22).
     * @param distLeftCode     Code de répartition conducteur (0 à 8).
     * @param distRightCode    Code de répartition passager (0 à 8).
     * @return Les octets de la trame en hexadécimal.
     */
    public static String encode(int fan, boolean fanAuto, ClimState.AirIntake airIntake,
                                boolean windshieldDemist, boolean acOn,
                                int tempLeftCode, int tempRightCode, int distLeftCode, int distRightCode) {
        int[] bytes = new int[LENGTH];
        if (fan <= 0) {
            bytes[FLAGS_BYTE] |= 1 << OFF_BIT;
            bytes[FAN_BYTE] |= FAN_CODE_OFF << FAN_SHIFT;
        } else {
            bytes[FAN_BYTE] |= ((Math.min(fan, ClimState.FAN_MAX) - 1) & 0xF) << FAN_SHIFT;
        }
        if (!fanAuto) bytes[FLAGS_BYTE] |= 1 << FAN_MANUAL_BIT;
        if (windshieldDemist) bytes[FLAGS_BYTE] |= 1 << WINDSHIELD_DEMIST_BIT;
        if (!acOn) bytes[FLAGS_BYTE] |= 1 << AC_OFF_BIT;
        bytes[DISTRIBUTION_BYTE] = ((distLeftCode & 0xF) << 4) | (distRightCode & 0xF);
        int intake = airIntake == ClimState.AirIntake.INTERIOR ? AIR_INTAKE_CODE_INTERIOR
                : airIntake == ClimState.AirIntake.EXTERIOR ? AIR_INTAKE_CODE_EXTERIOR
                : AIR_INTAKE_CODE_AUTO;
        bytes[AIR_INTAKE_BYTE] |= intake << AIR_INTAKE_SHIFT;
        bytes[TEMP_LEFT_BYTE] = tempLeftCode & 0xFF;
        bytes[TEMP_RIGHT_BYTE] = tempRightCode & 0xFF;
        return toHex(bytes);
    }

    static String toHex(int[] bytes) {
        StringBuilder hex = new StringBuilder();
        for (int b : bytes) {
            hex.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
        }
        return hex.toString();
    }

    private static int field(int[] bytes, int index, int shift, int length) {
        return (bytes[index] >> shift) & ((1 << length) - 1);
    }

    private static boolean bit(int[] bytes, int index, int bit) {
        return (bytes[index] & (1 << bit)) != 0;
    }
}
