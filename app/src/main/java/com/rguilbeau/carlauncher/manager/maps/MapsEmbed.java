package com.rguilbeau.carlauncher.manager.maps;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.manager.HomeVisibility;
import com.rguilbeau.carlauncher.utils.log.CarLog;
import com.rguilbeau.carlauncher.utils.root.RootTcpClient;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Carte Google Maps sur l'accueil : la vraie application Maps tourne dans un écran virtuel
 * ({@link VirtualDisplay}) dont l'image est affichée par la zone carte de l'accueil
 * ({@code component/CardMapsZone}). Le démon root ({@code RootDaemon}) y déplace la tâche Maps et
 * injecte le tactile. Résultats et pièges du firmware QF : docs/poc-embedded-maps.md.
 * <p>
 * L'écran virtuel est global au processus : il survit à la recréation de l'accueil (sa destruction
 * avec Maps dessus renverrait Maps sur l'écran 0, parfois sans fenêtre jusqu'à un force-stop). La
 * zone lui redonne simplement sa surface. Quand la carte est cachée (hors guidage), la surface est
 * débranchée : Maps ne dessine plus (~1 % CPU). Elle est rebranchée avant tout déplacement de la
 * tâche, car un déplacement vers un écran virtuel éteint donne un écran noir.
 * </p>
 * Tout se passe sur le thread principal.
 */
public final class MapsEmbed {

    private static final String TAG = "MapsEmbed";

    /**
     * État de la carte, affiché par la zone (docs/maquette/CarteEtats.dc.html).
     */
    public enum State {
        /** Pas d'écran virtuel (carte désactivée ou zone pas encore affichée). */
        OFF,
        /** Maps est en train d'être posé sur l'écran virtuel (≈ 2,5 s à froid). */
        LOADING,
        /** Maps est affiché dans la zone. */
        READY,
        /** Démon injoignable ou Maps introuvable : bouton Relancer. */
        UNAVAILABLE
    }

    /**
     * Observateur de l'état (thread principal).
     */
    public interface Listener {
        void onMapsStateChanged(@NonNull State state);
    }

    /**
     * Rognage autour de la zone à 120 dpi (px, gauche/haut/droite/bas), proportionnel à la densité.
     * Aucun : Maps s'affiche en entier, avec son propre bandeau de guidage (le rognage décalait la
     * carte de façon déroutante).
     */
    private static final int[] CROP_AT_120_DPI = {0, 0, 0, 0};

    /** Délai avant de reposer Maps dans la zone au retour sur l'accueil (POC : 500 ms). */
    private static final long EMBED_DELAY_MS = 500;
    /** Temps laissé à Maps pour dessiner sa carte une fois posé sur l'écran virtuel. */
    private static final long READY_DELAY_MS = 1500;
    /** Sans réponse du démon au bout de ce délai, la carte est déclarée indisponible. */
    private static final long EMBED_TIMEOUT_MS = 15_000;
    /** Carte cachée : surface débranchée après ce délai (laisse le démon finir ses commandes). */
    private static final long PARK_DELAY_MS = 3000;
    /** Rend le focus à l'écran principal après un geste sur la carte (touche Retour). */
    private static final long FOCUS_RESTORE_DELAY_MS = 250;
    /** Point de l'accueil, sans rien de cliquable, touché pour rendre le focus à l'écran 0. */
    private static final int FOCUS_X = 640;
    private static final int FOCUS_Y = 714;

    private static MapsEmbed instance;

    private final Context appContext;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    @Nullable private VirtualDisplay virtualDisplay;
    private int displayId = -1;
    @Nullable private Surface surface;
    /** Zone de l'accueil (référence faible : l'accueil peut être recréé, ce singleton reste). */
    private java.lang.ref.WeakReference<View> zone = new java.lang.ref.WeakReference<>(null);
    private int width;
    private int height;

    private boolean zoneShown;
    private boolean parked;
    private boolean awaitingReply;
    @NonNull private State state = State.OFF;

    private final Runnable parkTask = this::parkIfHidden;
    private final Runnable timeoutTask = () -> {
        awaitingReply = false;
        if (state == State.LOADING) {
            CarLog.w(TAG, "No answer from root daemon, map unavailable");
            setState(State.UNAVAILABLE);
        }
    };
    private final Runnable readyTask = () -> {
        if (state == State.LOADING) setState(State.READY);
    };
    private final Runnable focusTask = MapsEmbed::restoreMainDisplayFocus;

    private MapsEmbed(Context context) {
        appContext = context.getApplicationContext();
        RootTcpClient.getInstance().setListener(new RootTcpClient.Listener() {
            @Override
            public void onReply(String line) {
                handler.post(() -> onDaemonReply(line));
            }

            @Override
            public void onUnreachable() {
                handler.post(() -> {
                    awaitingReply = false;
                    handler.removeCallbacks(timeoutTask);
                    if (virtualDisplay != null) setState(State.UNAVAILABLE);
                });
            }
        });
    }

    @MainThread
    public static MapsEmbed get(@NonNull Context context) {
        if (instance == null) instance = new MapsEmbed(context);
        return instance;
    }

    /**
     * Rognage (px) à appliquer autour de la zone pour une densité donnée.
     */
    @NonNull
    public static int[] cropFor(int dpi) {
        int[] crop = new int[4];
        for (int i = 0; i < 4; i++) crop[i] = Math.round(CROP_AT_120_DPI[i] * dpi / 120f);
        return crop;
    }

    @NonNull
    public State getState() {
        return state;
    }

    /** @return true si l'écran virtuel existe (Maps est censé y être). */
    public boolean isActive() {
        return virtualDisplay != null;
    }

    public void addListener(@NonNull Listener listener) {
        listeners.add(listener);
        listener.onMapsStateChanged(state);
    }

    public void removeListener(@NonNull Listener listener) {
        listeners.remove(listener);
    }

    // ---------------------------------------------------------------------------------------------
    // Surface fournie par la zone
    // ---------------------------------------------------------------------------------------------

    /**
     * La zone a une surface (création ou nouvelle taille) : crée l'écran virtuel la première fois,
     * sinon lui redonne la surface et sa taille.
     *
     * @param zoneView la zone, pour placer Maps à ses coordonnées au démarrage à froid
     */
    public void onSurfaceAvailable(@NonNull Surface newSurface, int w, int h, @NonNull View zoneView) {
        if (!MapsSettings.isEnabled(appContext) || w <= 0 || h <= 0) return;
        int dpi = MapsSettings.getDpi(appContext);
        boolean resized = w != width || h != height;
        surface = newSurface;
        zone = new java.lang.ref.WeakReference<>(zoneView);
        width = w;
        height = h;

        if (virtualDisplay == null) {
            DisplayManager dm = (DisplayManager) appContext.getSystemService(Context.DISPLAY_SERVICE);
            try {
                virtualDisplay = dm.createVirtualDisplay("CarLauncherMaps", w, h, dpi, newSurface,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            } catch (Exception e) {
                CarLog.e(TAG, "createVirtualDisplay failed", e);
                setState(State.UNAVAILABLE);
                return;
            }
            displayId = virtualDisplay.getDisplay().getDisplayId();
            parked = false;
            CarLog.i(TAG, "VirtualDisplay created: id=" + displayId + " " + w + "x" + h + " dpi=" + dpi);
            setState(State.LOADING);
            sendEmbed(embedCommand());
            return;
        }

        virtualDisplay.resize(w, h, dpi);
        if (!parked || zoneShown) {
            virtualDisplay.setSurface(newSurface);
            parked = false;
        }
        if (resized) {
            // Nouvelle taille (densité changée) : la tâche Maps garde ses anciennes bornes
            handler.postDelayed(() -> sendEmbed("EMBED_IF"), 300);
        }
        if (!zoneShown) schedulePark();
    }

    /**
     * La surface de la zone disparaît (accueil détruit, écran éteint) : l'écran virtuel est gardé.
     */
    public void onSurfaceDestroyed() {
        surface = null;
        if (virtualDisplay != null) {
            virtualDisplay.setSurface(null);
            CarLog.d(TAG, "VirtualDisplay surface detached (display kept)");
        }
    }

    /**
     * Carte affichée (guidage) ou cachée.
     */
    public void setZoneShown(boolean shown) {
        zoneShown = shown;
        handler.removeCallbacks(parkTask);
        if (shown) {
            unpark();
            // Maps absent (démarrage sans guidage) : on le lance maintenant que la zone est visible.
            // Seulement accueil affiché : un guidage lancé depuis Maps en plein écran y reste jusqu'à la
            // touche Accueil (onHomeResumed fera l'EMBED). Sinon Maps était arraché du plein écran, et
            // ce déplacement à chaud pouvait laisser la zone noire (séance du 2026-12-16).
            if (virtualDisplay != null && state != State.READY && !awaitingReply && HomeVisibility.isVisible()) {
                sendEmbed("EMBED");
            }
        } else {
            schedulePark();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Commandes
    // ---------------------------------------------------------------------------------------------

    /**
     * Retour sur l'accueil (touche Accueil) : si Maps est passé en plein écran, il revient dans la zone.
     * EMBED relance aussi Maps s'il a été fermé entre-temps.
     */
    public void onHomeResumed() {
        if (virtualDisplay == null) return;
        handler.postDelayed(() -> sendEmbed(embedCommand()), EMBED_DELAY_MS);
    }

    /** Maps en plein écran sur l'écran principal (même instance). */
    public void fullscreen() {
        CarLog.i(TAG, "Fullscreen requested");
        root("FULL");
    }

    /** Bouton « Relancer » : force-stop de Maps puis nouveau démarrage dans la zone. */
    public void relaunch() {
        if (virtualDisplay == null) return;
        CarLog.i(TAG, "Relaunch requested");
        setState(State.LOADING);
        sendEmbed("RELAUNCH");
    }

    /**
     * Ramène Maps sur l'écran principal puis détruit l'écran virtuel (carte désactivée, mise à jour
     * de l'app).
     */
    public void release() {
        if (virtualDisplay == null) return;
        CarLog.i(TAG, "Releasing Maps to main display");
        root("RELEASE");
        VirtualDisplay vd = virtualDisplay;
        virtualDisplay = null;
        displayId = -1;
        handler.removeCallbacksAndMessages(null);
        awaitingReply = false;
        setState(State.OFF);
        // Laisse au démon le temps de déplacer Maps avant de détruire l'écran
        handler.postDelayed(vd::release, 2000);
    }

    /**
     * Transmet un geste de la zone à l'écran virtuel (coordonnées locales à la surface).
     * Format : TOUCH|displayId|action|downTime|eventTime|pointerCount|x0,y0,id0;x1,y1,id1...
     */
    public void sendTouch(@NonNull MotionEvent event) {
        if (displayId < 0) return;
        handler.removeCallbacks(focusTask);
        // getAction() garde l'index du doigt (POINTER_DOWN / POINTER_UP du zoom à deux doigts)
        RootTcpClient.getInstance().send(touchPayload(displayId, event.getAction(), event.getDownTime(), event.getEventTime(), event));
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            handler.postDelayed(focusTask, FOCUS_RESTORE_DELAY_MS);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Interne
    // ---------------------------------------------------------------------------------------------

    /**
     * EMBED (lance Maps s'il ne tourne pas) seulement si la carte est affichée : hors guidage, un
     * démarrage à froid ferait apparaître la fenêtre de Maps sur l'accueil le temps de la déplacer
     * (au démarrage de la tablette). EMBED_IF ne fait que reprendre un Maps déjà lancé.
     */
    private String embedCommand() {
        return zoneShown ? "EMBED" : "EMBED_IF";
    }

    private void sendEmbed(String command) {
        if (virtualDisplay == null) return;
        unpark();
        Rect b = zoneRestBounds();
        root(command + "|" + displayId + "|" + width + "|" + height + "|" + b.left + "|" + b.top + "|" + b.right + "|" + b.bottom);
        awaitingReply = true;
        handler.removeCallbacks(timeoutTask);
        handler.postDelayed(timeoutTask, EMBED_TIMEOUT_MS);
    }

    private void onDaemonReply(String line) {
        CarLog.d(TAG, "Daemon: " + line);
        if (line.equals("EMBED_OK")) {
            awaitingReply = false;
            handler.removeCallbacks(timeoutTask);
            if (state != State.READY) {
                setState(State.LOADING);
                handler.removeCallbacks(readyTask);
                handler.postDelayed(readyTask, READY_DELAY_MS);
            }
            schedulePark();
        } else if (line.equals("EMBED_NOMAPS")) {
            awaitingReply = false;
            handler.removeCallbacks(timeoutTask);
            // Hors guidage, Maps absent est normal : il sera lancé à l'affichage de la carte
            setState(zoneShown ? State.UNAVAILABLE : State.OFF);
        }
    }

    /**
     * Bornes de la zone à l'écran, sans la translation de l'animation (au repos, carte affichée).
     * Le démon y pose la fenêtre de Maps au démarrage à froid, avant de la déplacer.
     */
    private Rect zoneRestBounds() {
        View z = zone.get();
        if (z == null || !z.isAttachedToWindow()) return new Rect();
        int[] p = new int[2];
        z.getLocationOnScreen(p);
        int left = p[0] - Math.round(z.getTranslationX());
        int top = p[1] - Math.round(z.getTranslationY());
        return new Rect(left, top, left + z.getWidth(), top + z.getHeight());
    }

    private void unpark() {
        handler.removeCallbacks(parkTask);
        if (parked && virtualDisplay != null && surface != null && surface.isValid()) {
            virtualDisplay.setSurface(surface);
            parked = false;
            CarLog.d(TAG, "VirtualDisplay surface plugged back");
        }
    }

    private void schedulePark() {
        handler.removeCallbacks(parkTask);
        if (!zoneShown) handler.postDelayed(parkTask, PARK_DELAY_MS);
    }

    private void parkIfHidden() {
        if (zoneShown || awaitingReply || parked || virtualDisplay == null) {
            if (awaitingReply) schedulePark();
            return;
        }
        virtualDisplay.setSurface(null);
        parked = true;
        CarLog.d(TAG, "Map hidden: VirtualDisplay surface unplugged");
    }

    private void setState(@NonNull State newState) {
        if (state == newState) return;
        state = newState;
        CarLog.i(TAG, "State " + newState);
        for (Listener listener : listeners) {
            listener.onMapsStateChanged(newState);
        }
    }

    /**
     * Rend le focus (touche Retour) à l'écran principal : après un geste sur la carte, le focus suit
     * l'écran virtuel et Retour agirait sur Maps. Un appui annulé aussitôt sur un coin vide de
     * l'accueil le ramène sur l'écran 0 sans rien déclencher.
     */
    private static void restoreMainDisplayFocus() {
        long t = SystemClock.uptimeMillis();
        String pointer = FOCUS_X + "," + FOCUS_Y + ",0";
        RootTcpClient.getInstance().send(String.format(Locale.US, "TOUCH|0|%d|%d|%d|1|%s", MotionEvent.ACTION_DOWN, t, t, pointer));
        RootTcpClient.getInstance().send(String.format(Locale.US, "TOUCH|0|%d|%d|%d|1|%s", MotionEvent.ACTION_CANCEL, t, t + 1, pointer));
    }

    private static String touchPayload(int targetDisplayId, int action, long downTime, long eventTime, MotionEvent event) {
        int count = event.getPointerCount();
        StringBuilder ptrs = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) ptrs.append(';');
            ptrs.append(event.getX(i)).append(',').append(event.getY(i)).append(',').append(event.getPointerId(i));
        }
        return String.format(Locale.US, "TOUCH|%d|%d|%d|%d|%d|%s", targetDisplayId, action, downTime, eventTime, count, ptrs);
    }

    private static void root(String command) {
        CarLog.d(TAG, "-> root: " + command);
        RootTcpClient.getInstance().send(command);
    }
}
