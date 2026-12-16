package com.rguilbeau.carlauncher.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.utils.prefskey.PerfsKey;

import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Journaux de diagnostic du « bug de l'écran noir » (veille profonde de l'autoradio) : état du
 * firmware QF (contact, rétroéclairage, liaison MCU, phares, luminosité) aux moments clés, et au
 * démarrage la raison du démarrage et le temps écoulé depuis le dernier contact coupé.
 * <p>
 * Chaîne veille / réveil QF (lue dans hardware_dump/QF_Framework.apk) : le MCU signale le
 * contact, {@code DefaultMcuStateListener.onAccOnOffChange} diffuse {@link #ACTION_ACC_ON} /
 * {@link #ACTION_ACC_OFF}, endort ou réveille Android et éteint / rallume le rétroéclairage (au
 * réveil, seulement si {@code QFApi.getCurrentBacklight()} vaut 0).
 * </p>
 */
public final class PowerDiagnostics {

    private static final String TAG = "PowerDiag";

    /** Contact mis (diffusé par le framework QF). */
    public static final String ACTION_ACC_ON = "com.qf.action.ACC_ON";

    /** Contact coupé (diffusé par le framework QF). */
    public static final String ACTION_ACC_OFF = "com.qf.action.ACC_OFF";

    /** Phares allumés / éteints (diffusé par le framework QF, extra {@link #EXTRA_HEADLIGHT}). */
    public static final String ACTION_HEADLIGHT = "com.qf.action.headlight_state";

    /** Extra booléen de {@link #ACTION_HEADLIGHT}. */
    public static final String EXTRA_HEADLIGHT = "extra_headlight_state";

    /** Propriétés système QF utiles au diagnostic, journalisées par {@link #qfState}. */
    private static final String[] QF_PROPS = {
            "sys.qf.is.acc.on",           // contact vu par QF
            "sys.qf.is.backlight.open",   // rétroéclairage QF ouvert
            "sys.xl.backlight.percent",
            "sys.qf.poweroff.state",
            "sys.xl.mcuSeral.ok",         // liaison série avec le MCU
            "sys.qf.vehicle.headlight_state",
            "persist.sys.qf.brightness",
    };

    private PowerDiagnostics() {
    }

    /**
     * @return Une ligne « clé=valeur » de l'état QF et de la luminosité Android, pour les journaux.
     */
    public static String qfState(Context context) {
        StringBuilder sb = new StringBuilder();
        for (String prop : QF_PROPS) {
            sb.append(prop).append('=').append(getProp(prop)).append(' ');
        }
        sb.append("screen_brightness=")
                .append(Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1));
        return sb.toString();
    }

    /**
     * Contact mis ou coupé, reçu du framework QF : journalise l'état QF et mémorise l'heure (pour
     * {@link #logStartup}).
     */
    public static void onAcc(Context context, boolean on) {
        prefs(context).edit()
                .putLong(on ? PerfsKey.PowerDiagnostics.getLastAccOnAt() : PerfsKey.PowerDiagnostics.getLastAccOffAt(),
                        System.currentTimeMillis())
                .apply();
        CarLog.i(TAG, (on ? "Contact mis (QF ACC_ON)" : "Contact coupé (QF ACC_OFF)") + " : " + qfState(context));
    }

    /**
     * Au démarrage de l'application : raison du dernier démarrage d'Android, temps depuis ce
     * démarrage (hors veille et veille comprise), et derniers contacts coupé / mis connus.
     * Permet de distinguer un vrai démarrage à froid (arrêt complet par le MCU) d'un simple
     * redémarrage de l'application, et de savoir après combien de temps de veille.
     */
    public static void logStartup(Context context) {
        SharedPreferences prefs = prefs(context);
        CarLog.i(TAG, "Démarrage : raison=" + getProp("sys.boot.reason.last")
                + " allumée depuis " + duration(SystemClock.elapsedRealtime())
                + " (hors veille " + duration(SystemClock.uptimeMillis()) + ")"
                + ", dernier contact coupé " + when(prefs.getLong(PerfsKey.PowerDiagnostics.getLastAccOffAt(), 0))
                + ", dernier contact mis " + when(prefs.getLong(PerfsKey.PowerDiagnostics.getLastAccOnAt(), 0)));
        CarLog.i(TAG, "Historique des démarrages : " + getProp("persist.sys.boot.reason.history").replace('\n', ' '));
        CarLog.i(TAG, "Veille QF : use_sleep_mode=" + getProp("persist.sys.qf.use_sleep_mode")
                + " sleep_time=" + getProp("persist.sys.qf.sleep_time") + " ; " + qfState(context));
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PerfsKey.getPrefsName(), Context.MODE_PRIVATE);
    }

    /** Date murale lisible et ancienneté, ou « inconnu ». */
    private static String when(long wallMs) {
        if (wallMs <= 0) return "inconnu";
        String date = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE).format(new Date(wallMs));
        return date + " (il y a " + duration(System.currentTimeMillis() - wallMs) + ")";
    }

    /** Durée lisible : « 2 j 03 h 12 min », « 5 min 07 s »... */
    private static String duration(long ms) {
        if (ms < 0) return "?";
        long s = ms / 1000, m = s / 60, h = m / 60, d = h / 24;
        if (d > 0) return String.format(Locale.ROOT, "%d j %02d h %02d min", d, h % 24, m % 60);
        if (h > 0) return String.format(Locale.ROOT, "%d h %02d min", h, m % 60);
        return String.format(Locale.ROOT, "%d min %02d s", m, s % 60);
    }

    /** Lit une propriété système (API masquée, par réflexion) ; « ? » en cas d'échec. */
    private static String getProp(String key) {
        try {
            Method get = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
            String value = (String) get.invoke(null, key);
            return value == null || value.isEmpty() ? "-" : value;
        } catch (Exception e) {
            return "?";
        }
    }
}
