package com.rguilbeau.carlauncher.repository;

/**
 * Niveau de carburant du véhicule en base : une seule ligne (id = 1), écrasée à chaque
 * changement, comme {@link CarLocationRepository}. Pas d'historique.
 * <p>
 * Table à créer sur les deux branches Neon (voir README, section Base de données) :
 * {@code car_fuel (id INTEGER PRIMARY KEY, level INTEGER NOT NULL, updated_at TIMESTAMPTZ NOT NULL)}.
 * </p>
 */
public class CarFuelRepository extends AbstractRepository {

    /**
     * Instance unique du repository (patron de conception Singleton).
     */
    private static CarFuelRepository instance;

    /**
     * Récupère l'instance unique du repository.
     *
     * @return L'instance unique de {@link CarFuelRepository}.
     */
    public static synchronized CarFuelRepository get() {
        if (instance == null) {
            instance = new CarFuelRepository();
        }
        return instance;
    }

    /**
     * Constructeur privé imposant le passage par {@link #get()} (patron de conception Singleton).
     */
    private CarFuelRepository() {
    }

    /**
     * Empile une mise à jour du niveau de carburant (upsert sur la ligne unique de la table). La
     * file de requêtes garde l'ordre d'envoi : la dernière valeur reçue est celle qui reste.
     *
     * @param levelPercent Le niveau de carburant, en % du réservoir.
     */
    public void setLevel(int levelPercent) {
        String query = "INSERT INTO car_fuel (id, level, updated_at) " +
                "VALUES (1, ?, CURRENT_TIMESTAMP) " +
                "ON CONFLICT (id) DO UPDATE SET " +
                "level = EXCLUDED.level, " +
                "updated_at = CURRENT_TIMESTAMP;";
        worker.addQueue(query, levelPercent);
    }
}
