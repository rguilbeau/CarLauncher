package com.rguilbeau.carlauncher.repository.client;

public interface IClient {

    /**
     * Exécute une requête de façon synchrone sur le thread appelant.
     *
     * @param query La requête SQL paramétrée à exécuter.
     * @param args  Les valeurs à substituer aux paramètres de la requête, dans l'ordre.
     * @return {@link ExecResult#SUCCESS}, ou le type d'échec (passager ou définitif).
     */
    ExecResult exec(String query, Object... args);
}
