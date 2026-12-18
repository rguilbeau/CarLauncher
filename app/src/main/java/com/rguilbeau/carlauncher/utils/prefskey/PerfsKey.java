package com.rguilbeau.carlauncher.utils.prefskey;

/**
 * Centralise l'ensemble des noms de fichiers et des clés utilisés à travers l'application
 * pour la lecture et l'écriture dans les SharedPreferences, regroupés par classe d'origine.
 * Chaque classe imbriquée préfixe ses clés pour éviter toute collision dans le fichier
 * "CarLauncherPrefs", désormais partagé par toutes les classes.
 * <p>
 * L'exécution des migrations est déléguée à {@link PerfsKeyMigration#migrate}, mais la liste des
 * migrations elle-même reste centralisée ici (voir {@link #MIGRATIONS}), au plus près des clés
 * qu'elle fait évoluer.
 */
public class PerfsKey {
    /**
     * Liste ordonnée des migrations. La migration à l'index {@code i} fait passer le schéma de
     * la version {@code i} à la version {@code i + 1} ; la version courante correspond donc
     * simplement à la taille de ce tableau.
     * <p>
     * Pour renommer une clé, changer son type de contenu, la supprimer, ou repartir de zéro :
     * ajouter une nouvelle entrée à la fin de ce tableau, jamais modifier ni supprimer une
     * migration déjà publiée. Exemple (renommage de "old_key" vers "new_key", avec passage de
     * Integer à Long) :
     * <pre>{@code
     * PerfsKeyMigration.changeType("old_key", Integer.class, Long.class),
     * PerfsKeyMigration.renameKey("old_key", "new_key"),
     * }</pre>
     */
    static final PerfsKeyMigration.Migration[] MIGRATIONS = {
            // v0 -> v1 : suppression des fichiers de préférences existants (avant leur
            // consolidation dans un fichier unique et l'introduction de ce système de migration).
            PerfsKeyMigration.clear("WeatherPrefs"),
            PerfsKeyMigration.clear(getPrefsName())
    };

    public static String getPrefsName() {
        return "CarLauncherPrefs";
    }

    /**
     * Clés des préférences trouvées dans TripStats (fichier "CarLauncherPrefs").
     */
    public static class TripStats {

        private static final String PREFIX = "trip_stats_";

        /**
         * Clé de la distance totale parcourue, en mètres (à préfixer par
         * {@link PerfsKey.TripService#getDailyStats()} ou {@link PerfsKey.TripService#getDailyStatsFull()}).
         */
        public static String getDistance() {
            return PREFIX + "distance";
        }

        /**
         * Clé du temps total de conduite accumulé, en minutes (à préfixer par
         * {@link PerfsKey.TripService#getDailyStats()} ou {@link PerfsKey.TripService#getDailyStatsFull()}).
         */
        public static String getDriveTime() {
            return PREFIX + "driveTime";
        }

        /**
         * Clé du jour ("yyyy-MM-dd") auquel ces statistiques sont rattachées, utilisée pour
         * détecter le changement de journée (à préfixer par {@link PerfsKey.TripService#getDailyStats()}
         * ou {@link PerfsKey.TripService#getDailyStatsFull()}).
         */
        public static String getSavedDate() {
            return PREFIX + "savedDate";
        }
    }

    /**
     * Clés des préférences trouvées dans TripService (fichier "CarLauncherPrefs").
     */
    public static class TripService {

        private static final String PREFIX = "trip_service_";

        /**
         * Clé (préfixe) de l'instantané de statistiques de trajet visible par l'utilisateur,
         * remis à zéro par le smart reset ou par un reset manuel.
         */
        public static String getDailyStats() {
            return PREFIX + "dailyStats";
        }

        /**
         * Clé (préfixe) de l'instantané de statistiques de trajet complet de la journée, non
         * affecté par un reset manuel et destiné à la persistance en base.
         */
        public static String getDailyStatsFull() {
            return PREFIX + "fullDailyStats";
        }
    }

    /**
     * Clés des préférences trouvées dans ShortcutStrategy (fichier "CarLauncherPrefs").
     */
    public static class ShortcutStrategy {

        private static final String PREFIX = "shortcut_strategy_";

        /**
         * Clé du package de l'application assignée à un raccourci donné, identifié par son type
         * (ex: "navigation", "phone", "music").
         *
         * @param type L'identifiant du raccourci (correspond à l'attribut XML {@code app:type}).
         */
        public static String getType(String type) {
            return PREFIX + type;
        }
    }

    /**
     * Clés des préférences trouvées dans ReaderSimulatorPeugeot407 (fichier "CarLauncherPrefs").
     */
    public static class ReaderSimulatorPeugeot407 {

        private static final String PREFIX = "reader_simulator_peugeot_407_";

        /**
         * Clé du kilométrage simulé (en dixièmes de km, stocké en long pour éviter les erreurs
         * d'arrondi), persisté comme le serait un vrai odomètre : ne repart jamais de zéro entre
         * deux démarrages du simulateur ou de l'app.
         */
        public static String getOdometerTenthKm() {
            return PREFIX + "odometerTenthKm";
        }
    }

    /**
     * Clés des préférences trouvées dans CardWeather (fichier "CarLauncherPrefs").
     */
    public static class AccentManager {

        private static final String PREFIX = "accent_manager_";

        /**
         * Ancien accent unique (nom de l'énumération, versions ≤ 3.2) : lu une fois pour migrer
         * vers la couleur de jour.
         */
        public static String getAccent() {
            return PREFIX + "accent";
        }

        /**
         * Couleur d'accent du mode Jour (entier ARGB).
         */
        public static String getDayColor() {
            return PREFIX + "day_color";
        }

        /**
         * Couleur d'accent du mode Nuit (entier ARGB).
         */
        public static String getNightColor() {
            return PREFIX + "night_color";
        }
    }

    public static class CardWeather {

        private static final String PREFIX = "card_weather_";

        /**
         * Clé de la dernière latitude GPS connue, mise en cache pour afficher la météo
         * instantanément au démarrage sans attendre un premier fix GPS.
         */
        public static String getLastLat() {
            return PREFIX + "last_lat";
        }

        /**
         * Clé de la dernière longitude GPS connue, mise en cache pour afficher la météo
         * instantanément au démarrage sans attendre un premier fix GPS.
         */
        public static String getLastLon() {
            return PREFIX + "last_lon";
        }
    }

    /**
     * Clés des réglages de la carte Google Maps sur l'accueil (Paramètres › Carte sur l'accueil).
     */
    public static class MapsEmbed {

        private static final String PREFIX = "maps_embed_";

        /** Carte affichée sur l'accueil pendant un guidage (booléen, vrai par défaut). */
        public static String getEnabled() {
            return PREFIX + "enabled";
        }

        /** Densité de l'écran virtuel de la carte, en dpi (entier, 120 par défaut). */
        public static String getDpi() {
            return PREFIX + "dpi";
        }
    }

    /**
     * Clés de la lecture automatique (Paramètres › Lecture auto rapide).
     */
    public static class AutoPlay {

        private static final String PREFIX = "autoplay_";

        /**
         * Lecture auto rapide : touche Lecture envoyée à l'appli musicale sans l'ouvrir
         * (booléen, vrai par défaut). Faux : l'appli est ouverte puis l'accueil revient.
         */
        public static String getFast() {
            return PREFIX + "fast";
        }
    }

    /**
     * Clés du diagnostic veille / réveil (PowerDiagnostics, « bug de l'écran noir »).
     */
    public static class PowerDiagnostics {

        private static final String PREFIX = "power_diagnostics_";

        /** Heure murale (ms) du dernier contact coupé reçu (long). */
        public static String getLastAccOffAt() {
            return PREFIX + "last_acc_off_at";
        }

        /** Heure murale (ms) du dernier contact mis reçu (long). */
        public static String getLastAccOnAt() {
            return PREFIX + "last_acc_on_at";
        }
    }
}
