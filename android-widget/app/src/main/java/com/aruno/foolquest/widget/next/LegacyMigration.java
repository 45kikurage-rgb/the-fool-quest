package com.aruno.foolquest.widget.next;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.List;
import java.util.Map;

/**
 * code52 device data -> canonical state (code53 §4), and the independent
 * pre-migration extraction used by the reconciliation screen. The two
 * paths share no arithmetic: legacySummary reads the old structures
 * directly, MonthSummary reads the converted state, and migration is
 * only offered for confirmation when they agree for every month.
 */
final class LegacyMigration {
    private LegacyMigration() {}

    /**
     * Convert nativeRevenueV1 + Coupon monthly archive (+ flat current
     * projection when native data does not exist yet) into canonical
     * state. Finished months (2026-10 .. previous month) get the fixed
     * Coupon 1,000,000 / TikTok 200,000 goal; the current month keeps
     * the existing single goal.
     */
    static JSONObject convert(JSONObject nativeState, JSONObject couponArchive,
                              String flatCouponMonth, long flatCoupon,
                              String flatTikTokMonth, long flatTikTok,
                              long flatGoalCoupon, long flatGoalTikTok,
                              String currentMonth) throws Exception {
        JSONObject state = CanonicalState.empty();
        JSONObject months = new JSONObject();
        JSONArray entries = new JSONArray();
        JSONObject couponMonthly = new JSONObject();
        long goalCoupon = flatGoalCoupon > 0 ? flatGoalCoupon : 500000L;
        long goalTikTok = flatGoalTikTok > 0 ? flatGoalTikTok : 500000L;

        if (nativeState != null && nativeState.length() > 0) {
            RevenueManager.validate(nativeState);
            JSONObject goals = nativeState.getJSONObject("goals");
            goalTikTok = goals.getLong("tiktok");
            goalCoupon = goals.getLong("coupon");
            JSONObject legacyMonths = nativeState.getJSONObject("months");
            for (String month : CanonicalState.sortedKeys(legacyMonths)) {
                JSONObject old = legacyMonths.getJSONObject(month);
                JSONObject rec = new JSONObject();
                if (old.has("csv")) rec.put("tiktokCsv", old.getLong("csv"));
                else rec.put("tiktokCsv", JSONObject.NULL);
                rec.put("fileName", old.optString("file", ""));
                rec.put("entryCount", old.optInt("count", 0));
                rec.put("source", old.optString("source", ""));
                if (old.has("csvCoveredThrough"))
                    rec.put("csvCoveredThrough", old.getString("csvCoveredThrough"));
                rec.put("csvDailyComplete", old.optBoolean("csvDailyComplete", false));
                JSONObject daily = new JSONObject();
                JSONObject oldDaily = old.optJSONObject("csvDaily");
                if (oldDaily != null)
                    for (String date : CanonicalState.sortedKeys(oldDaily))
                        daily.put(date, oldDaily.getLong(date));
                rec.put("daily", daily);
                months.put(month, rec);
                if (old.has("coupon")) couponMonthly.put(month, old.getLong("coupon"));
            }
            addEntries(entries, nativeState.optJSONArray("manual"), "manual_tiktok");
            addEntries(entries, nativeState.optJSONArray("couponManual"), "manual_coupon");
            JSONArray losses = nativeState.optJSONArray("losses");
            if (losses != null) for (int i = 0; i < losses.length(); i++) {
                JSONObject old = losses.getJSONObject(i);
                entries.put(new JSONObject()
                    .put("id", old.getString("id")).put("kind", "loss")
                    .put("date", old.getString("date"))
                    .put("category", old.getString("category"))
                    .put("amount", old.getLong("amount")));
            }
        } else if (RevenueMath.validMonth(flatTikTokMonth) && flatTikTok >= 0) {
            // Pre-native widget projection: monthly TikTok only, no daily.
            months.put(flatTikTokMonth, new JSONObject()
                .put("tiktokCsv", flatTikTok).put("fileName", "").put("entryCount", 0)
                .put("source", "widget-original").put("csvDailyComplete", false)
                .put("daily", new JSONObject()));
        }
        if (couponArchive != null)
            for (String month : CanonicalState.sortedKeys(couponArchive))
                couponMonthly.put(month, couponArchive.getLong(month));
        if (RevenueMath.validMonth(flatCouponMonth) && flatCoupon >= 0)
            couponMonthly.put(flatCouponMonth, flatCoupon);

        JSONObject goals = new JSONObject();
        for (String month = CanonicalState.EARLIEST_MONTH;
             month.compareTo(currentMonth) < 0; month = nextMonth(month)) {
            goals.put(month, new JSONObject()
                .put("coupon", CanonicalState.FINISHED_COUPON_GOAL)
                .put("tiktok", CanonicalState.FINISHED_TIKTOK_GOAL));
        }
        goals.put(currentMonth, new JSONObject().put("coupon", goalCoupon).put("tiktok", goalTikTok));
        // Future months already present in the data keep the current goal
        // explicitly, so resolution never falls back to the finished rate.
        for (String month : CanonicalState.sortedKeys(months))
            if (month.compareTo(currentMonth) > 0 && !goals.has(month))
                goals.put(month, new JSONObject().put("coupon", goalCoupon).put("tiktok", goalTikTok));

        state.put("months", months);
        state.put("entries", entries);
        state.put("goals", goals);
        state.put("couponMonthly", couponMonthly);
        CanonicalState.validate(state);
        return state;
    }

    private static void addEntries(JSONArray entries, JSONArray rows, String kind) throws Exception {
        if (rows == null) return;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject old = rows.getJSONObject(i);
            entries.put(new JSONObject()
                .put("id", old.getString("id")).put("kind", kind)
                .put("date", old.getString("date")).put("amount", old.getLong("amount")));
        }
    }

    static String nextMonth(String month) {
        int year = Integer.parseInt(month.substring(0, 4));
        int value = Integer.parseInt(month.substring(5));
        if (++value > 12) { value = 1; year++; }
        return String.format(java.util.Locale.US, "%04d-%02d", year, value);
    }

    static List<String> monthsBetween(String from, String toInclusive) {
        List<String> result = new java.util.ArrayList<>();
        for (String m = from; m.compareTo(toInclusive) <= 0; m = nextMonth(m)) result.add(m);
        return result;
    }

    /** Pre-migration numbers straight from the code52 structures. */
    static final class LegacyMonth {
        long couponNet = RevenueMath.UNKNOWN, tiktokNet = RevenueMath.UNKNOWN;
        long totalNet = RevenueMath.UNKNOWN;
    }

    static LegacyMonth legacySummary(JSONObject nativeState, JSONObject couponArchive,
                                     String flatCouponMonth, long flatCoupon,
                                     String month) throws Exception {
        LegacyMonth r = new LegacyMonth();
        long csv = -1, manualTikTok = 0, manualCoupon = 0, lossTikTok = 0, lossCoupon = 0;
        long ledger = -1;
        if (nativeState != null && nativeState.length() > 0) {
            JSONObject rec = nativeState.getJSONObject("months").optJSONObject(month);
            if (rec != null) {
                if (rec.has("csv")) csv = rec.getLong("csv");
                if (rec.has("coupon")) ledger = rec.getLong("coupon");
            }
            manualTikTok = sumRows(nativeState.optJSONArray("manual"), month, null);
            manualCoupon = sumRows(nativeState.optJSONArray("couponManual"), month, null);
            lossTikTok = sumRows(nativeState.optJSONArray("losses"), month, "tiktok");
            lossCoupon = sumRows(nativeState.optJSONArray("losses"), month, "coupon");
        }
        if (couponArchive != null && couponArchive.has(month))
            ledger = couponArchive.getLong(month);
        if (month.equals(flatCouponMonth) && flatCoupon >= 0) ledger = flatCoupon;
        long tiktokGross = csv < 0 ? -1 : CanonicalState.plus(csv, manualTikTok);
        long couponGross = ledger < 0 ? (manualCoupon > 0 ? manualCoupon : -1)
            : CanonicalState.plus(ledger, manualCoupon);
        r.tiktokNet = RevenueMath.net(tiktokGross, lossTikTok);
        r.couponNet = RevenueMath.net(couponGross, lossCoupon);
        r.totalNet = RevenueMath.netTotal(r.tiktokNet, r.couponNet);
        return r;
    }

    private static long sumRows(JSONArray rows, String month, String category) throws Exception {
        long total = 0;
        if (rows == null) return 0;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!row.getString("date").startsWith(month + "-")) continue;
            if (category != null && !category.equals(row.optString("category"))) continue;
            total = CanonicalState.plus(total, row.getLong("amount"));
        }
        return total;
    }

    /**
     * Reconciliation rows for 2026-10..current month: pre and post
     * Coupon/TikTok/total per month and whether they agree. The Coupon
     * daily snapshot is excluded on both sides (it is a device cache
     * that survives migration untouched).
     */
    static final class Reconciliation {
        String month;
        LegacyMonth before;
        MonthSummary after;
        boolean agree;
    }

    static List<Reconciliation> reconcile(JSONObject nativeState, JSONObject couponArchive,
                                          String flatCouponMonth, long flatCoupon,
                                          JSONObject converted, String currentMonth) throws Exception {
        List<Reconciliation> rows = new java.util.ArrayList<>();
        for (String month : monthsBetween(CanonicalState.EARLIEST_MONTH, currentMonth)) {
            Reconciliation row = new Reconciliation();
            row.month = month;
            row.before = legacySummary(nativeState, couponArchive, flatCouponMonth, flatCoupon, month);
            row.after = MonthSummary.of(converted, null, month, currentMonth);
            row.agree = row.before.couponNet == row.after.couponNet
                && row.before.tiktokNet == row.after.tiktokNet
                && row.before.totalNet == row.after.totalNet;
            rows.add(row);
        }
        return rows;
    }

    /** Legacy backup (aruno-result-backup v1) preferences -> canonical state. */
    static JSONObject fromBackupPreferences(Map<String, Object> prefs, String currentMonth) throws Exception {
        JSONObject nativeState = prefs.containsKey("nativeRevenueV1")
            ? new JSONObject((String) prefs.get("nativeRevenueV1")) : null;
        JSONObject archive = prefs.containsKey("couponRevenueMonthlyV1")
            ? new JSONObject((String) prefs.get("couponRevenueMonthlyV1")) : null;
        String couponMonth = (String) prefs.getOrDefault("couponMonth", "");
        long coupon = prefs.containsKey("coupon") ? ((Number) prefs.get("coupon")).longValue() : -1;
        String importMonth = (String) prefs.getOrDefault("importMonth", "");
        long tiktok = prefs.containsKey("tiktok") ? ((Number) prefs.get("tiktok")).longValue() : -1;
        long goalCoupon = prefs.containsKey("goalCoupon") ? ((Number) prefs.get("goalCoupon")).longValue() : -1;
        long goalTikTok = prefs.containsKey("goalTiktok") ? ((Number) prefs.get("goalTiktok")).longValue() : -1;
        return convert(nativeState, archive, couponMonth, coupon,
            importMonth, tiktok, goalCoupon, goalTikTok, currentMonth);
    }
}
