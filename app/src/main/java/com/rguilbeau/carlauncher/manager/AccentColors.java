package com.rguilbeau.carlauncher.manager;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Calculs de couleur de la couleur d'accent : conversions HSV, contraste (WCAG), couleur du texte
 * posé sur l'accent et avertissement de lisibilité (docs/maquette/CouleurAccent.dc.html).
 * <p>
 * Purement arithmétique (aucune classe Android) pour être testable en test unitaire JVM.
 * </p>
 */
public final class AccentColors {

    /**
     * Texte sombre posé sur l'accent (ui_text_on_accent).
     */
    @ColorInt
    public static final int TEXT_DARK = 0xFF0B0D10;

    /**
     * Texte clair, utilisé sur un accent trop sombre pour le texte sombre (ui_text_primary).
     */
    @ColorInt
    public static final int TEXT_LIGHT = 0xFFF2F4F7;

    /**
     * Fond des pastilles d'icône (ui_surface) : l'accent doit y rester visible.
     */
    @ColorInt
    private static final int ICON_BACKGROUND = 0xFF1B1F26;

    /**
     * Avertissement de lisibilité d'une couleur d'accent.
     */
    public enum Warning {
        /** Icônes et textes en accent peu visibles sur les fonds sombres. */
        TOO_DARK("Trop sombre : les icônes se voient mal"),
        /** Couleur très lumineuse pour la nuit. */
        GLARE("Très lumineuse : éblouissante la nuit"),
        /** Couleur un peu sombre pour le plein soleil. */
        DIM_IN_SUN("Un peu sombre en plein soleil");

        public final String message;

        Warning(String message) {
            this.message = message;
        }
    }

    private AccentColors() {
    }

    /**
     * @return La luminance relative (0 à 1) de la couleur, selon WCAG 2.
     */
    public static double luminance(@ColorInt int color) {
        return 0.2126 * channel((color >> 16) & 0xFF)
                + 0.7152 * channel((color >> 8) & 0xFF)
                + 0.0722 * channel(color & 0xFF);
    }

    /**
     * @return Le rapport de contraste (1 à 21) entre deux couleurs.
     */
    public static double contrast(@ColorInt int a, @ColorInt int b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /**
     * @return La couleur du texte et des icônes posés sur l'accent : sombre si le contraste
     * suffit (4,5:1), sinon claire.
     */
    @ColorInt
    public static int onAccent(@ColorInt int accent) {
        return contrast(accent, TEXT_DARK) >= 4.5 ? TEXT_DARK : TEXT_LIGHT;
    }

    /**
     * @param night true pour la couleur du mode Nuit.
     * @return L'avertissement à afficher sous le sélecteur, ou null si la couleur est bien lisible.
     */
    @Nullable
    public static Warning warning(@ColorInt int accent, boolean night) {
        if (contrast(accent, ICON_BACKGROUND) < 3) return Warning.TOO_DARK;
        double luminance = luminance(accent);
        if (night && luminance > 0.5) return Warning.GLARE;
        if (!night && luminance < 0.18) return Warning.DIM_IN_SUN;
        return null;
    }

    /**
     * @param hue        Teinte, de 0 à 360.
     * @param saturation Saturation, de 0 à 1.
     * @param value      Valeur (luminosité), de 0 à 1.
     * @return La couleur ARGB opaque.
     */
    @ColorInt
    public static int hsvToColor(float hue, float saturation, float value) {
        int r = hsvChannel(5, hue, saturation, value);
        int g = hsvChannel(3, hue, saturation, value);
        int b = hsvChannel(1, hue, saturation, value);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /**
     * @return {teinte 0–360, saturation 0–1, valeur 0–1} de la couleur.
     */
    @NonNull
    public static float[] colorToHsv(@ColorInt int color) {
        float r = ((color >> 16) & 0xFF) / 255f;
        float g = ((color >> 8) & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        float hue = 0;
        if (delta > 0) {
            if (max == r) hue = 60 * (((g - b) / delta) % 6);
            else if (max == g) hue = 60 * ((b - r) / delta + 2);
            else hue = 60 * ((r - g) / delta + 4);
        }
        if (hue < 0) hue += 360;
        return new float[]{hue, max > 0 ? delta / max : 0, max};
    }

    /**
     * @return La couleur au format « #5EEAD4 ».
     */
    @NonNull
    public static String toHex(@ColorInt int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static int hsvChannel(int n, float hue, float saturation, float value) {
        float k = (n + hue / 60f) % 6;
        float c = value - value * saturation * Math.max(0, Math.min(k, Math.min(4 - k, 1)));
        return Math.round(c * 255);
    }
}
