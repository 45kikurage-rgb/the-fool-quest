package com.aruno.foolquest.widget.next;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The one conversion layer between the app-internal op form (camelCase,
 * map-shaped state, queued as-is in resultCacheV1) and the ledger wire
 * contract (snake_case, row arrays). ResultSyncCore runs every request
 * through here immediately before sending, so ops queued by older builds
 * are converted at send time too; the queue itself stays internal.
 *
 * Ledger contract (aruno-consolidated-ledger src/result.mjs):
 *   upsert_tiktok_month {month,tiktok_csv_amount,file_name,entry_count,
 *     source,csv_covered_through,csv_daily_complete,daily:[{date,amount}]}
 *     all keys required, unknown is explicit null, source is one of
 *     csv|manual-only|widget-original, file_name null or non-blank,
 *     csv_daily_complete requires csv_covered_through.
 *   add_entry    {id,kind,date,category,amount}  (no entry wrapper,
 *     category null unless loss)
 *   update_entry {id,date,category,amount}       (all fields required;
 *     missing fields are completed from the current state, which already
 *     has the op applied locally, so the completed row is the final row)
 *   delete_entry {id}
 *   set_goal     {month,coupon_goal,tiktok_goal}
 *   migrate / replace_state {months:[row],entries:[row],goals:[row]}
 *     single op only; couponMonthly is ledger-owned and never sent.
 *   restore_revision {revision}
 * Conversion is deterministic (sorted keys, no clock): resending the same
 * request_id after a lost response produces byte-identical content, so
 * the ledger idempotency check sees a duplicate, not a conflict.
 * The shared sample is tests/contract-fixture.json (identical copy in
 * the ledger repo, test/contract-fixture.json).
 */
final class ResultWire {
    private ResultWire() {}

    static JSONArray toLedgerOps(JSONArray internalOps, JSONObject currentState)
            throws Exception {
        JSONArray out = new JSONArray();
        for (int i = 0; i < internalOps.length(); i++)
            out.put(toLedgerOp(internalOps.getJSONObject(i), currentState));
        return out;
    }

    private static JSONObject toLedgerOp(JSONObject op, JSONObject state) throws Exception {
        String type = op.getString("type");
        JSONObject out = new JSONObject();
        if (op.has("op_id")) out.put("op_id", wireId(op.getString("op_id")));
        out.put("type", type);
        switch (type) {
            case "upsert_tiktok_month":
                putMonthRow(out, op.getString("month"), op);
                break;
            case "add_entry": {
                JSONObject entry = op.getJSONObject("entry");
                out.put("id", wireId(entry.getString("id")));
                out.put("kind", entry.getString("kind"));
                requireRangeDate(entry.getString("date"));
                out.put("date", entry.getString("date"));
                putCategory(out, entry);
                out.put("amount", entry.getLong("amount"));
                break;
            }
            case "update_entry": {
                String id = op.getString("id");
                JSONObject current = findEntry(state, id);
                if (current == null)
                    throw new IllegalArgumentException(
                        "更新対象の履歴が端末の控えにありません：" + id);
                out.put("id", wireId(id));
                requireRangeDate(op.optString("date", current.getString("date")));
                out.put("date", op.optString("date", current.getString("date")));
                JSONObject merged = new JSONObject(current.toString());
                if (op.has("category")) merged.put("category", op.getString("category"));
                putCategory(out, merged);
                out.put("amount", op.has("amount")
                    ? op.getLong("amount") : current.getLong("amount"));
                break;
            }
            case "delete_entry":
                out.put("id", wireId(op.getString("id")));
                break;
            case "set_goal":
                requireRangeMonth(op.getString("month"));
                out.put("month", op.getString("month"));
                out.put("coupon_goal", op.getLong("coupon"));
                out.put("tiktok_goal", op.getLong("tiktok"));
                break;
            case "migrate":
            case "replace_state": {
                JSONObject incoming = op.getJSONObject("state");
                out.put("months", monthRows(CanonicalState.months(incoming)));
                out.put("entries", entryRows(CanonicalState.entries(incoming)));
                out.put("goals", goalRows(CanonicalState.goals(incoming)));
                // couponMonthly deliberately not sent: the ledger owns it.
                break;
            }
            case "restore_revision":
                out.put("revision", op.getLong("revision"));
                break;
            default:
                throw new IllegalArgumentException("未対応の操作です：" + type);
        }
        return out;
    }

    private static JSONObject findEntry(JSONObject state, String id) {
        if (state == null) return null;
        JSONArray entries = CanonicalState.entries(state);
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = entries.optJSONObject(i);
            if (e != null && id.equals(e.optString("id"))) return e;
        }
        return null;
    }

    private static void putCategory(JSONObject out, JSONObject entry) throws Exception {
        if ("loss".equals(entry.optString("kind")))
            out.put("category", entry.getString("category"));
        else
            out.put("category", JSONObject.NULL);
    }

    private static JSONArray monthRows(JSONObject months) throws Exception {
        JSONArray rows = new JSONArray();
        for (String month : CanonicalState.sortedKeys(months)) {
            JSONObject row = new JSONObject().put("month", month);
            putMonthRow(row, month, months.getJSONObject(month));
            rows.put(row);
        }
        return rows;
    }

    /** Fill the ledger month-row fields from an internal month record. */
    private static void putMonthRow(JSONObject out, String month, JSONObject rec)
            throws Exception {
        requireRangeMonth(month);
        out.put("month", month);
        if (rec.has("tiktokCsv") && !rec.isNull("tiktokCsv"))
            out.put("tiktok_csv_amount", rec.getLong("tiktokCsv"));
        else
            out.put("tiktok_csv_amount", JSONObject.NULL);
        out.put("file_name", fileName(rec.optString("fileName", "")));
        int entryCount = rec.optInt("entryCount", 0);
        if (entryCount >= 0) out.put("entry_count", entryCount);
        else out.put("entry_count", JSONObject.NULL);
        out.put("source", source(rec));
        JSONObject dailyMap = rec.optJSONObject("daily");
        JSONArray daily = new JSONArray();
        String maxDaily = null;
        if (dailyMap != null) for (String date : CanonicalState.sortedKeys(dailyMap)) {
            daily.put(new JSONObject().put("date", date)
                .put("amount", dailyMap.getLong(date)));
            maxDaily = date;
        }
        String covered = rec.optString("csvCoveredThrough", "");
        boolean complete = rec.optBoolean("csvDailyComplete", false);
        if (complete && covered.isEmpty()) {
            if (maxDaily != null) {
                // Daily rows are complete through at least the last
                // revenue day; absent days up to it are confirmed zero.
                covered = maxDaily;
            } else {
                // No coverage date and no daily rows: keep the month
                // total, drop the completeness claim (display unchanged).
                complete = false;
            }
        }
        if (covered.isEmpty()) out.put("csv_covered_through", JSONObject.NULL);
        else out.put("csv_covered_through", covered);
        out.put("csv_daily_complete", complete);
        out.put("daily", daily);
    }

    /**
     * Ledger file_name is null or a non-blank string of at most 255
     * chars without control characters or URL-like text. The internal
     * form uses "" for "no file" (manual-only months).
     */
    private static Object fileName(String raw) {
        if (raw == null) return JSONObject.NULL;
        String name = raw.replaceAll("[\\x00-\\x1f\\x7f]", "").trim();
        if (name.isEmpty()) return JSONObject.NULL;
        if (name.length() > 255) name = name.substring(0, 255).trim();
        if (name.isEmpty()) return JSONObject.NULL;
        String lower = name.toLowerCase(java.util.Locale.US);
        if (lower.contains("://") || lower.startsWith("www.")
                || lower.startsWith("data:") || lower.startsWith("javascript:")
                || lower.startsWith("ftp:"))
            name = name.replace("://", "_").replaceFirst("(?i)^www\\.", "www_")
                .replaceFirst("(?i)^(data|javascript|ftp):", "$1_");
        return name;
    }

    private static String source(JSONObject rec) {
        String source = rec.optString("source", "");
        if ("csv".equals(source) || "manual-only".equals(source)
                || "widget-original".equals(source)) return source;
        // Legacy months may carry no source. Unknown CSV means the month
        // exists without a CSV base; a known CSV amount came from a CSV.
        return rec.has("tiktokCsv") && !rec.isNull("tiktokCsv")
            ? "csv" : "manual-only";
    }

    private static JSONArray entryRows(JSONArray entries) throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            JSONObject row = new JSONObject()
                .put("id", wireId(entry.getString("id")))
                .put("kind", entry.getString("kind"))
                .put("date", entry.getString("date"));
            requireRangeDate(entry.getString("date"));
            putCategory(row, entry);
            row.put("amount", entry.getLong("amount"));
            String created = instant(entry.optString("createdAt", ""));
            String updated = instant(entry.optString("updatedAt", ""));
            String deleted = null;
            if (entry.has("deletedAt") && !entry.isNull("deletedAt")) {
                deleted = instant(entry.optString("deletedAt", ""));
                if (deleted == null) {
                    // Tombstone marker without a usable time ("deleted"
                    // placeholder): keep the tombstone with a
                    // deterministic time instead of resurrecting the row.
                    deleted = created != null ? created
                        : entry.getString("date") + "T00:00:00Z";
                }
            }
            if (created != null && updated != null && updated.compareTo(created) < 0)
                updated = created;
            if (created != null && deleted != null && deleted.compareTo(created) < 0)
                deleted = created;
            row.put("created_at", created == null ? JSONObject.NULL : created);
            row.put("updated_at", updated == null ? JSONObject.NULL : updated);
            row.put("deleted_at", deleted == null ? JSONObject.NULL : deleted);
            rows.put(row);
        }
        return rows;
    }

    /**
     * Normalize an internal timestamp to the ledger instant form
     * (ISO-8601 UTC with Z). Internal values may be local
     * "yyyy-MM-dd'T'HH:mm:ss" (treated as UTC; metadata only) or a bare
     * date. Unusable values return null.
     */
    private static String instant(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        if (raw.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,3})?Z"))
            return raw;
        if (raw.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,3})?"))
            return raw + "Z";
        if (raw.matches("\\d{4}-\\d{2}-\\d{2}")) return raw + "T00:00:00Z";
        return null;
    }

    private static JSONArray goalRows(JSONObject goals) throws Exception {
        JSONArray rows = new JSONArray();
        for (String month : CanonicalState.sortedKeys(goals)) {
            requireRangeMonth(month);
            JSONObject goal = goals.getJSONObject(month);
            rows.put(new JSONObject().put("month", month)
                .put("coupon_goal", goal.getLong("coupon"))
                .put("tiktok_goal", goal.getLong("tiktok")));
        }
        return rows;
    }

    /**
     * Ledger ids are [A-Za-z0-9_-]{1,128}. Legacy/site-imported entry ids
     * have no charset restriction, so an id outside the pattern is mapped
     * deterministically to "e-" + SHA-256 hex. The same mapping applies
     * to add/update/delete and migrate/replace rows, so references stay
     * consistent; valid ids (UUIDs) pass through unchanged.
     */
    static String wireId(String id) throws Exception {
        if (id.matches("[A-Za-z0-9_-]{1,128}")) return id;
        java.security.MessageDigest digest =
            java.security.MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(id.getBytes("UTF-8"));
        StringBuilder out = new StringBuilder("e-");
        for (byte b : hash) out.append(String.format(
            java.util.Locale.US, "%02x", b & 0xff));
        return out.toString();
    }

    /** Canonical data starts 2026-10 (SPEC §1); reject clearly instead
     *  of queueing an op the ledger would refuse with a bare 400. */
    private static void requireRangeMonth(String month) {
        if (month.compareTo(CanonicalState.EARLIEST_MONTH) < 0)
            throw new IllegalArgumentException(
                "2026-10より前の月は正本へ送信できません：" + month);
    }
    private static void requireRangeDate(String date) {
        if (date.compareTo("2026-10-01") < 0)
            throw new IllegalArgumentException(
                "2026-10-01より前の日付は正本へ送信できません：" + date);
    }
}
