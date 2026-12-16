package com.rguilbeau.carlauncher.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.component.button_strategy.DayNightStrategy;
import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Couleur d'accent de l'interface : une couleur pour le jour, une pour la nuit
 * (docs/maquette/CouleurAccent.dc.html), choisies dans Paramètres › Couleur d'accent.
 * <p>
 * Le mode suit le bouton Jour / Nuit de la carte météo, c'est-à-dire la luminosité système
 * ({@link DayNightStrategy#isDay}) : un observateur de la luminosité rediffuse l'accent dès que le
 * mode change, quelle que soit l'origine du changement. Les vues abonnées se reteintent
 * immédiatement, sans recréer l'activité.
 * </p>
 */
public final class AccentManager {

    /**
     * Tag utilisé pour l'identification des messages de journalisation (logs) de cette classe.
     */
    private static final String TAG = "AccentManager";

    /**
     * Couleur de base proposée dans le sélecteur.
     */
    public static final class Preset {
        /**
         * Nom affiché sous la pastille.
         */
        public final String label;

        /**
         * Couleur ARGB.
         */
        @ColorInt
        public final int color;

        Preset(String label, @ColorInt int color) {
            this.label = label;
            this.color = color;
        }
    }

    /**
     * Couleurs de base du jour : vives, lisibles en plein soleil.
     */
    public static final Preset[] DAY_PRESETS = {
            new Preset("Menthe", 0xFF5EEAD4),
            new Preset("Bleu", 0xFF7CC4FF),
            new Preset("Lavande", 0xFFB9A6FF),
            new Preset("Rose", 0xFFFF8FC7),
            new Preset("Corail", 0xFFFF8A7A),
            new Preset("Ambre", 0xFFFFB547),
            new Preset("Citron", 0xFFB7F36A),
            new Preset("Blanc", 0xFFE6EAF0)
    };

    /**
     * Couleurs de base de la nuit : plus douces, pour ne pas éblouir.
     */
    public static final Preset[] NIGHT_PRESETS = {
            new Preset("Menthe", 0xFF2FB39C),
            new Preset("Bleu", 0xFF4C8FE0),
            new Preset("Lavande", 0xFF8F7FE0),
            new Preset("Rose", 0xFFD9659E),
            new Preset("Rouge", 0xFFEA5A50),
            new Preset("Orange", 0xFFE8833A),
            new Preset("Ambre", 0xFFD9A23A),
            new Preset("Ardoise", 0xFF8A94A3)
    };

    /**
     * Accent du jour tant qu'aucun choix n'a été fait (Menthe).
     */
    @ColorInt
    public static final int DEFAULT_DAY = 0xFF5EEAD4;

    /**
     * Accent de la nuit tant qu'aucun choix n'a été fait (Menthe de nuit).
     */
    @ColorInt
    public static final int DEFAULT_NIGHT = 0xFF2FB39C;

    /**
     * Couleurs des anciennes pastilles (accent unique, versions ≤ 3.2), pour la migration.
     */
    private static final String[][] LEGACY_ACCENTS = {
            {"MINT", "5EEAD4"}, {"BLUE", "7CC4FF"}, {"AMBER", "FFB547"},
            {"LIME", "B7F36A"}, {"CORAL", "FF8A7A"}, {"LAVENDER", "B9A6FF"}
    };

    /**
     * Observateurs notifiés (sur le thread principal) à chaque changement d'accent.
     */
    private static final List<AccentListener> listeners = new CopyOnWriteArrayList<>();

    /**
     * Handler du thread principal, pour notifier les vues depuis n'importe quel thread. Créé à la
     * demande : les couleurs de base restent lisibles en test unitaire JVM.
     */
    @Nullable
    private static Handler mainHandler;

    /**
     * Mode imposé pendant l'édition d'une couleur (aperçu du mode édité sur tout l'écran), null
     * hors édition.
     */
    @Nullable
    private static Boolean previewNight;

    /**
     * Dernier mode diffusé, pour ne rediffuser qu'au passage jour ↔ nuit.
     */
    private static boolean lastNight;

    /**
     * Observateur de la luminosité système, enregistré au premier abonnement.
     */
    @Nullable
    private static ContentObserver brightnessObserver;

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
     * @return true si l'accent de nuit s'applique (luminosité « Nuit », ou aperçu de la nuit).
     */
    public static boolean isNight(Context context) {
        if (previewNight != null) return previewNight;
        return !DayNightStrategy.isDay(context);
    }

    /**
     * @return La couleur (ARGB) de l'accent qui s'applique maintenant.
     */
    @ColorInt
    public static int getColor(Context context) {
        return getColor(context, isNight(context));
    }

    /**
     * @return La couleur de texte et d'icône posée sur l'accent courant.
     */
    @ColorInt
    public static int getOnColor(Context context) {
        return AccentColors.onAccent(getColor(context));
    }

    /**
     * @param night true pour la couleur de nuit.
     * @return La couleur choisie pour ce mode (celle par défaut si aucun choix).
     */
    @ColorInt
    public static int getColor(Context context, boolean night) {
        SharedPreferences prefs = getPrefs(context);
        if (night) return prefs.getInt(PerfsKey.AccentManager.getNightColor(), DEFAULT_NIGHT);
        if (!prefs.contains(PerfsKey.AccentManager.getDayColor())) return migrateLegacy(prefs);
        return prefs.getInt(PerfsKey.AccentManager.getDayColor(), DEFAULT_DAY);
    }

    /**
     * Mémorise la couleur d'un mode et notifie les vues abonnées si elle s'applique maintenant.
     */
    public static void setColor(Context context, boolean night, @ColorInt int color) {
        color |= 0xFF000000;
        getPrefs(context).edit()
                .putInt(night ? PerfsKey.AccentManager.getNightColor() : PerfsKey.AccentManager.getDayColor(), color)
                .apply();
        if (night == isNight(context)) notifyListeners(color);
    }

    /**
     * @return La couleur par défaut du mode.
     */
    @ColorInt
    public static int getDefaultColor(boolean night) {
        return night ? DEFAULT_NIGHT : DEFAULT_DAY;
    }

    /**
     * @return Les couleurs de base proposées pour le mode.
     */
    @NonNull
    public static Preset[] getPresets(boolean night) {
        return night ? NIGHT_PRESETS : DAY_PRESETS;
    }

    /**
     * @return Le nom de la couleur de base égale à {@code color}, ou null pour une couleur
     * personnalisée.
     */
    @Nullable
    public static String presetLabel(@ColorInt int color, boolean night) {
        for (Preset preset : getPresets(night)) {
            if ((preset.color | 0xFF000000) == (color | 0xFF000000)) return preset.label;
        }
        return null;
    }

    /**
     * Impose un mode le temps de l'édition de sa couleur, pour en voir l'aperçu sur tout l'écran.
     *
     * @param night Le mode édité, ou null pour revenir au mode de la luminosité.
     */
    public static void setPreviewMode(Context context, @Nullable Boolean night) {
        previewNight = night;
        notifyListeners(getColor(context));
    }

    /**
     * Abonne une vue aux changements d'accent et lui applique immédiatement l'accent courant.
     */
    public static void addListener(Context context, AccentListener listener) {
        if (listener == null || listeners.contains(listener)) return;
        watchBrightness(context);
        listeners.add(listener);
        listener.onAccentChanged(getColor(context));
    }

    /**
     * Désabonne une vue (à appeler au détachement de la vue pour éviter les fuites).
     */
    public static void removeListener(AccentListener listener) {
        listeners.remove(listener);
    }

    /**
     * Observe la luminosité système (bouton Jour / Nuit, curseur Android) et rediffuse l'accent
     * au passage jour ↔ nuit.
     */
    private static synchronized void watchBrightness(Context context) {
        if (brightnessObserver != null) return;
        Context app = context.getApplicationContext();
        lastNight = !DayNightStrategy.isDay(app);
        brightnessObserver = new ContentObserver(mainHandler()) {
            @Override
            public void onChange(boolean selfChange) {
                boolean night = !DayNightStrategy.isDay(app);
                if (night == lastNight) return;
                lastNight = night;
                CarLog.i(TAG, "Mode " + (night ? "nuit" : "jour") + " : accent " + AccentColors.toHex(getColor(app, night)));
                if (previewNight == null) notifyListeners(getColor(app, night));
            }
        };
        app.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS), false, brightnessObserver);
    }

    private static synchronized Handler mainHandler() {
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        return mainHandler;
    }

    private static void notifyListeners(@ColorInt int color) {
        mainHandler().post(() -> {
            for (AccentListener listener : listeners) {
                listener.onAccentChanged(color);
            }
        });
    }

    /**
     * Reprend l'ancien accent unique comme couleur de jour, une seule fois.
     */
    @ColorInt
    private static int migrateLegacy(SharedPreferences prefs) {
        String legacy = prefs.getString(PerfsKey.AccentManager.getAccent(), null);
        int color = DEFAULT_DAY;
        if (legacy != null) {
            for (String[] entry : LEGACY_ACCENTS) {
                if (entry[0].equals(legacy)) color = 0xFF000000 | Integer.parseInt(entry[1], 16);
            }
            CarLog.i(TAG, "Accent " + legacy + " repris comme couleur de jour");
        }
        prefs.edit()
                .putInt(PerfsKey.AccentManager.getDayColor(), color)
                .remove(PerfsKey.AccentManager.getAccent())
                .apply();
        return color;
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
    }
}
