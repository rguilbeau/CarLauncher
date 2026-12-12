package com.rguilbeau.carlauncher.manager;

import androidx.annotation.MainThread;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Présence à l'écran de la popup message véhicule
 * ({@link com.rguilbeau.carlauncher.service.popup.PopupService}) et sa hauteur.
 * <p>
 * La popup ouvrants ({@link com.rguilbeau.carlauncher.service.popup.DoorPopupService}) s'y abonne
 * pour se placer sous le message quand les deux sont affichés. Tout se passe sur le thread
 * principal.
 * </p>
 */
public final class VehicleAlertVisibility {

    /**
     * Observateur des changements de la popup message véhicule.
     */
    public interface Listener {
        /**
         * @param heightPx Hauteur de la popup message en px, 0 si elle n'est pas affichée.
         */
        void onVehicleAlertChanged(int heightPx);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    /** Hauteur courante (px), 0 = pas de message affiché. */
    private static int heightPx = 0;

    private VehicleAlertVisibility() {
    }

    /**
     * @return Hauteur de la popup message en px, 0 si elle n'est pas affichée.
     */
    @MainThread
    public static int getHeight() {
        return heightPx;
    }

    /**
     * Signale l'affichage (hauteur > 0), un changement de hauteur ou le retrait (0) de la popup
     * message, et prévient les abonnés.
     */
    @MainThread
    public static void setHeight(int height) {
        int value = Math.max(0, height);
        if (heightPx == value) return;
        heightPx = value;
        for (Listener listener : LISTENERS) {
            listener.onVehicleAlertChanged(value);
        }
    }

    @MainThread
    public static void addListener(Listener listener) {
        LISTENERS.add(listener);
    }

    @MainThread
    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }
}
