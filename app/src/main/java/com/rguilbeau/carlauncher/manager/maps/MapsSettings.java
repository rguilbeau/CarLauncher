package com.rguilbeau.carlauncher.manager.maps;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;

import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Réglages de la carte Google Maps sur l'accueil (Paramètres › Carte sur l'accueil,
 * docs/maquette/CarteParametres.dc.html) : interrupteur et densité de l'écran virtuel.
 */
public final class MapsSettings {

    /** Densités proposées : plus bas = plus de carte, textes de Maps plus petits. */
    public static final int[] DPI_CHOICES = {90, 105, 120, 140, 160};

    /** Densité par défaut (validée pendant le POC du 2026-12-12). */
    public static final int DEFAULT_DPI = 120;

    /**
     * Observateur des réglages (thread principal).
     */
    public interface Listener {
        void onMapsSettingsChanged(boolean enabled, int dpi);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private MapsSettings() {
    }

    public static boolean isEnabled(@NonNull Context context) {
        return prefs(context).getBoolean(PerfsKey.MapsEmbed.getEnabled(), true);
    }

    public static int getDpi(@NonNull Context context) {
        return prefs(context).getInt(PerfsKey.MapsEmbed.getDpi(), DEFAULT_DPI);
    }

    @MainThread
    public static void setEnabled(@NonNull Context context, boolean enabled) {
        if (enabled == isEnabled(context)) return;
        prefs(context).edit().putBoolean(PerfsKey.MapsEmbed.getEnabled(), enabled).apply();
        notifyListeners(context);
    }

    @MainThread
    public static void setDpi(@NonNull Context context, int dpi) {
        if (dpi == getDpi(context)) return;
        prefs(context).edit().putInt(PerfsKey.MapsEmbed.getDpi(), dpi).apply();
        notifyListeners(context);
    }

    @MainThread
    public static void addListener(@NonNull Listener listener) {
        LISTENERS.add(listener);
    }

    @MainThread
    public static void removeListener(@NonNull Listener listener) {
        LISTENERS.remove(listener);
    }

    private static void notifyListeners(Context context) {
        boolean enabled = isEnabled(context);
        int dpi = getDpi(context);
        for (Listener listener : LISTENERS) {
            listener.onMapsSettingsChanged(enabled, dpi);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
    }
}
