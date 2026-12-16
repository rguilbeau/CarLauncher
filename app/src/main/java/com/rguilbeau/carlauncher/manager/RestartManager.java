package com.rguilbeau.carlauncher.manager;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;

import com.rguilbeau.carlauncher.MainActivity;
import com.rguilbeau.carlauncher.manager.maps.MapsEmbed;
import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.utils.root.RootTcpClient;

/**
 * Redémarrages demandés depuis Paramètres › Redémarrer (docs/maquette/Redemarrer.dc.html) :
 * relance de l'application ou redémarrage complet de la tablette.
 */
public final class RestartManager {

    /**
     * Tag utilisé pour l'identification des messages de journalisation (logs) de cette classe.
     */
    private static final String TAG = "RestartManager";

    /**
     * Délai laissé au démon root pour rendre Google Maps à l'écran principal avant d'arrêter
     * l'application, quand la carte de l'accueil est active.
     */
    private static final long MAPS_RELEASE_DELAY_MS = 1500;

    /**
     * Délai avant la relance de l'accueil, après l'arrêt du processus.
     */
    private static final long RELAUNCH_DELAY_MS = 600;

    private RestartManager() {
    }

    /**
     * Relance CarLauncher : rend Google Maps à l'écran principal (sinon il resterait sur un écran
     * virtuel disparu), programme la réouverture de l'accueil, puis arrête le processus.
     * À appeler depuis le thread principal.
     */
    public static void restartApp(@NonNull Context context) {
        Context app = context.getApplicationContext();
        MapsEmbed maps = MapsEmbed.get(app);
        boolean mapsActive = maps.isActive();
        maps.release();
        CarLog.i(TAG, "Redémarrage de l'application demandé");
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Intent intent = new Intent(app, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            PendingIntent pending = PendingIntent.getActivity(app, 0, intent,
                    PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            AlarmManager alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (alarms != null) {
                alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + RELAUNCH_DELAY_MS, pending);
            }
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(0);
        }, mapsActive ? MAPS_RELEASE_DELAY_MS : 300);
    }

    /**
     * Redémarre la tablette par le démon root (commande {@code reboot}).
     *
     * @param onFailed Appelé sur le thread principal si le démon root est injoignable.
     */
    public static void rebootTablet(@NonNull Runnable onFailed) {
        CarLog.i(TAG, "Redémarrage de la tablette demandé");
        Handler main = new Handler(Looper.getMainLooper());
        RootTcpClient.getInstance().send("reboot", () -> {
            CarLog.e(TAG, "Démon root injoignable : redémarrage de la tablette impossible");
            main.post(onFailed);
        });
    }
}
