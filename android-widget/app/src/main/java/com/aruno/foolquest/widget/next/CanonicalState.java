package com.aruno.foolquest.widget.next;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * Canonical (code53) revenue state: the client-side shape of the ledger
 * snapshot. Facts only; every derived number comes from MonthSummary.
 * Unknown is JSON null / absent, never zero. Pure Java + org.json so the
 * whole model is unit-testable without Android.
 *
 * Shape:
 * {revision, migrated, migratedAt, updatedAt,
 *  months:{yyyy-MM:{tiktokCsv|null,fileName,entryCount,source,
 *                   csvCoveredThrough,csvDailyComplete,daily:{date:yen}}},
 *  entries:[{id,kind,date,category,amount,createdAt,updatedAt,deletedAt}],
 *  goals:{yyyy-MM:{coupon,tiktok}},
 *  couponMonthly:{yyyy-MM:yen}}   // ledger-owned, read-only on device
 */
final class CanonicalState {
    static final long MAX = RevenueMath.MAX_YEN;
    static final String EARLIEST_MONTH = "2026-10";
    static final long FINISHED_COUPON_GOAL = 1000000L;
    static final long FINISHED_TIKTOK_GOAL = 200000L;

    private CanonicalState() {}

    static JSONObject empty() throws Exception {
        JSONObject s = new JSONObject();
        s.put("revision", 0);
        s.put("migrated", false);
        s.put("months", new JSONObject());
        s.put("entries", new JSONArray());
        s.put("goals", new JSONObject());
        s.put("couponMonthly", new JSONObject());
        return s;
    }

    static JSONObject copy(JSONObject state) throws Exception {
        return new JSONObject(state.toString());
    }

    static JSONObject months(JSONObject s) {
        JSONObject m = s.optJSONObject("months");
        return m == null ? new JSONObject() : m;
    }
    static JSONArray entries(JSONObject s) {
        JSONArray e = s.optJSONArray("entries");
        return e == null ? new JSONArray() : e;
    }
    static JSONObject goals(JSONObject s) {
        JSONObject g = s.optJSONObject("goals");
        return g == null ? new JSONObject() : g;
    }
    static JSONObject couponMonthly(JSONObject s) {
        JSONObject c = s.optJSONObject("couponMonthly");
        return c == null ? new JSONObject() : c;
    }
    static long revision(JSONObject s) { return s.optLong("revision", 0); }
    static boolean migrated(JSONObject s) { return s.optBoolean("migrated", false); }

    static List<String> sortedKeys(JSONObject o) {
        List<String> keys = new ArrayList<>();
        for (Iterator<String> it = o.keys(); it.hasNext();) keys.add(it.next());
        Collections.sort(keys);
        return keys;
    }

    /** Strict yen: integer number in range; positive requires >= 1. */
    static long yen(Object raw, boolean positive) {
        if (!(raw instanceof Number)) throw new IllegalArgumentException("金額は数値で指定してください");
        double n = ((Number) raw).doubleValue();
        if (!Double.isFinite(n) || n != Math.floor(n) || n < 0 || n > MAX || (positive && n == 0))
            throw new IllegalArgumentException("金額に不正な値が含まれています");
        return (long) n;
    }
    static long plus(long a, long b) {
        if (a < 0 || b < 0 || a > MAX - b) throw new IllegalArgumentException("金額が上限を超えています");
        return a + b;
    }
    static String requireMonth(String m) {
        if (!RevenueMath.validMonth(m)) throw new IllegalArgumentException("対象月が不正です");
        return m;
    }
    static void checkDate(String date) throws Exception {
        RevenueManager.checkDate(date);
    }

    /**
     * Normalize a server state payload into the client shape. Accepts the
     * map form this app sends and the array form a relational store would
     * naturally return (months/goals/couponMonthly as row arrays), so the
     * ledger side is not forced into one serialization.
     */
    static JSONObject normalize(JSONObject raw) throws Exception {
        JSONObject s = empty();
        s.put("revision", raw.optLong("revision", 0));
        boolean mig = raw.optBoolean("migrated", false)
            || (raw.has("migratedAt") && !raw.isNull("migratedAt"))
            || (raw.has("migrated_at") && !raw.isNull("migrated_at"));
        s.put("migrated", mig);
        copyIfPresent(raw, s, "migratedAt"); copyIfPresent(raw, s, "updatedAt");
        if (!s.has("migratedAt") && raw.has("migrated_at") && !raw.isNull("migrated_at"))
            s.put("migratedAt", raw.get("migrated_at"));
        if (!s.has("updatedAt") && raw.has("updated_at") && !raw.isNull("updated_at"))
            s.put("updatedAt", raw.get("updated_at"));

        JSONObject months = new JSONObject();
        Object rawMonths = raw.opt("months");
        if (rawMonths instanceof JSONObject) {
            JSONObject map = (JSONObject) rawMonths;
            for (String m : sortedKeys(map)) months.put(requireMonth(m), normalizeMonth(map.getJSONObject(m)));
        } else if (rawMonths instanceof JSONArray) {
            JSONArray rows = (JSONArray) rawMonths;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                months.put(requireMonth(row.getString("month")), normalizeMonth(row));
            }
        }
        // TikTok daily rows may arrive as a separate array (result_daily).
        JSONArray dailyRows = raw.optJSONArray("daily");
        if (dailyRows != null) for (int i = 0; i < dailyRows.length(); i++) {
            JSONObject row = dailyRows.getJSONObject(i);
            String date = row.getString("date"); checkDate(date);
            String month = date.substring(0, 7);
            JSONObject rec = months.optJSONObject(month);
            if (rec == null) { rec = normalizeMonth(new JSONObject()); months.put(month, rec); }
            rec.getJSONObject("daily").put(date, yen(row.get("amount"), false));
        }
        s.put("months", months);

        JSONArray entries = new JSONArray();
        JSONArray rawEntries = raw.optJSONArray("entries");
        if (rawEntries != null) for (int i = 0; i < rawEntries.length(); i++)
            entries.put(normalizeEntry(rawEntries.getJSONObject(i)));
        s.put("entries", entries);

        JSONObject goals = new JSONObject();
        Object rawGoals = raw.opt("goals");
        if (rawGoals instanceof JSONObject) {
            JSONObject map = (JSONObject) rawGoals;
            for (String m : sortedKeys(map)) goals.put(requireMonth(m), normalizeGoal(map.getJSONObject(m)));
        } else if (rawGoals instanceof JSONArray) {
            JSONArray rows = (JSONArray) rawGoals;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                goals.put(requireMonth(row.getString("month")), normalizeGoal(row));
            }
        }
        s.put("goals", goals);

        JSONObject coupon = new JSONObject();
        Object rawCoupon = raw.opt("couponMonthly");
        if (rawCoupon == null) rawCoupon = raw.opt("coupon_monthly");
        if (rawCoupon instanceof JSONObject) {
            JSONObject map = (JSONObject) rawCoupon;
            for (String m : sortedKeys(map)) coupon.put(requireMonth(m), yen(map.get(m), false));
        } else if (rawCoupon instanceof JSONArray) {
            JSONArray rows = (JSONArray) rawCoupon;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                Object amount = row.has("amount") ? row.get("amount")
                    : row.has("coupon_revenue") ? row.get("coupon_revenue") : row.get("couponRevenue");
                coupon.put(requireMonth(row.getString("month")), yen(amount, false));
            }
        }
        s.put("couponMonthly", coupon);
        validate(s);
        return s;
    }

    private static void copyIfPresent(JSONObject from, JSONObject to, String key) throws Exception {
        if (from.has(key) && !from.isNull(key)) to.put(key, from.get(key));
    }

    static JSONObject normalizeMonth(JSONObject row) throws Exception {
        JSONObject rec = new JSONObject();
        Object csv = row.has("tiktokCsv") ? row.opt("tiktokCsv")
            : row.has("tiktok_csv_amount") ? row.opt("tiktok_csv_amount") : row.opt("csv");
        if (csv == null || csv == JSONObject.NULL) rec.put("tiktokCsv", JSONObject.NULL);
        else rec.put("tiktokCsv", yen(csv, false));
        rec.put("fileName", row.optString("fileName", row.optString("file_name", row.optString("file", ""))));
        rec.put("entryCount", row.optInt("entryCount", row.optInt("entry_count", row.optInt("count", 0))));
        rec.put("source", row.optString("source", ""));
        String covered = row.optString("csvCoveredThrough", row.optString("csv_covered_through", ""));
        if (!covered.isEmpty()) rec.put("csvCoveredThrough", covered);
        rec.put("csvDailyComplete", row.optBoolean("csvDailyComplete",
            row.optBoolean("csv_daily_complete", false)));
        JSONObject daily = new JSONObject();
        JSONObject rawDaily = row.optJSONObject("daily");
        if (rawDaily == null) rawDaily = row.optJSONObject("csvDaily");
        if (rawDaily != null) for (String date : sortedKeys(rawDaily)) {
            checkDate(date);
            daily.put(date, yen(rawDaily.get(date), false));
        }
        rec.put("daily", daily);
        return rec;
    }

    static JSONObject normalizeEntry(JSONObject row) throws Exception {
        String kind = row.getString("kind");
        if (!"manual_tiktok".equals(kind) && !"manual_coupon".equals(kind) && !"loss".equals(kind))
            throw new IllegalArgumentException("記録の種類が不正です");
        String date = row.getString("date"); checkDate(date);
        JSONObject e = new JSONObject();
        String id = row.optString("id", "");
        if (id.isEmpty() || id.length() > 100) throw new IllegalArgumentException("記録IDが不正です");
        e.put("id", id); e.put("kind", kind); e.put("date", date);
        if ("loss".equals(kind)) e.put("category", RevenueManager.requireCategory(row.getString("category")));
        e.put("amount", yen(row.get("amount"), true));
        copyIfPresent(row, e, "createdAt"); copyIfPresent(row, e, "updatedAt");
        if (row.has("deletedAt") && !row.isNull("deletedAt")) e.put("deletedAt", row.get("deletedAt"));
        else if (row.has("deleted_at") && !row.isNull("deleted_at")) e.put("deletedAt", row.get("deleted_at"));
        return e;
    }

    static JSONObject normalizeGoal(JSONObject row) throws Exception {
        Object coupon = row.has("coupon") ? row.get("coupon") : row.get("coupon_goal");
        Object tiktok = row.has("tiktok") ? row.get("tiktok") : row.get("tiktok_goal");
        JSONObject g = new JSONObject();
        g.put("coupon", yen(coupon, true));
        g.put("tiktok", yen(tiktok, true));
        plus(g.getLong("coupon"), g.getLong("tiktok"));
        return g;
    }

    /** Whole-state validation: bounds, uniqueness, projectable totals. */
    static void validate(JSONObject s) throws Exception {
        JSONObject months = months(s);
        if (months.length() > 240) throw new IllegalArgumentException("月別履歴が多すぎます");
        for (String m : sortedKeys(months)) {
            requireMonth(m);
            JSONObject rec = months.getJSONObject(m);
            if (rec.has("tiktokCsv") && !rec.isNull("tiktokCsv")) yen(rec.get("tiktokCsv"), false);
            JSONObject daily = rec.optJSONObject("daily");
            if (daily != null) for (String date : sortedKeys(daily)) {
                checkDate(date);
                if (!date.startsWith(m + "-")) throw new IllegalArgumentException("日別の月が不正です");
                yen(daily.get(date), false);
            }
            if (rec.optBoolean("csvDailyComplete", false)) {
                if (rec.isNull("tiktokCsv")) throw new IllegalArgumentException("日別CSVの集計状態が不正です");
                long sum = 0;
                if (daily != null) for (String date : sortedKeys(daily)) sum = plus(sum, daily.getLong(date));
                if (sum != rec.getLong("tiktokCsv"))
                    throw new IllegalArgumentException("日別CSVと月計が一致しません");
            }
            String covered = rec.optString("csvCoveredThrough", "");
            if (!covered.isEmpty()) {
                checkDate(covered);
                if (!covered.startsWith(m + "-") || !rec.optBoolean("csvDailyComplete", false))
                    throw new IllegalArgumentException("CSVの取得範囲が不正です");
            }
        }
        JSONArray entries = entries(s);
        if (entries.length() > 30000) throw new IllegalArgumentException("履歴件数が多すぎます");
        java.util.Set<String> ids = new java.util.HashSet<>();
        java.util.Map<String, Long> byKindMonth = new java.util.HashMap<>();
        java.util.Map<String, Long> lossByDay = new java.util.HashMap<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = normalizeEntry(entries.getJSONObject(i));
            if (!ids.add(e.getString("id"))) throw new IllegalArgumentException("履歴IDが重複しています");
            if (e.has("deletedAt")) continue;
            String key = e.getString("kind") + "/" + e.getString("date").substring(0, 7)
                + ("loss".equals(e.getString("kind")) ? "/" + e.getString("category") : "");
            byKindMonth.put(key, plus(byKindMonth.getOrDefault(key, 0L), e.getLong("amount")));
            if ("loss".equals(e.getString("kind"))) {
                String day = e.getString("date");
                lossByDay.put(day, plus(lossByDay.getOrDefault(day, 0L), e.getLong("amount")));
            }
        }
        for (String m : sortedKeys(months)) {
            JSONObject rec = months.getJSONObject(m);
            if (!rec.isNull("tiktokCsv"))
                plus(rec.getLong("tiktokCsv"), byKindMonth.getOrDefault("manual_tiktok/" + m, 0L));
        }
        JSONObject coupon = couponMonthly(s);
        for (String m : sortedKeys(coupon)) {
            requireMonth(m);
            plus(yen(coupon.get(m), false), byKindMonth.getOrDefault("manual_coupon/" + m, 0L));
        }
        JSONObject goals = goals(s);
        for (String m : sortedKeys(goals)) normalizeGoal(goals.getJSONObject(m));
    }

    /**
     * Apply one op to a state copy and return it. The single place where
     * local state transitions happen; the server applies the same ops.
     * restore_revision cannot be applied locally (the snapshot lives in
     * the server generation history) and is rejected here on purpose.
     */
    static JSONObject applyOp(JSONObject state, JSONObject op) throws Exception {
        JSONObject s = copy(state);
        String type = op.getString("type");
        switch (type) {
            case "upsert_tiktok_month": {
                String month = requireRangeMonth(op.getString("month"));
                JSONObject rec = normalizeMonth(op);
                JSONObject months = months(s); months.put(month, rec); s.put("months", months);
                break;
            }
            case "add_entry": {
                JSONObject entry = normalizeEntry(op.getJSONObject("entry"));
                requireRangeDate(entry.getString("date"));
                JSONArray entries = entries(s);
                for (int i = 0; i < entries.length(); i++)
                    if (entry.getString("id").equals(entries.getJSONObject(i).optString("id")))
                        throw new IllegalArgumentException("履歴IDが重複しています");
                entries.put(entry); s.put("entries", entries);
                break;
            }
            case "update_entry": {
                String id = op.getString("id");
                JSONArray entries = entries(s); boolean found = false;
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject e = entries.getJSONObject(i);
                    if (!id.equals(e.optString("id")) || e.has("deletedAt")) continue;
                    if (op.has("date")) { checkDate(op.getString("date")); requireRangeDate(op.getString("date")); e.put("date", op.getString("date")); }
                    if (op.has("amount")) e.put("amount", yen(op.get("amount"), true));
                    if (op.has("category")) e.put("category", RevenueManager.requireCategory(op.getString("category")));
                    if (op.has("updatedAt")) e.put("updatedAt", op.get("updatedAt"));
                    entries.put(i, normalizeEntry(e)); found = true; break;
                }
                if (!found) throw new IllegalArgumentException("履歴が見つかりません");
                s.put("entries", entries);
                break;
            }
            case "delete_entry": {
                String id = op.getString("id");
                JSONArray entries = entries(s); boolean found = false;
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject e = entries.getJSONObject(i);
                    if (!id.equals(e.optString("id")) || e.has("deletedAt")) continue;
                    e.put("deletedAt", op.optString("deletedAt", "deleted"));
                    found = true; break;
                }
                if (!found) throw new IllegalArgumentException("履歴が見つかりません");
                s.put("entries", entries);
                break;
            }
            case "set_goal": {
                String month = requireRangeMonth(op.getString("month"));
                JSONObject goals = goals(s); goals.put(month, normalizeGoal(op)); s.put("goals", goals);
                break;
            }
            case "migrate":
            case "replace_state": {
                JSONObject incoming = normalize(op.getJSONObject("state"));
                s.put("months", incoming.getJSONObject("months"));
                s.put("entries", incoming.getJSONArray("entries"));
                s.put("goals", incoming.getJSONObject("goals"));
                // Coupon monthly archive is ledger-owned; a device payload
                // never overwrites it. Keep the freshest copy we hold,
                // merged with any archive the payload carried (legacy
                // migration brings the device archive for months the
                // ledger may not have archived yet).
                JSONObject merged = couponMonthly(incoming);
                JSONObject current = couponMonthly(s);
                for (String m : sortedKeys(current)) merged.put(m, current.get(m));
                s.put("couponMonthly", merged);
                s.put("migrated", true);
                break;
            }
            default:
                throw new IllegalArgumentException("未対応の操作です：" + type);
        }
        validate(s);
        return s;
    }

    /**
     * New ops are limited to the canonical range (2026-10 onward, SPEC
     * §1) so an out-of-range edit is refused at input time instead of
     * queueing an op the ledger would reject. Existing state (legacy
     * conversion, server payloads) is not range-checked here; migration
     * of out-of-range legacy data is blocked at the reconciliation
     * screen and again in ResultWire.
     */
    static String requireRangeMonth(String m) {
        requireMonth(m);
        if (m.compareTo(EARLIEST_MONTH) < 0)
            throw new IllegalArgumentException("2026-10より前の月は登録できません");
        return m;
    }
    static void requireRangeDate(String date) {
        if (date.compareTo("2026-10-01") < 0)
            throw new IllegalArgumentException("2026-10-01より前の日付は登録できません");
    }

    /** First month/date before the canonical range, or null. */
    static String firstOutOfRange(JSONObject state) throws Exception {
        for (String month : sortedKeys(months(state)))
            if (month.compareTo(EARLIEST_MONTH) < 0) return month;
        for (String month : sortedKeys(goals(state)))
            if (month.compareTo(EARLIEST_MONTH) < 0) return month;
        JSONArray entries = entries(state);
        for (int i = 0; i < entries.length(); i++) {
            String date = entries.getJSONObject(i).optString("date", "");
            if (!date.isEmpty() && date.compareTo("2026-10-01") < 0) return date;
        }
        return null;
    }

    static JSONObject applyOps(JSONObject state, JSONArray ops) throws Exception {
        JSONObject s = state;
        for (int i = 0; i < ops.length(); i++) s = applyOp(s, ops.getJSONObject(i));
        return s;
    }
}
