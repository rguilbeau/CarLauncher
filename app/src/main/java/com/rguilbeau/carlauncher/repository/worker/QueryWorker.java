package com.rguilbeau.carlauncher.repository.worker;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.rguilbeau.carlauncher.repository.client.ExecResult;
import com.rguilbeau.carlauncher.repository.client.IClient;
import com.rguilbeau.carlauncher.repository.client.NeonClient;
import com.rguilbeau.carlauncher.utils.log.CarLog;

/**
 * Unité de travail WorkManager exécutant une requête SQL en attente dans la file persistante.
 * <p>
 * WorkManager ne (re)lance ce worker que lorsque la contrainte réseau est satisfaite
 * ({@link androidx.work.NetworkType#CONNECTED}), et le fait persister en base (Room) afin de
 * survivre au redémarrage du processus ou de l'appareil tant qu'il n'a pas réussi.
 * </p>
 */
public class QueryWorker extends Worker {

    /**
     * Tag utilisé pour l'identification des messages de journalisation (logs) de cette classe.
     */
    private static final String TAG = "QueryWorker";

    /**
     * Client de base de données utilisé pour exécuter la requête SQL en attente.
     */
    private final IClient client = new NeonClient();

    /**
     * Constructeur requis par WorkManager pour instancier ce worker.
     *
     * @param context Le contexte Android fourni par WorkManager.
     * @param params  Les paramètres du travail, incluant les données d'entrée.
     */
    public QueryWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /**
     * Nombre maximal d'exécutions d'une requête en échec passager avant de l'abandonner. Avec le
     * backoff linéaire de 10 s ({@link WorkerManager}), cela fait environ 1 h 15 d'essais cumulés,
     * réseau disponible.
     */
    static final int MAX_ATTEMPTS = 30;

    /**
     * Décode la requête et ses arguments depuis les données d'entrée, puis l'exécute via {@link #client}.
     * <p>
     * <b>Garde-fou</b> : les requêtes s'enchaînent dans une seule file ({@link WorkerManager}),
     * chacune attendant que la précédente soit terminée. Une requête qui échoue toujours
     * bloquerait donc toutes les suivantes. Elle est abandonnée (journalisée en erreur) dès un
     * échec définitif, ou après {@link #MAX_ATTEMPTS} échecs passagers. L'abandon renvoie
     * {@link Result#success()} et non {@link Result#failure()} : un échec annulerait aussi toutes
     * les requêtes en attente derrière elle.
     * </p>
     *
     * @return {@link Result#success()} si la requête est passée ou abandonnée, {@link Result#retry()}
     * pour un échec passager à réessayer.
     */
    @NonNull
    @Override
    public Result doWork() {
        Data input = getInputData();
        String query = QueryArgsCodec.decodeQuery(input);

        if (query == null) {
            CarLog.e(TAG, "Requête invalide (Data manquante), abandonnée.");
            return Result.success();
        }

        Object[] args = QueryArgsCodec.decodeArgs(input);
        ExecResult result = client.exec(query, args);
        int attempt = getRunAttemptCount() + 1;

        switch (decide(result, attempt)) {
            case DONE:
                return Result.success();
            case DROP:
                CarLog.e(TAG, "Requête abandonnée après " + attempt + " essai(s) (" + result
                        + ") pour ne pas bloquer la file : " + query);
                return Result.success();
            default:
                CarLog.w(TAG, "Échec passager (essai " + attempt + "/" + MAX_ATTEMPTS
                        + "), nouvelle tentative planifiée : " + query);
                return Result.retry();
        }
    }

    /** Suite à donner à une exécution, voir {@link #decide}. */
    enum Decision { DONE, RETRY, DROP }

    /**
     * Décide de la suite après une exécution (logique du garde-fou, isolée pour les tests).
     *
     * @param result  Issue de l'exécution.
     * @param attempt Numéro de cet essai, à partir de 1.
     * @return {@link Decision#DONE} si la requête est passée, {@link Decision#RETRY} pour un échec
     * passager sous la limite, {@link Decision#DROP} sinon.
     */
    static Decision decide(ExecResult result, int attempt) {
        if (result == ExecResult.SUCCESS) return Decision.DONE;
        if (result == ExecResult.TRANSIENT_ERROR && attempt < MAX_ATTEMPTS) return Decision.RETRY;
        return Decision.DROP;
    }
}
