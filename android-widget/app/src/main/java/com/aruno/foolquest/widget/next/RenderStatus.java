package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Item 4-4: widget render failures were previously swallowed by
 * catch-and-ignore blocks, so a broken render looked exactly like a
 * healthy one. The latest failure is now recorded in a small dedicated
 * store (kept out of the backed-up preferences) and shown on the
 * management screen; the next successful render of the same component
 * clears it.
 */
final class RenderStatus {
    private static final String PREFS = "widget_render_status";
    private RenderStatus() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static void recordFailure(Context c, String where, RuntimeException e) {
        android.util.Log.e("AruMyBest", where + " failed", e);
        try {
            prefs(c).edit().putString("where", where)
                .putString("error", String.valueOf(e))
                .putLong("at", System.currentTimeMillis()).apply();
        } catch (RuntimeException ignored) { /* Status must never break rendering. */ }
    }

    static void recordSuccess(Context c, String where) {
        try {
            SharedPreferences p = prefs(c);
            if (where.equals(p.getString("where", ""))) p.edit().remove("where").remove("error").remove("at").apply();
        } catch (RuntimeException ignored) { }
    }

    /** One display line for the management screen, or "" when healthy. */
    static String latest(Context c) {
        try {
            SharedPreferences p = prefs(c);
            String where = p.getString("where", "");
            if (where.isEmpty()) return "";
            return "描画に失敗しました：" + where + "（"
                + RevenueMath.date("MM/dd HH:mm", p.getLong("at", 0)) + "）。"
                + "ホーム画面の表示が古いままの可能性があります。";
        } catch (RuntimeException ignored) { return ""; }
    }
}
