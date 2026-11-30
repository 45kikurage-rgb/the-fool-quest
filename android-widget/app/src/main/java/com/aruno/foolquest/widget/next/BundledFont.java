package com.aruno.foolquest.widget.next;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Applies the bundled Corporate Logo Rounded font (R.font.aru_widget_rounded)
 * to text the app itself draws. Widget RemoteViews layouts already name the
 * font in XML; activity screens and dialogs build their views in code, so
 * they opt in through the view factories and {@link #applyDialog}. The
 * themes also declare android:fontFamily, but factory-level application does
 * not depend on how a given platform build resolves theme fallbacks.
 * User decision 2026-11-30: every character the app shows uses this font.
 */
final class BundledFont {
    private BundledFont() {}

    static Typeface typeface(Context c) {
        return c.getResources().getFont(R.font.aru_widget_rounded);
    }

    static void apply(TextView view) {
        if (view != null) view.setTypeface(typeface(view.getContext()));
    }

    static void applyTree(View root) {
        if (root == null) return;
        if (root instanceof TextView) apply((TextView) root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) applyTree(group.getChildAt(i));
        }
    }

    /** Dialog internals (title, message, buttons, list rows, pickers) are
     * created by the framework, so walk the window once it is laid out. */
    static void applyDialog(AlertDialog dialog) {
        if (dialog == null || dialog.getWindow() == null) return;
        View decor = dialog.getWindow().getDecorView();
        decor.post(() -> applyTree(decor));
    }
}
