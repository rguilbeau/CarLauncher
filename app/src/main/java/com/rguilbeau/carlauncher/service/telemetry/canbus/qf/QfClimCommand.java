package com.rguilbeau.carlauncher.service.telemetry.canbus.qf;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

import com.rguilbeau.carlauncher.utils.log.CarLog;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Commande A/C passée au boîtier CAN Hiworld par l'intermédiaire de l'appli QF ({@code com.qf.vehicle}),
 * exactement comme son propre interrupteur A/C.
 * <p>
 * En mode « (Remove) » (écran d'origine retiré), c'est le boîtier qui émet la trame 1ED (A/C)
 * vers le module clim : émettre 1ED nous-mêmes entrerait en conflit avec lui. Le boîtier se pilote
 * par liaison série, que seule l'appli QF tient ; elle expose pour cela un service ouvert aux autres
 * applis ({@code VehicleService}, interface AIDL {@value #DESCRIPTOR}, trouvée en décompilant
 * l'appli). On l'appelle par {@link IBinder#transact} sans copie de l'AIDL, sur
 * {@code forwardAcState(AcState)} : c'est l'appel que fait l'interrupteur A/C de l'appli QF
 * ({@code WindowAcControl} → {@code PeugeotDataController.forwardAcState}), qui envoie au boîtier la
 * commande clim {@code 0x3B}, sous-commande {@code 2}, avec la valeur {@code !mAc} : on passe donc
 * l'état <em>actuel</em> de l'A/C pour obtenir l'état inverse.
 * </p>
 * <p>
 * Ce qui ne marche pas (constaté en voiture le 2026-12-04) :
 * </p>
 * <ul>
 *     <li>le canal des commandes vocales ({@code action_CANBUS_COMMAND}) : pour l'A/C de la Peugeot,
 *     il envoie l'inverse de l'état demandé, donc rien ne change ;</li>
 *     <li>les transactions « trame brute » du service ({@code generateNullProtocal},
 *     {@code doCheckSumAndWriteData2Uart4CanBox}) : leur liaison série n'est jamais initialisée par
 *     l'appli QF ({@code AbsFeatureFactory.setUartAndProtocal} n'est appelé nulle part).</li>
 * </ul>
 * <p>
 * Sur un appareil sans l'appli QF (émulateur), la liaison au service échoue et la commande est
 * seulement journalisée.
 * </p>
 */
public final class QfClimCommand {

    private static final String TAG = "QfClimCommand";

    /** Paquet de l'appli CAN de QF. */
    static final String QF_VEHICLE_PACKAGE = "com.qf.vehicle";
    /** Action du service CAN de l'appli QF. */
    static final String ACTION_CAN_SERVICE = "com.qf.vehicle.service.ACTION_CAN_SERVICE";
    /** Descripteur de l'interface AIDL du service. */
    static final String DESCRIPTOR = "com.qf.vehicle.service.ICanBusServiceFeature";
    /** Code de transaction de {@code forwardAcState(AcState)} (ordre de l'AIDL de l'appli QF). */
    static final int TRANSACTION_FORWARD_AC_STATE = 23;

    /**
     * Champs de {@code com.qf.vehicle.entity.AcState}, dans l'ordre où son constructeur
     * {@code AcState(Parcel)} les relit : {@code b} octet (booléen 0/1 ou valeur), {@code f} float,
     * {@code s} chaîne, {@code i} int. Relevé dans l'appli QF décompilée (141 champs) ; son
     * {@code writeToParcel} écrit un champ de plus ({@code mFrontAirSupply}) que le service ne relit
     * pas, c'est donc bien l'ordre de lecture qui compte.
     */
    static final String AC_STATE_LAYOUT =
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbffssiibbbbbbbbbbbbbbbbbbbbbbbbbbffssbfbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbfsbb";
    /** Position de {@code mSettingType} (type de réglage modifié). */
    static final int AC_STATE_SETTING_TYPE_INDEX = 0;
    /** Position de {@code mAc} (état actuel de l'A/C). */
    static final int AC_STATE_AC_INDEX = 5;
    /** {@code mSettingType} de l'interrupteur A/C. */
    static final byte SETTING_TYPE_AC = 2;

    private static final Object LOCK = new Object();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private static IBinder binder;
    private static boolean binding;
    /** Commande en attente de la liaison au service (null = aucune). */
    private static Boolean pendingAcOn;

    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            Boolean pending;
            synchronized (LOCK) {
                binder = service;
                binding = false;
                pending = pendingAcOn;
                pendingAcOn = null;
            }
            CarLog.d(TAG, "Service CAN de l'appli QF connecté");
            if (pending != null) send(service, pending);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            synchronized (LOCK) {
                binder = null;
            }
            CarLog.w(TAG, "Service CAN de l'appli QF déconnecté");
        }
    };

    private QfClimCommand() {
    }

    /**
     * Demande d'allumer ou de couper l'A/C (compresseur). L'état affiché change quand le module
     * clim le confirme sur le bus (trame 1D0).
     *
     * @param context Contexte.
     * @param on      true pour autoriser l'A/C, false pour la couper.
     */
    public static void setAcOn(Context context, boolean on) {
        IBinder current;
        synchronized (LOCK) {
            current = binder;
            if (current == null || !current.isBinderAlive()) {
                binder = null;
                pendingAcOn = on;
                if (!binding) {
                    binding = bind(context.getApplicationContext());
                    if (!binding) pendingAcOn = null;
                }
                return;
            }
        }
        send(current, on);
    }

    private static boolean bind(Context context) {
        Intent intent = new Intent(ACTION_CAN_SERVICE).setPackage(QF_VEHICLE_PACKAGE);
        try {
            boolean ok = context.bindService(intent, CONNECTION, Context.BIND_AUTO_CREATE);
            if (!ok) CarLog.w(TAG, "Service CAN de l'appli QF introuvable : commande A/C ignorée");
            return ok;
        } catch (SecurityException e) {
            CarLog.e(TAG, "Liaison au service CAN de l'appli QF refusée", e);
            return false;
        }
    }

    private static void send(IBinder service, boolean on) {
        EXECUTOR.execute(() -> {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                writeAcState(data, !on);
                service.transact(TRANSACTION_FORWARD_AC_STATE, data, reply, 0);
                reply.readException();
                CarLog.d(TAG, "Commande A/C " + (on ? "ON" : "OFF") + " envoyée à l'appli QF");
            } catch (RemoteException | RuntimeException e) {
                CarLog.e(TAG, "Échec de la commande A/C", e);
            } finally {
                reply.recycle();
                data.recycle();
            }
        });
    }

    /**
     * Écrit un {@code AcState} « interrupteur A/C » : tous les champs à zéro (chaînes vides), sauf le
     * type de réglage et l'état actuel de l'A/C.
     *
     * @param parcel    Parcel de la transaction.
     * @param currentAc état actuel de l'A/C (l'appli QF envoie l'inverse au boîtier).
     */
    static void writeAcState(Parcel parcel, boolean currentAc) {
        parcel.writeInt(1); // AcState non nul
        for (int i = 0; i < AC_STATE_LAYOUT.length(); i++) {
            switch (AC_STATE_LAYOUT.charAt(i)) {
                case 'b':
                    byte value = 0;
                    if (i == AC_STATE_SETTING_TYPE_INDEX) value = SETTING_TYPE_AC;
                    else if (i == AC_STATE_AC_INDEX) value = (byte) (currentAc ? 1 : 0);
                    parcel.writeByte(value);
                    break;
                case 'f':
                    parcel.writeFloat(0f);
                    break;
                case 's':
                    parcel.writeString("");
                    break;
                case 'i':
                    parcel.writeInt(0);
                    break;
                default:
                    throw new IllegalStateException("Disposition AcState invalide");
            }
        }
    }
}
