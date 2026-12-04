package com.rguilbeau.carlauncher.manager;

import androidx.annotation.MainThread;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Visibilité de l'écran d'accueil ({@link com.rguilbeau.carlauncher.MainActivity}).
 * <p>
 * L'accueil la signale dans {@code onStart} / {@code onStop} ; les services du même processus s'y
 * abonnent, par exemple pour afficher la barre clim en overlay quand une autre application (Maps,
 * Spotify...) est au premier plan ({@link com.rguilbeau.carlauncher.service.overlay.ClimOverlayService}).
 * Tout se passe sur le thread principal.
 * </p>
 */
public final class HomeVisibility {

    /**
     * Observateur des changements de visibilité de l'accueil.
     */
    public interface Listener {
        /**
         * @param visible true si l'accueil vient de devenir visible, false s'il vient d'être masqué.
         */
        void onHomeVisibilityChanged(boolean visible);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    /**
     * Visibilité courante. Faux tant que l'accueil ne s'est pas encore affiché.
     */
    private static boolean visible = false;

    private HomeVisibility() {
    }

    /**
     * @return true si l'accueil est actuellement visible.
     */
    @MainThread
    public static boolean isVisible() {
        return visible;
    }

    /**
     * Signale un changement de visibilité de l'accueil et prévient les abonnés.
     *
     * @param isVisible true dans {@code onStart}, false dans {@code onStop}.
     */
    @MainThread
    public static void setVisible(boolean isVisible) {
        if (visible == isVisible) return;
        visible = isVisible;
        for (Listener listener : LISTENERS) {
            listener.onHomeVisibilityChanged(isVisible);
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
