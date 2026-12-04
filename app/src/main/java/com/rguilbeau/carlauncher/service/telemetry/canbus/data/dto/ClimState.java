package com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * État de la climatisation bizone, tel qu'affiché par la barre clim (docs/maquette/ClimBar.dc.html).
 * <p>
 * Objet immuable. Chaque champ est {@code null} tant que l'information n'a pas été lue sur le bus
 * CAN (positions de bits encore à confirmer sur capture : voir docs/maquette/README.md) ; la barre
 * affiche alors « -- » ou masque l'élément concerné.
 * </p>
 */
public final class ClimState {

    /**
     * Température de consigne au minimum (affichée « MIN »).
     */
    public static final double TEMP_MIN = Double.NEGATIVE_INFINITY;

    /**
     * Température de consigne au maximum (affichée « MAX »).
     */
    public static final double TEMP_MAX = Double.POSITIVE_INFINITY;

    /**
     * Vitesse de soufflerie maximale.
     */
    public static final int FAN_MAX = 8;

    /**
     * Répartition de l'air d'un côté (trame 1D0, octet 3).
     */
    public enum Distribution {
        VENTS(false, true, false),
        WINDSHIELD(true, false, false),
        WINDSHIELD_FEET(true, false, true),
        FEET(false, false, true),
        VENTS_FEET(false, true, true),
        ALL(true, true, true);

        /** Flèche « pare-brise » active. */
        public final boolean windshield;
        /** Flèche « aérateurs » active. */
        public final boolean vents;
        /** Flèche « pieds » active. */
        public final boolean feet;

        Distribution(boolean windshield, boolean vents, boolean feet) {
            this.windshield = windshield;
            this.vents = vents;
            this.feet = feet;
        }
    }

    /**
     * Prise d'air (flux d'air) : automatique, ou forcée sur l'air intérieur (recyclage) ou
     * extérieur.
     */
    public enum AirIntake {
        /** Gérée par la clim : aucun pictogramme. */
        AUTO,
        /** Air intérieur forcé (recyclage). */
        INTERIOR,
        /** Air extérieur forcé. */
        EXTERIOR
    }

    /**
     * État inconnu (aucune trame clim reçue).
     */
    public static final ClimState UNKNOWN = new Builder().build();

    /** Température conducteur en °C ({@link #TEMP_MIN} / {@link #TEMP_MAX} aux extrêmes). */
    @Nullable public final Double temperatureLeft;
    /** Température passager en °C ({@link #TEMP_MIN} / {@link #TEMP_MAX} aux extrêmes). */
    @Nullable public final Double temperatureRight;
    /** Répartition côté conducteur. */
    @Nullable public final Distribution distributionLeft;
    /** Répartition côté passager. */
    @Nullable public final Distribution distributionRight;
    /** Répartition automatique côté conducteur. */
    @Nullable public final Boolean distributionAutoLeft;
    /** Répartition automatique côté passager. */
    @Nullable public final Boolean distributionAutoRight;
    /** Vitesse de soufflerie (0 = clim arrêtée, 1 à {@link #FAN_MAX}). */
    @Nullable public final Integer fanSpeed;
    /** Soufflerie automatique. */
    @Nullable public final Boolean fanAuto;
    /** Prise d'air (auto, intérieur forcé, extérieur forcé). */
    @Nullable public final AirIntake airIntake;
    /** Désembuage avant (visibilité, soufflage pare-brise). */
    @Nullable public final Boolean windshieldDemist;
    /** Désembuage arrière (lunette chauffante). */
    @Nullable public final Boolean rearDemist;
    /** Compresseur A/C en marche. */
    @Nullable public final Boolean acOn;

    private ClimState(Builder b) {
        temperatureLeft = b.temperatureLeft;
        temperatureRight = b.temperatureRight;
        distributionLeft = b.distributionLeft;
        distributionRight = b.distributionRight;
        distributionAutoLeft = b.distributionAutoLeft;
        distributionAutoRight = b.distributionAutoRight;
        fanSpeed = b.fanSpeed;
        fanAuto = b.fanAuto;
        airIntake = b.airIntake;
        windshieldDemist = b.windshieldDemist;
        rearDemist = b.rearDemist;
        acOn = b.acOn;
    }

    /**
     * @return true si la clim est complètement arrêtée (soufflerie à 0).
     */
    public boolean isOff() {
        return fanSpeed != null && fanSpeed == 0;
    }

    /**
     * @return Un constructeur pré-rempli avec cet état, pour en dériver un nouveau.
     */
    public Builder toBuilder() {
        return new Builder()
                .temperatureLeft(temperatureLeft).temperatureRight(temperatureRight)
                .distributionLeft(distributionLeft).distributionRight(distributionRight)
                .distributionAutoLeft(distributionAutoLeft).distributionAutoRight(distributionAutoRight)
                .fanSpeed(fanSpeed).fanAuto(fanAuto)
                .airIntake(airIntake).windshieldDemist(windshieldDemist).rearDemist(rearDemist)
                .acOn(acOn);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ClimState)) return false;
        ClimState that = (ClimState) o;
        return Objects.equals(temperatureLeft, that.temperatureLeft)
                && Objects.equals(temperatureRight, that.temperatureRight)
                && distributionLeft == that.distributionLeft
                && distributionRight == that.distributionRight
                && Objects.equals(distributionAutoLeft, that.distributionAutoLeft)
                && Objects.equals(distributionAutoRight, that.distributionAutoRight)
                && Objects.equals(fanSpeed, that.fanSpeed)
                && Objects.equals(fanAuto, that.fanAuto)
                && airIntake == that.airIntake
                && Objects.equals(windshieldDemist, that.windshieldDemist)
                && Objects.equals(rearDemist, that.rearDemist)
                && Objects.equals(acOn, that.acOn);
    }

    @Override
    public int hashCode() {
        return Objects.hash(temperatureLeft, temperatureRight, distributionLeft, distributionRight,
                distributionAutoLeft, distributionAutoRight, fanSpeed, fanAuto, airIntake,
                windshieldDemist, rearDemist, acOn);
    }

    @NonNull
    @Override
    public String toString() {
        return "ClimState{temp=" + temperatureLeft + "/" + temperatureRight
                + ", distrib=" + distributionLeft + "/" + distributionRight
                + ", auto=" + distributionAutoLeft + "/" + distributionAutoRight
                + ", fan=" + fanSpeed + (Boolean.TRUE.equals(fanAuto) ? " (auto)" : "")
                + ", air=" + airIntake + ", desembuage=" + windshieldDemist + "/" + rearDemist
                + ", ac=" + acOn + "}";
    }

    /**
     * Constructeur de {@link ClimState} (tous les champs sont optionnels).
     */
    public static final class Builder {
        private Double temperatureLeft;
        private Double temperatureRight;
        private Distribution distributionLeft;
        private Distribution distributionRight;
        private Boolean distributionAutoLeft;
        private Boolean distributionAutoRight;
        private Integer fanSpeed;
        private Boolean fanAuto;
        private AirIntake airIntake;
        private Boolean windshieldDemist;
        private Boolean rearDemist;
        private Boolean acOn;

        public Builder temperatureLeft(Double v) { temperatureLeft = v; return this; }
        public Builder temperatureRight(Double v) { temperatureRight = v; return this; }
        public Builder distributionLeft(Distribution v) { distributionLeft = v; return this; }
        public Builder distributionRight(Distribution v) { distributionRight = v; return this; }
        public Builder distributionAutoLeft(Boolean v) { distributionAutoLeft = v; return this; }
        public Builder distributionAutoRight(Boolean v) { distributionAutoRight = v; return this; }
        public Builder fanSpeed(Integer v) { fanSpeed = v; return this; }
        public Builder fanAuto(Boolean v) { fanAuto = v; return this; }
        public Builder airIntake(AirIntake v) { airIntake = v; return this; }
        public Builder windshieldDemist(Boolean v) { windshieldDemist = v; return this; }
        public Builder rearDemist(Boolean v) { rearDemist = v; return this; }
        public Builder acOn(Boolean v) { acOn = v; return this; }

        public ClimState build() {
            return new ClimState(this);
        }
    }
}
