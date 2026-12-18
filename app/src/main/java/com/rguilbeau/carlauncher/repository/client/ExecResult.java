package com.rguilbeau.carlauncher.repository.client;

/**
 * Issue de l'exécution d'une requête par un {@link IClient}, pour que la file de requêtes sache
 * s'il faut réessayer.
 */
public enum ExecResult {

    /** La requête s'est exécutée. */
    SUCCESS,

    /**
     * Échec passager (réseau coupé, base en veille ou surchargée…) : la même requête peut réussir
     * plus tard, il faut la réessayer.
     */
    TRANSIENT_ERROR,

    /**
     * Échec définitif (valeur hors limites, table ou colonne absente, contrainte violée, erreur de
     * syntaxe…) : la réessayer donnerait toujours la même erreur.
     */
    PERMANENT_ERROR;

    /**
     * Classe une erreur SQL d'après son code SQLSTATE (les deux premiers caractères donnent la
     * famille d'erreur).
     * <p>
     * Passagères : {@code 08} connexion, {@code 40} transaction annulée (conflit, interblocage),
     * {@code 53} ressources insuffisantes, {@code 57} intervention de l'opérateur (arrêt, requête
     * annulée), et tout code absent ou trop court (erreur d'entrée-sortie du pilote). Toutes les
     * autres familles sont définitives : {@code 22} donnée invalide, {@code 23} contrainte,
     * {@code 42} syntaxe ou objet inconnu, etc.
     * </p>
     *
     * @param sqlState Le code SQLSTATE de l'exception, éventuellement {@code null}.
     * @return {@link #TRANSIENT_ERROR} ou {@link #PERMANENT_ERROR}.
     */
    public static ExecResult fromSqlState(String sqlState) {
        if (sqlState == null || sqlState.length() < 2) return TRANSIENT_ERROR;
        switch (sqlState.substring(0, 2)) {
            case "08":
            case "40":
            case "53":
            case "57":
                return TRANSIENT_ERROR;
            default:
                return PERMANENT_ERROR;
        }
    }
}
