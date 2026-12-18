package com.rguilbeau.carlauncher.component;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.maps.MapsEmbed;
import com.rguilbeau.carlauncher.service.notification.MapsGuidance;
import com.rguilbeau.carlauncher.utils.log.CarLog;

/**
 * Tuile Navigation (docs/maquette/NavTile.dc.html).
 * <p>
 * Hors guidage : « Navigation / Lancer le GPS », ouvre Google Maps. En guidage, elle n'est visible
 * que si la carte n'est pas sur l'accueil (masquée pour ce guidage, ou désactivée dans les
 * paramètres) : elle affiche alors la manœuvre (flèche, distance, rue, arrivée), et un appui rouvre
 * la carte masquée (docs/maquette/AccueilCarteMasquee.dc.html).
 * </p>
 */
public class CardMaps extends FrameLayout implements View.OnClickListener, MapsGuidance.Listener {

    private static final String TAG = "CardMaps";

    private static final String MAPS_PACKAGE = "com.google.android.apps.maps";

    private final View layoutIdle;
    private final View layoutDirection;
    private final ImageView imageViewDirection;
    private final TextView txtDirection;
    private final TextView txtStreet;
    private final TextView txtDescription;

    private final AccentManager.AccentListener accentListener;

    public CardMaps(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.card_maps, this, true);

        layoutIdle = findViewById(R.id.layoutIdle);
        layoutDirection = findViewById(R.id.layoutDirection);
        imageViewDirection = findViewById(R.id.imageViewDirection);
        txtDirection = findViewById(R.id.txtDirection);
        txtStreet = findViewById(R.id.txtStreet);
        txtDescription = findViewById(R.id.txtDescription);

        ImageView imgNavigationIcon = findViewById(R.id.imgNavigationIcon);
        accentListener = color -> {
            ColorStateList tint = ColorStateList.valueOf(color);
            imgNavigationIcon.setImageTintList(tint);
            imageViewDirection.setImageTintList(tint);
        };

        findViewById(R.id.card_maps_root).setOnClickListener(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AccentManager.addListener(getContext(), accentListener);
        MapsGuidance.addListener(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AccentManager.removeListener(accentListener);
        MapsGuidance.removeListener(this);
    }

    @Override
    public void onGuidanceChanged(@NonNull MapsGuidance.Snapshot g) {
        if (!g.navigating) {
            layoutDirection.setVisibility(GONE);
            layoutIdle.setVisibility(VISIBLE);
            return;
        }
        layoutIdle.setVisibility(GONE);
        layoutDirection.setVisibility(VISIBLE);
        setTextOrHide(txtDirection, g.distance);
        setTextOrHide(txtStreet, g.instruction);
        setTextOrHide(txtDescription, formatArrival(g.eta, g.timeRemaining));
        if (g.turnIcon != null) {
            imageViewDirection.setImageIcon(g.turnIcon);
        } else {
            imageViewDirection.setImageResource(R.drawable.ic_ui_navigation);
        }
    }

    /**
     * Ligne d'arrivée de la maquette (« Arrivée 18:42 · 12 min »), sans les informations absentes.
     */
    @Nullable
    private static String formatArrival(@Nullable String eta, @Nullable String timeRemaining) {
        boolean hasEta = eta != null && !eta.isEmpty();
        boolean hasTime = timeRemaining != null && !timeRemaining.isEmpty();
        if (hasEta && hasTime) return "Arrivée " + eta + " · " + timeRemaining;
        if (hasEta) return "Arrivée " + eta;
        if (hasTime) return timeRemaining;
        return null;
    }

    private static void setTextOrHide(TextView view, @Nullable String text) {
        boolean visible = text != null && !text.isEmpty();
        view.setText(visible ? text : "");
        view.setVisibility(visible ? VISIBLE : GONE);
    }

    /**
     * Carte masquée pour ce guidage : la rouvre sur l'accueil. Sinon, ouvre Google Maps en plein
     * écran ; si Maps est dans l'écran virtuel de la carte, c'est cette même instance qui est
     * ramenée sur l'écran principal.
     */
    @Override
    public void onClick(View v) {
        HomeRightColumn column = findColumn();
        if (column != null && column.reopenMap()) return;

        MapsEmbed embed = MapsEmbed.get(getContext());
        if (embed.isActive() && embed.getState() != MapsEmbed.State.UNAVAILABLE) {
            embed.fullscreen();
            return;
        }
        try {
            Intent launchIntent = getContext().getPackageManager().getLaunchIntentForPackage(MAPS_PACKAGE);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(launchIntent);
            } else {
                CarLog.e(TAG, "Unable to open Google Maps: app is not installed.");
            }
        } catch (Exception e) {
            CarLog.e(TAG, "Error launching Google Maps: " + e.getMessage());
        }
    }

    @Nullable
    private HomeRightColumn findColumn() {
        for (ViewParent p = getParent(); p != null; p = p.getParent()) {
            if (p instanceof HomeRightColumn) return (HomeRightColumn) p;
        }
        return null;
    }
}
