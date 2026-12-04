package com.rguilbeau.carlauncher.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.ColorInt;
import androidx.annotation.ColorRes;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Couleur d'accent de l'interface, choisie dans la popup Paramètres.
 * Le choix est mémorisé dans les préférences et diffusé aux vues abonnées, qui se reteintent
 * immédiatement (aperçu en direct, sans recréer l'activité).
 */
public final class AccentManager {

    /**
     * Tag utilisé pour l'identification des messages de journalisation (logs) de cette classe.
     */
    private static final String TAG = "AccentManager";

    /**
     * Couleurs d'accent proposées, dans l'ordre d'affichage des pastilles.
     */
    public enum Accent {
        MINT("Menthe", R.color.accent_mint),
        BLUE("Bleu", R.color.accent_blue),
        AMBER("Ambre", R.color.accent_amber),
        LIME("Citron", R.color.accent_lime),
        CORAL("Corail", R.color.accent_coral),
        LAVENDER("Lavande", R.color.accent_lavender);

        /**
         * Nom affiché sous la pastille.
         */
        public final String label;

        /**
         * Ressource couleur de l'accent.
         */
        @ColorRes
        public final int colorRes;

        Accent(String label, @ColorRes int colorRes) {
            this.label = label;
            this.colorRes = colorRes;
        }
    }

    /**
     * Accent appliqué tant qu'aucun choix n'a été fait.
     */
    public static final Accent DEFAULT_ACCENT = Accent.MINT;

    /**
     * Observateurs notifiés (sur le thread principal) à chaque changement d'accent.
     */
    private static final List<AccentListener> listeners = new CopyOnWriteArrayList<>();

    /**
     * Handler du thread principal, pour notifier les vues depuis n'importe quel thread.
     */
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    /**
     * Observateur d'un changement de couleur d'accent.
     */
    public interface AccentListener {
        /**
         * @param color La nouvelle couleur d'accent (ARGB).
         */
        void onAccentChanged(@ColorInt int color);
    }

    private AccentManager() {
    }

    /**
     * @return L'accent actuellement choisi (celui par défaut si aucun choix ou valeur inconnue).
     */
    public static Accent getAccent(Context context) {
        String name = getPrefs(context).getString(PerfsKey.AccentManager.getAccent(), DEFAULT_ACCENT.name());
        try {
            return Accent.valueOf(name);
        } catch (IllegalArgumentException e) {
            CarLog.w(TAG, "Accent inconnu dans les préférences : " + name + ", accent par défaut appliqué");
            return DEFAULT_ACCENT;
        }
    }

    /**
     * @return La couleur (ARGB) de l'accent actuellement choisi.
     */
    @ColorInt
    public static int getColor(Context context) {
        return ContextCompat.getColor(context, getAccent(context).colorRes);
    }

    /**
     * Mémorise le nouvel accent et notifie les vues abonnées.
     */
    public static void setAccent(Context context, Accent accent) {
        getPrefs(context).edit().putString(PerfsKey.AccentManager.getAccent(), accent.name()).apply();
        int color = ContextCompat.getColor(context, accent.colorRes);
        CarLog.i(TAG, "Accent choisi : " + accent.label);
        mainHandler.post(() -> {
            for (AccentListener listener : listeners) {
                listener.onAccentChanged(color);
            }
        });
    }

    /**
     * Abonne une vue aux changements d'accent et lui applique immédiatement l'accent courant.
     */
    public static void addListener(Context context, AccentListener listener) {
        if (listener == null || listeners.contains(listener)) return;
        listeners.add(listener);
        listener.onAccentChanged(getColor(context));
    }

    /**
     * Désabonne une vue (à appeler au détachement de la vue pour éviter les fuites).
     */
    public static void removeListener(AccentListener listener) {
        listeners.remove(listener);
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
    }
}
