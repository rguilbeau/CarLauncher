package com.rguilbeau.carlauncher.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * Calculs de la couleur d'accent : conversions HSV, texte sur l'accent, avertissements.
 */
public class AccentColorsTest {

    @Test
    public void presetsSurviveHsvRoundTrip() {
        // Les pastilles sont reconnues par égalité exacte après passage par le sélecteur HSV.
        for (AccentManager.Preset[] presets : new AccentManager.Preset[][]{AccentManager.DAY_PRESETS, AccentManager.NIGHT_PRESETS}) {
            for (AccentManager.Preset preset : presets) {
                float[] hsv = AccentColors.colorToHsv(preset.color);
                assertEquals(preset.label, AccentColors.toHex(preset.color),
                        AccentColors.toHex(AccentColors.hsvToColor(hsv[0], hsv[1], hsv[2])));
            }
        }
    }

    @Test
    public void hsvToColorPrimaries() {
        assertEquals("#FF0000", AccentColors.toHex(AccentColors.hsvToColor(0, 1, 1)));
        assertEquals("#00FF00", AccentColors.toHex(AccentColors.hsvToColor(120, 1, 1)));
        assertEquals("#0000FF", AccentColors.toHex(AccentColors.hsvToColor(240, 1, 1)));
        assertEquals("#FFFFFF", AccentColors.toHex(AccentColors.hsvToColor(42, 0, 1)));
        assertEquals("#000000", AccentColors.toHex(AccentColors.hsvToColor(42, 1, 0)));
    }

    @Test
    public void presetsKeepDarkTextAndNoWarning() {
        for (AccentManager.Preset preset : AccentManager.DAY_PRESETS) {
            assertEquals(preset.label, AccentColors.TEXT_DARK, AccentColors.onAccent(preset.color));
            assertNull(preset.label, AccentColors.warning(preset.color, false));
        }
        for (AccentManager.Preset preset : AccentManager.NIGHT_PRESETS) {
            assertEquals(preset.label, AccentColors.TEXT_DARK, AccentColors.onAccent(preset.color));
            assertNull(preset.label, AccentColors.warning(preset.color, true));
        }
    }

    @Test
    public void darkAccentGetsLightTextAndWarning() {
        int navy = 0xFF1A2A5C;
        assertEquals(AccentColors.TEXT_LIGHT, AccentColors.onAccent(navy));
        assertEquals(AccentColors.Warning.TOO_DARK, AccentColors.warning(navy, false));
    }

    @Test
    public void brightAccentWarnsAtNightOnly() {
        int mint = 0xFF5EEAD4;
        assertEquals(AccentColors.Warning.GLARE, AccentColors.warning(mint, true));
        assertNull(AccentColors.warning(mint, false));
    }
}
