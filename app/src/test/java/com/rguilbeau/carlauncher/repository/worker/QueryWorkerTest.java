package com.rguilbeau.carlauncher.repository.worker;

import static org.junit.Assert.assertEquals;

import com.rguilbeau.carlauncher.repository.client.ExecResult;

import org.junit.Test;

/**
 * Tests du garde-fou de la file de requêtes : une requête qui échoue toujours ne doit pas bloquer
 * les suivantes.
 */
public class QueryWorkerTest {

    @Test
    public void succes_termine() {
        assertEquals(QueryWorker.Decision.DONE, QueryWorker.decide(ExecResult.SUCCESS, 1));
    }

    @Test
    public void echecDefinitif_abandonneDesLePremierEssai() {
        assertEquals(QueryWorker.Decision.DROP, QueryWorker.decide(ExecResult.PERMANENT_ERROR, 1));
    }

    @Test
    public void echecPassager_reessayeJusquALaLimite() {
        assertEquals(QueryWorker.Decision.RETRY, QueryWorker.decide(ExecResult.TRANSIENT_ERROR, 1));
        assertEquals(QueryWorker.Decision.RETRY,
                QueryWorker.decide(ExecResult.TRANSIENT_ERROR, QueryWorker.MAX_ATTEMPTS - 1));
        assertEquals(QueryWorker.Decision.DROP,
                QueryWorker.decide(ExecResult.TRANSIENT_ERROR, QueryWorker.MAX_ATTEMPTS));
    }

    @Test
    public void sqlState_classement() {
        // Le cas réel de l'émulateur : distance hors de numeric(6,1)
        assertEquals(ExecResult.PERMANENT_ERROR, ExecResult.fromSqlState("22003"));
        assertEquals(ExecResult.PERMANENT_ERROR, ExecResult.fromSqlState("42P01")); // table absente
        assertEquals(ExecResult.PERMANENT_ERROR, ExecResult.fromSqlState("23505")); // contrainte
        assertEquals(ExecResult.TRANSIENT_ERROR, ExecResult.fromSqlState("08001")); // connexion
        assertEquals(ExecResult.TRANSIENT_ERROR, ExecResult.fromSqlState("57P01")); // arrêt serveur
        assertEquals(ExecResult.TRANSIENT_ERROR, ExecResult.fromSqlState("53300")); // trop de connexions
        assertEquals(ExecResult.TRANSIENT_ERROR, ExecResult.fromSqlState("40001")); // conflit
        assertEquals(ExecResult.TRANSIENT_ERROR, ExecResult.fromSqlState(null));
    }
}
