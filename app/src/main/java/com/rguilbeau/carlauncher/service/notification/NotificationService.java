package com.rguilbeau.carlauncher.service.notification;

import android.app.Notification;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.Objects;

/**
 * Service d'écoute des notifications système.
 * <p>
 * Lit la notification de navigation de Google Maps et publie le guidage dans {@link MapsGuidance}
 * (carte de l'accueil). Sert aussi de composant d'authentification pour l'accès aux sessions
 * média (carte musique).
 * </p>
 */
public class NotificationService extends NotificationListenerService {

    /**
     * Tag utilisé pour l'identification des messages de journalisation (logs) de cette classe.
     */
    private static final String TAG = "NotificationService";

    /**
     * Nom de paquet officiel de l'application Google Maps.
     */
    private static final String MAPS_PACKAGE = "com.google.android.apps.maps";

    /**
     * Clé de la notification de guidage en cours (null hors guidage) : seule sa disparition met fin
     * au guidage, pas celle d'une autre notification de Maps.
     */
    @Nullable
    private String navigationKey;

    /**
     * Notification de guidage en cours (null hors guidage), pour l'arrêter depuis la carte.
     */
    @Nullable
    private static volatile Notification navigationNotification;

    /**
     * Dernière instruction de guidage reçue, pour ne journaliser qu'à chaque changement.
     */
    private String lastInstruction;

    /**
     * Connexion au système (démarrage, redémarrage de l'app) : reprend un guidage déjà en cours.
     */
    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            for (StatusBarNotification sbn : active) {
                onNotificationPosted(sbn);
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Unable to read active notifications", e);
        }
    }

    /**
     * Notification publiée ou mise à jour : publie le guidage si c'est celle de navigation de Maps.
     */
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (!MAPS_PACKAGE.equals(sbn.getPackageName())) return;

        Notification notification = sbn.getNotification();
        Bundle extras = notification.extras;
        if (extras == null) return;

        String title = text(extras, Notification.EXTRA_TITLE);
        String instruction = text(extras, Notification.EXTRA_TEXT);
        String[] trip = MapsGuidance.parseSubText(text(extras, Notification.EXTRA_SUB_TEXT));

        // Seule la notification de guidage porte le trajet (« 13 min · 6,8 km · Arrivée : 10:56 »)
        if (trip == null) return;

        if (!Objects.equals(instruction, lastInstruction)) {
            lastInstruction = instruction;
            CarLog.d(TAG, "Maps : titre=\"" + title + "\", texte=\"" + instruction + "\", trajet=" + String.join(" | ", trip));
        }

        navigationKey = sbn.getKey();
        navigationNotification = notification;
        Icon turnIcon = notification.getLargeIcon();
        MapsGuidance.publish(new MapsGuidance.Snapshot(true, title, instruction, trip[0], trip[1], trip[2], turnIcon));
    }

    /**
     * Notification supprimée : fin du guidage si c'est celle de navigation (arrivée, arrêt).
     */
    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (!MAPS_PACKAGE.equals(sbn.getPackageName())) return;
        if (navigationKey != null && !navigationKey.equals(sbn.getKey())) return;
        navigationKey = null;
        navigationNotification = null;
        lastInstruction = null;
        CarLog.i(TAG, "Maps : fin du guidage");
        MapsGuidance.publish(MapsGuidance.Snapshot.NONE);
    }

    /**
     * Arrête le guidage Maps par l'action de sa notification (seule action : « Quitter »).
     *
     * @return true si l'action a été envoyée
     */
    public static boolean stopNavigation() {
        Notification notification = navigationNotification;
        if (notification == null || notification.actions == null || notification.actions.length == 0) {
            CarLog.w(TAG, "Maps : aucune action pour arrêter le guidage");
            return false;
        }
        Notification.Action action = notification.actions[0];
        try {
            action.actionIntent.send();
            CarLog.i(TAG, "Maps : arrêt du guidage envoyé (action \"" + action.title + "\")");
            return true;
        } catch (Exception e) {
            CarLog.e(TAG, "Maps : échec de l'arrêt du guidage (action \"" + action.title + "\")", e);
            return false;
        }
    }

    @Nullable
    private static String text(Bundle extras, String key) {
        CharSequence chars = extras.getCharSequence(key);
        return chars != null ? chars.toString() : null;
    }
}
