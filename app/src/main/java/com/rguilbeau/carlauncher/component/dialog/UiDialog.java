package com.rguilbeau.carlauncher.component.dialog;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DimenRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.rguilbeau.carlauncher.R;
import com.rguilbeau.carlauncher.manager.AccentManager;

/**
 * Popup au style de la maquette : voile sur tout l'écran, carte arrondie centrée sous la bande
 * réservée à l'overlay Android, titre / sous-titre / message, contenu libre et boutons « pilule ».
 * <p>
 * Sert de base à toutes les popups de l'app (Paramètres, choix d'application, confirmations,
 * mise à jour, journaux) pour qu'elles partagent exactement la même présentation.
 * </p>
 */
public class UiDialog {

    /**
     * Apparence d'un bouton de la popup.
     */
    public enum ButtonStyle {
        /** Bouton principal, couleur d'accent. */
        PRIMARY,
        /** Bouton secondaire, gris. */
        SECONDARY,
        /** Action destructive (effacer, vider), rouge. */
        DANGER
    }

    /**
     * Largeur d'un bouton seul (aligné à droite), en dp.
     */
    private static final int SINGLE_BUTTON_WIDTH_DP = 180;

    private final Context context;
    private final Dialog dialog;
    private final View card;
    private final TextView title;
    private final TextView subtitle;
    private final TextView message;
    private final FrameLayout body;
    private final LinearLayout buttons;
    private final View closeButton;

    /**
     * Indique si un appui sur le voile (hors de la carte) ferme la popup.
     */
    private boolean cancelable = true;

    public UiDialog(@NonNull Context context) {
        this.context = context;
        this.dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);

        View root = LayoutInflater.from(context).inflate(R.layout.dialog_ui, null);
        dialog.setContentView(root);

        card = root.findViewById(R.id.dialogCard);
        title = root.findViewById(R.id.dialogTitle);
        subtitle = root.findViewById(R.id.dialogSubtitle);
        message = root.findViewById(R.id.dialogMessage);
        body = root.findViewById(R.id.dialogBody);
        buttons = root.findViewById(R.id.dialogButtons);
        closeButton = root.findViewById(R.id.dialogClose);

        root.setOnClickListener(v -> {
            if (cancelable) dismiss();
        });
        closeButton.setOnClickListener(v -> dismiss());

        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
    }

    public UiDialog setTitle(@NonNull CharSequence text) {
        title.setText(text);
        return this;
    }

    public UiDialog setSubtitle(@Nullable CharSequence text) {
        setOptionalText(subtitle, text);
        return this;
    }

    public UiDialog setMessage(@Nullable CharSequence text) {
        setOptionalText(message, text);
        return this;
    }

    /**
     * @return La zone de message, pour en changer la couleur ou le contenu après affichage.
     */
    public TextView getMessageView() {
        return message;
    }

    /**
     * Remplace le contenu libre de la popup (liste, pastilles, progression...).
     */
    public UiDialog setBody(@Nullable View view) {
        body.removeAllViews();
        if (view != null) body.addView(view);
        body.setVisibility(view != null ? View.VISIBLE : View.GONE);
        return this;
    }

    /**
     * Affiche le bouton rond de fermeture (×) dans l'en-tête.
     */
    public UiDialog showCloseButton() {
        closeButton.setVisibility(View.VISIBLE);
        return this;
    }

    /**
     * Affiche le bouton rond de retour (‹) à gauche du titre : ferme la popup puis exécute l'action
     * (rouvrir la popup précédente).
     */
    public UiDialog showBackButton(@NonNull Runnable onBack) {
        View back = card.findViewById(R.id.dialogBack);
        back.setVisibility(View.VISIBLE);
        back.setOnClickListener(v -> {
            dismiss();
            onBack.run();
        });
        return this;
    }

    /**
     * Masque ou réaffiche l'en-tête (titre, retour, fermeture) : contenu centré seul, comme
     * l'écran « Redémarrage… ».
     */
    public UiDialog setHeaderVisible(boolean visible) {
        card.findViewById(R.id.dialogHeader).setVisibility(visible ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) body.getLayoutParams();
        params.topMargin = visible ? dp(20) : 0;
        body.setLayoutParams(params);
        return this;
    }

    /**
     * Place un contrôle à droite du titre (ex : onglets Jour / Nuit).
     */
    public UiDialog setHeaderAccessory(@Nullable View view) {
        FrameLayout slot = card.findViewById(R.id.dialogHeaderEnd);
        slot.removeAllViews();
        if (view != null) slot.addView(view);
        slot.setVisibility(view != null ? View.VISIBLE : View.GONE);
        return this;
    }

    /**
     * @param widthRes Largeur de la carte (par défaut {@code ui_dialog_width}).
     */
    public UiDialog setWidth(@DimenRes int widthRes) {
        ViewGroup.LayoutParams params = card.getLayoutParams();
        params.width = context.getResources().getDimensionPixelSize(widthRes);
        card.setLayoutParams(params);
        return this;
    }

    /**
     * @param cancelable true si un appui hors de la carte ou la touche Retour ferment la popup.
     */
    public UiDialog setCancelable(boolean cancelable) {
        this.cancelable = cancelable;
        dialog.setCancelable(cancelable);
        return this;
    }

    public UiDialog setOnDismissListener(@Nullable Runnable listener) {
        dialog.setOnDismissListener(listener == null ? null : d -> listener.run());
        return this;
    }

    /**
     * Retire tous les boutons (ex : passage d'une étape de la mise à jour à la suivante).
     */
    public UiDialog clearButtons() {
        buttons.removeAllViews();
        buttons.setVisibility(View.GONE);
        return this;
    }

    /**
     * Ajoute un bouton en bas de la popup. Un bouton seul est aligné à droite ; plusieurs
     * boutons se partagent la largeur.
     *
     * @param label  Le libellé.
     * @param style  L'apparence.
     * @param action L'action ; la popup se ferme après l'action (null = simple fermeture).
     */
    public UiDialog addButton(@NonNull CharSequence label, @NonNull ButtonStyle style, @Nullable Runnable action) {
        TextView button = new TextView(context, null, 0, R.style.UiText_Button);
        button.setText(label);
        button.setBackgroundResource(R.drawable.bg_ui_accent_round);
        button.setForeground(ContextCompat.getDrawable(context, style == ButtonStyle.SECONDARY
                ? R.drawable.overlay_ui_pressed_round : R.drawable.overlay_ui_pressed_on_accent));
        button.setClickable(true);
        button.setFocusable(true);

        int background;
        int text;
        switch (style) {
            case PRIMARY:
                background = AccentManager.getColor(context);
                text = AccentManager.getOnColor(context);
                break;
            case DANGER:
                background = ContextCompat.getColor(context, R.color.ui_danger);
                text = ContextCompat.getColor(context, R.color.ui_text_on_accent);
                break;
            default:
                background = ContextCompat.getColor(context, R.color.ui_surface);
                text = ContextCompat.getColor(context, R.color.ui_text_primary);
                break;
        }
        button.setBackgroundTintList(ColorStateList.valueOf(background));
        button.setTextColor(text);
        button.setOnClickListener(v -> {
            if (action != null) action.run();
            dismiss();
        });

        buttons.addView(button);
        buttons.setVisibility(View.VISIBLE);
        layoutButtons();
        return this;
    }

    /**
     * Ajoute un bouton qui ne ferme pas la popup après son action.
     */
    public UiDialog addStickyButton(@NonNull CharSequence label, @NonNull ButtonStyle style, @NonNull Runnable action) {
        addButton(label, style, null);
        View button = buttons.getChildAt(buttons.getChildCount() - 1);
        button.setOnClickListener(v -> action.run());
        return this;
    }

    public void show() {
        Window window = dialog.getWindow();
        if (window != null) {
            // Garde le mode immersif de l'activité : la fenêtre n'est pas focusable pendant son
            // affichage (sinon les barres système réapparaissent), puis le redevient.
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            dialog.show();
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        } else {
            dialog.show();
        }
    }

    public void dismiss() {
        if (dialog.isShowing()) dialog.dismiss();
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    /**
     * Dimensionne les boutons : un seul bouton à largeur fixe aligné à droite, sinon largeur
     * partagée avec un espacement de 12dp.
     */
    private void layoutButtons() {
        int count = buttons.getChildCount();
        int height = context.getResources().getDimensionPixelSize(R.dimen.ui_button_height);
        int gap = dp(12);
        for (int i = 0; i < count; i++) {
            LinearLayout.LayoutParams params = count == 1
                    ? new LinearLayout.LayoutParams(dp(SINGLE_BUTTON_WIDTH_DP), height)
                    : new LinearLayout.LayoutParams(0, height, 1f);
            if (i > 0) params.setMarginStart(gap);
            buttons.getChildAt(i).setLayoutParams(params);
        }
    }

    private void setOptionalText(TextView view, @Nullable CharSequence text) {
        boolean visible = text != null && text.length() > 0;
        view.setText(visible ? text : "");
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
