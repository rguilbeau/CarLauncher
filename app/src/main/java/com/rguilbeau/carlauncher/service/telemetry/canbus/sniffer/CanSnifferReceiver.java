package com.rguilbeau.carlauncher.service.telemetry.canbus.sniffer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

/**
 * Pilotage du {@link CanSniffer} par adb, pour une séance de rétro-ingénierie guidée depuis le PC :
 * <pre>{@code
 * # Démarrer (apprentissage de 15 s par défaut, sans toucher à rien)
 * adb shell am broadcast -p com.rguilbeau.carlauncher -a com.rguilbeau.carlauncher.debug.sniffer.START --el learn_ms 15000
 *
 * # Poser un repère avant une action
 * adb shell am broadcast -p com.rguilbeau.carlauncher -a com.rguilbeau.carlauncher.debug.sniffer.MARK --es label temp_G_plus
 *
 * # Lire l'état courant d'ids (tous si absent)
 * adb shell am broadcast -p com.rguilbeau.carlauncher -a com.rguilbeau.carlauncher.debug.sniffer.SNAPSHOT --es ids 1D0,1E3
 *
 * # Arrêter (ferme le fichier de capture)
 * adb shell am broadcast -p com.rguilbeau.carlauncher -a com.rguilbeau.carlauncher.debug.sniffer.STOP
 *
 * # Suivre le flux en direct
 * adb logcat -s CanSniffer
 * }</pre>
 * Le sniffer ne fait qu'écouter le bus : aucune de ces commandes n'émet de trame.
 */
public class CanSnifferReceiver extends BroadcastReceiver {

    private static final String PREFIX = "com.rguilbeau.carlauncher.debug.sniffer.";
    private static final String ACTION_START = PREFIX + "START";
    private static final String ACTION_STOP = PREFIX + "STOP";
    private static final String ACTION_MARK = PREFIX + "MARK";
    private static final String ACTION_SNAPSHOT = PREFIX + "SNAPSHOT";

    /**
     * Enregistre le récepteur (exporté, pour recevoir les commandes envoyées par adb).
     */
    public static CanSnifferReceiver register(Context context) {
        CanSnifferReceiver receiver = new CanSnifferReceiver();
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_START);
        filter.addAction(ACTION_STOP);
        filter.addAction(ACTION_MARK);
        filter.addAction(ACTION_SNAPSHOT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        return receiver;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;

        switch (action) {
            case ACTION_START:
                CanSniffer.start(context, intent.getLongExtra("learn_ms", CanSniffer.DEFAULT_LEARN_MS));
                break;
            case ACTION_STOP:
                CanSniffer.stop();
                break;
            case ACTION_MARK: {
                String label = intent.getStringExtra("label");
                CanSniffer.mark(label != null ? label : "");
                break;
            }
            case ACTION_SNAPSHOT:
                CanSniffer.snapshot(intent.getStringExtra("ids"));
                break;
            default:
                break;
        }
    }
}
