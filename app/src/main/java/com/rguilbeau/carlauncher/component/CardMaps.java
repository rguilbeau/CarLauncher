package com.rguilbeau.carlauncher.component;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;
import com.rguilbeau.carlauncher.manager.maps.MapsEmbed;
import com.rguilbeau.carlauncher.utils.log.CarLog;

/**
 * Tuile Navigation (docs/maquette/NavTile.dc.html) : ouvre Google Maps.
 * <p>
 * Le guidage ne s'affiche plus ici : pendant un guidage, la carte elle-même remplace la colonne de
 * droite de l'accueil ({@link HomeRightColumn}). Carte désactivée dans les paramètres : pas de
 * guidage sur l'accueil.
 * </p>
 */
public class CardMaps extends FrameLayout implements View.OnClickListener {

    private static final String TAG = "CardMaps";

    private static final String MAPS_PACKAGE = "com.google.android.apps.maps";

    private final AccentManager.AccentListener accentListener;

    public CardMaps(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        LayoutInflater.from(context).inflate(R.layout.card_maps, this, true);

        ImageView imgNavigationIcon = findViewById(R.id.imgNavigationIcon);
        accentListener = color -> imgNavigationIcon.setImageTintList(ColorStateList.valueOf(color));

        findViewById(R.id.card_maps_root).setOnClickListener(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AccentManager.addListener(getContext(), accentListener);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AccentManager.removeListener(accentListener);
    }

    /**
     * Ouvre Google Maps en plein écran. Si Maps est dans l'écran virtuel de la carte de l'accueil,
     * c'est cette même instance qui est ramenée sur l'écran principal.
     */
    @Override
    public void onClick(View v) {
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
}
