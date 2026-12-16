package com.rguilbeau.carlauncher.service.notification;

import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * État du guidage Google Maps, tiré de sa notification de navigation par le {@link NotificationService}.
 * <p>
 * Contenu relevé sur l'autoradio (docs/poc-embedded-maps.md) : titre = distance avant la manœuvre
 * (parfois vide), texte = instruction (« vers Av. du Général Niessel »), sous-texte =
 * « 13 min · 6,8 km · Arrivée : 10:56 », grande icône = flèche de manœuvre. Pas de manœuvre suivante.
 * </p>
 * Les abonnés sont prévenus sur le thread principal ; l'état est gardé pour ceux qui s'abonnent
 * après coup (recréation de l'accueil en plein guidage).
 */
public final class MapsGuidance {

    /**
     * Instantané du guidage.
     */
    public static final class Snapshot {
        /** Aucun guidage. */
        public static final Snapshot NONE = new Snapshot(false, null, null, null, null, null, null);

        public final boolean navigating;
        /** Distance avant la manœuvre (« 300 m »), peut être vide. */
        @Nullable public final String distance;
        /** Instruction / rue de la manœuvre. */
        @Nullable public final String instruction;
        /** Temps restant (« 13 min »). */
        @Nullable public final String timeRemaining;
        /** Distance restante (« 6,8 km »). */
        @Nullable public final String distanceRemaining;
        /** Heure d'arrivée (« 10:56 »). */
        @Nullable public final String eta;
        /** Flèche de manœuvre (bitmap 36×36 fournie par Maps). */
        @Nullable public final Icon turnIcon;

        public Snapshot(boolean navigating, @Nullable String distance, @Nullable String instruction,
                        @Nullable String timeRemaining, @Nullable String distanceRemaining,
                        @Nullable String eta, @Nullable Icon turnIcon) {
            this.navigating = navigating;
            this.distance = distance;
            this.instruction = instruction;
            this.timeRemaining = timeRemaining;
            this.distanceRemaining = distanceRemaining;
            this.eta = eta;
            this.turnIcon = turnIcon;
        }
    }

    /**
     * Observateur du guidage.
     */
    public interface Listener {
        @MainThread
        void onGuidanceChanged(@NonNull Snapshot snapshot);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @NonNull
    private static Snapshot current = Snapshot.NONE;

    private MapsGuidance() {
    }

    @NonNull
    public static Snapshot get() {
        return current;
    }

    /**
     * Publie un nouvel état (depuis n'importe quel thread).
     */
    public static void publish(@NonNull Snapshot snapshot) {
        MAIN.post(() -> {
            current = snapshot;
            for (Listener listener : LISTENERS) {
                listener.onGuidanceChanged(snapshot);
            }
        });
    }

    /**
     * Abonne l'observateur et lui transmet aussitôt l'état courant.
     */
    @MainThread
    public static void addListener(@NonNull Listener listener) {
        LISTENERS.add(listener);
        listener.onGuidanceChanged(current);
    }

    @MainThread
    public static void removeListener(@NonNull Listener listener) {
        LISTENERS.remove(listener);
    }

    /**
     * Découpe le sous-texte de la notification (« 13 min · 6,8 km · Arrivée : 10:56 »).
     *
     * @return {temps restant, distance restante, heure d'arrivée}, ou null si le format n'est pas reconnu
     */
    @Nullable
    public static String[] parseSubText(@Nullable String subText) {
        if (subText == null) return null;
        String[] parts = subText.split(" · ");
        if (parts.length < 3) return null;
        String eta = parts[2].trim()
                .replaceAll("GMT\\+\\d+", "")
                .replaceAll("Arrivée\\s*:", "")
                .replace("ETA", "")
                .trim();
        return new String[]{parts[0].trim(), parts[1].trim(), eta};
    }
}
