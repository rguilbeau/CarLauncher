package com.rguilbeau.carlauncher.service.telemetry.canbus.data.dto;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * État des ouvrants (portes, coffre), lu dans la trame CAN 220 et affiché par la popup
 * ouvrants (docs/maquette/DoorPopup.dc.html). Objet immuable : {@code true} = ouvert.
 */
public final class DoorState {

    /** Tout est fermé. */
    public static final DoorState CLOSED = new DoorState(false, false, false, false, false);

    /** Porte conducteur (avant gauche). */
    public final boolean driver;
    /** Porte passager (avant droite). */
    public final boolean passenger;
    /** Porte arrière gauche. */
    public final boolean rearLeft;
    /** Porte arrière droite. */
    public final boolean rearRight;
    /** Coffre. */
    public final boolean trunk;

    public DoorState(boolean driver, boolean passenger, boolean rearLeft, boolean rearRight,
                     boolean trunk) {
        this.driver = driver;
        this.passenger = passenger;
        this.rearLeft = rearLeft;
        this.rearRight = rearRight;
        this.trunk = trunk;
    }

    /**
     * @return true si au moins un ouvrant est ouvert.
     */
    public boolean anyOpen() {
        return driver || passenger || rearLeft || rearRight || trunk;
    }

    /**
     * Dit si un ouvrant est passé de fermé à ouvert depuis {@code before}. Une fermeture n'en est
     * jamais une.
     *
     * @param before État précédent, {@code null} s'il n'y en a pas (tout ouvrant ouvert compte
     *               alors comme une nouvelle ouverture).
     */
    public boolean hasNewOpening(@Nullable DoorState before) {
        DoorState b = before == null ? CLOSED : before;
        return (driver && !b.driver)
                || (passenger && !b.passenger)
                || (rearLeft && !b.rearLeft)
                || (rearRight && !b.rearRight)
                || (trunk && !b.trunk);
    }

    /**
     * @return Nombre d'ouvrants ouverts.
     */
    public int openCount() {
        return openNames().size();
    }

    /**
     * Noms courts des ouvrants ouverts, dans l'ordre conducteur, passager, arrière gauche, arrière
     * droite, coffre (ex: « conducteur », « coffre »).
     */
    @NonNull
    public List<String> openNames() {
        List<String> names = new ArrayList<>();
        if (driver) names.add("conducteur");
        if (passenger) names.add("passager");
        if (rearLeft) names.add("arrière gauche");
        if (rearRight) names.add("arrière droite");
        if (trunk) names.add("coffre");
        return names;
    }

    /**
     * Titre de la popup : « Porte passager ouverte », « Coffre ouvert », « 3 ouvrants ouverts »
     * ou « Tout est fermé ».
     */
    @NonNull
    public String title() {
        int count = openCount();
        if (count == 0) return "Tout est fermé";
        if (count > 1) return count + " ouvrants ouverts";
        if (trunk) return "Coffre ouvert";
        return "Porte " + openNames().get(0) + " ouverte";
    }

    /**
     * Détail sous le titre quand plusieurs ouvrants sont ouverts (« Passager, coffre »), sinon
     * {@code null}.
     */
    @Nullable
    public String detail() {
        if (openCount() < 2) return null;
        String list = String.join(", ", openNames());
        return Character.toUpperCase(list.charAt(0)) + list.substring(1);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DoorState)) return false;
        DoorState that = (DoorState) o;
        return driver == that.driver && passenger == that.passenger
                && rearLeft == that.rearLeft && rearRight == that.rearRight
                && trunk == that.trunk;
    }

    @Override
    public int hashCode() {
        return Objects.hash(driver, passenger, rearLeft, rearRight, trunk);
    }

    @NonNull
    @Override
    public String toString() {
        return "DoorState{" + (anyOpen() ? String.join(", ", openNames()) : "fermé") + "}";
    }
}
