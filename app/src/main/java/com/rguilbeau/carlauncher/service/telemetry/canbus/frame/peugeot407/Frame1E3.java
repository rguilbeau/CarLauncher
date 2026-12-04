package com.rguilbeau.carlauncher.service.telemetry.canbus.frame.peugeot407;

import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.service.telemetry.canbus.data.VehicleData;
import com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto.ClimState;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Frame;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.FrameInfo;
import com.rguilbeau.carlauncher.service.telemetry.canbus.frame.Vehicle;

/**
 * Décode la trame CAN 1E3 (bus Confort, valeurs affichées de la clim, 7 octets, toutes les 200 ms
 * environ) de la Peugeot 407 : températures et répartitions.
 * <p>
 * Ces valeurs suivent la façade sans délai, cran par cran ; la trame {@link Frame1D0} porte les
 * mêmes champs mais appliqués, environ 1,2 s plus tard (mesuré sur la capture du 2026-12-04,
 * confirmé par l'ancien projet CarCAN). Positions relevées pendant la séance
 * (docs/can-session.md) :
 * </p>
 * <ul>
 *     <li>octets 2 et 3 : températures conducteur et passager, codes 0 à 22 (voir
 *     {@link #decodeTemperature}). En butée, un drapeau s'ajoute : {@code 0x20} au minimum,
 *     {@code 0x56} (= 0x16 + 0x40) au maximum ; seuls les 5 bits du bas portent le code ;</li>
 *     <li>octets 4 et 5, bits 4-7 : répartitions conducteur et passager (voir
 *     {@link #decodeDistribution}).</li>
 * </ul>
 * Les autres champs de la trame (octet 0 : AUTO, A/C, SYNC… ; octet 6 : soufflerie) ne sont pas
 * lus ici.
 */
@FrameInfo(id = "1E3", vehicle = Vehicle.PEUGEOT_407)
public class Frame1E3 implements Frame {

    static final int TEMP_LEFT_BYTE = 2;
    static final int TEMP_RIGHT_BYTE = 3;
    /** Bits portant le code de température (les bits 5 et 6 sont des drapeaux de butée). */
    static final int TEMP_CODE_MASK = 0x1F;

    static final int DISTRIBUTION_LEFT_BYTE = 4;
    static final int DISTRIBUTION_RIGHT_BYTE = 5;
    static final int DISTRIBUTION_SHIFT = 4;

    /** Code de température « LO » (affiché MIN). */
    static final int TEMP_CODE_MIN = 0;
    /** Code de température « HI » (affiché MAX). */
    static final int TEMP_CODE_MAX = 22;
    /** Codes 6 à 16 : 18,5 °C à 23,5 °C par pas de 0,5 °C. */
    static final int TEMP_CODE_HALF_FIRST = 6;
    static final int TEMP_CODE_HALF_LAST = 16;
    static final double TEMP_HALF_FIRST_CELSIUS = 18.5;

    /** Nombre d'octets nécessaires. */
    static final int MIN_LENGTH = DISTRIBUTION_RIGHT_BYTE + 1;

    @Override
    public void parse(String dataHex, VehicleData vehicleData) {
        if (dataHex.length() < MIN_LENGTH * 2) return;

        int[] bytes = new int[MIN_LENGTH];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = Integer.parseInt(dataHex.substring(i * 2, i * 2 + 2), 16);
        }

        ClimState previous = vehicleData.clim.get().orElse(ClimState.UNKNOWN);
        ClimState next = decode(bytes, previous);
        if (!next.equals(previous)) vehicleData.clim.set(next);
    }

    /**
     * Décode températures et répartitions ; les autres champs sont repris de l'état précédent.
     */
    static ClimState decode(int[] bytes, ClimState previous) {
        int distLeft = bytes[DISTRIBUTION_LEFT_BYTE] >> DISTRIBUTION_SHIFT;
        int distRight = bytes[DISTRIBUTION_RIGHT_BYTE] >> DISTRIBUTION_SHIFT;
        return previous.toBuilder()
                .temperatureLeft(decodeTemperature(bytes[TEMP_LEFT_BYTE] & TEMP_CODE_MASK))
                .temperatureRight(decodeTemperature(bytes[TEMP_RIGHT_BYTE] & TEMP_CODE_MASK))
                .distributionLeft(decodeDistribution(distLeft))
                .distributionAutoLeft(distLeft == 0)
                .distributionRight(decodeDistribution(distRight))
                .distributionAutoRight(distRight == 0)
                .build();
    }

    /**
     * Convertit un code de température en °C (relevé sur l'écran d'origine) :
     * <ul>
     *     <li>0 = LO, 22 = HI ;</li>
     *     <li>1 à 5 = 14 à 18 °C par pas de 1 °C ;</li>
     *     <li>6 à 16 = 18,5 à 23,5 °C par pas de 0,5 °C ;</li>
     *     <li>17 à 21 = 24 à 28 °C par pas de 1 °C.</li>
     * </ul>
     *
     * @param code Le code (sans les drapeaux de butée).
     * @return La température en °C, {@link ClimState#TEMP_MIN} / {@link ClimState#TEMP_MAX} aux
     * extrêmes, ou null pour un code hors plage.
     */
    @Nullable
    static Double decodeTemperature(int code) {
        if (code == TEMP_CODE_MIN) return ClimState.TEMP_MIN;
        if (code == TEMP_CODE_MAX) return ClimState.TEMP_MAX;
        if (code >= TEMP_CODE_HALF_FIRST && code <= TEMP_CODE_HALF_LAST) {
            return TEMP_HALF_FIRST_CELSIUS + (code - TEMP_CODE_HALF_FIRST) * 0.5;
        }
        if (code > TEMP_CODE_MIN && code < TEMP_CODE_HALF_FIRST) {
            return 18.0 - (TEMP_CODE_HALF_FIRST - 1 - code);
        }
        if (code > TEMP_CODE_HALF_LAST && code < TEMP_CODE_MAX) {
            return 24.0 + (code - TEMP_CODE_HALF_LAST - 1);
        }
        return null;
    }

    /**
     * Convertit un code de répartition (4 bits, même codage des deux côtés).
     *
     * @param code Le code : 0 = auto, 1 = désembuage (pare-brise), 2 = pieds, 3 = visage,
     *             4 = pare-brise, 5 = visage + pieds, 6 = pare-brise + pieds,
     *             8 = pare-brise + visage + pieds.
     * @return La répartition, ou null en auto ou pour un code inconnu.
     */
    @Nullable
    public static ClimState.Distribution decodeDistribution(int code) {
        switch (code) {
            case 1:
            case 4: return ClimState.Distribution.WINDSHIELD;
            case 2: return ClimState.Distribution.FEET;
            case 3: return ClimState.Distribution.VENTS;
            case 5: return ClimState.Distribution.VENTS_FEET;
            case 6: return ClimState.Distribution.WINDSHIELD_FEET;
            case 8: return ClimState.Distribution.ALL;
            default: return null;
        }
    }

    /**
     * Encode une trame 1E3 (7 octets, en hexadécimal) portant températures et répartitions, les
     * autres octets à 0. Sert au simulateur et aux tests.
     *
     * @param tempLeftCode  Code de température conducteur (0 à 22, drapeaux de butée compris).
     * @param tempRightCode Code de température passager.
     * @param distLeftCode  Code de répartition conducteur (0 à 8).
     * @param distRightCode Code de répartition passager (0 à 8).
     * @return Les octets de la trame en hexadécimal.
     */
    public static String encode(int tempLeftCode, int tempRightCode, int distLeftCode, int distRightCode) {
        int[] bytes = new int[7];
        bytes[TEMP_LEFT_BYTE] = tempLeftCode & 0xFF;
        bytes[TEMP_RIGHT_BYTE] = tempRightCode & 0xFF;
        bytes[DISTRIBUTION_LEFT_BYTE] = (distLeftCode & 0xF) << DISTRIBUTION_SHIFT;
        bytes[DISTRIBUTION_RIGHT_BYTE] = (distRightCode & 0xF) << DISTRIBUTION_SHIFT;
        return Frame1D0.toHex(bytes);
    }
}
