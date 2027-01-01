package com.aruno.foolquest.widget.next;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

/**
 * Human-readable canonical JSON export (code53 §9): aruno-result-canonical
 * v1 with SHA-256 checksum, no credentials. Import replaces the canonical
 * state through a replace_state op, so the server generation history
 * keeps the previous state.
 */
final class CanonicalExport {
    static final String FORMAT = "aruno-result-canonical";
    static final int LIMIT = 4_000_000;

    private CanonicalExport() {}

    static String encode(JSONObject state, long exportedAt) throws Exception {
        JSONObject body = new JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("exportedAt", exportedAt)
            .put("revision", CanonicalState.revision(state))
            .put("credentialsIncluded", false)
            .put("couponMonthlyNote", "Coupon月次は中央台帳（product_monthly_revenue）の値です")
            .put("state", CanonicalState.copy(state));
        String canonical = BackupFormat.canonical(body);
        JSONObject envelope = new JSONObject()
            .put("body", new JSONObject(canonical))
            .put("sha256", BackupFormat.sha(canonical));
        return envelope.toString(2);
    }

    /** Verify checksum and shape; returns the normalized state. */
    static JSONObject decode(String json) throws Exception {
        if (json.getBytes(StandardCharsets.UTF_8).length > LIMIT)
            throw new IllegalArgumentException("ファイルが大きすぎます");
        JSONObject envelope = new JSONObject(json);
        JSONObject body = envelope.getJSONObject("body");
        String canonical = BackupFormat.canonical(body);
        if (!BackupFormat.sha(canonical).equals(envelope.getString("sha256")))
            throw new BackupFormat.ChecksumMismatch();
        if (!FORMAT.equals(body.getString("format")) || body.getInt("version") != 1
                || body.optBoolean("credentialsIncluded", true))
            throw new IllegalArgumentException("未対応の書き出しファイルです");
        JSONObject state = CanonicalState.normalize(body.getJSONObject("state"));
        if (body.has("revision") && body.getLong("revision") != CanonicalState.revision(state))
            throw new IllegalArgumentException("版番号が一致しません");
        return state;
    }

    static String summary(JSONObject state) {
        return "月別：" + CanonicalState.months(state).length()
            + "／記録：" + CanonicalState.entries(state).length()
            + "／目標：" + CanonicalState.goals(state).length()
            + "／Coupon月次：" + CanonicalState.couponMonthly(state).length()
            + "／版：" + CanonicalState.revision(state);
    }
}
