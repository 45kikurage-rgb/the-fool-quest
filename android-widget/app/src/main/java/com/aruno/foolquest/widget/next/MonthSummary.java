package com.aruno.foolquest.widget.next;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * The one extraction path (code53 §5). Gauge, calendar, history table,
 * management screen and month details all render this result; no screen
 * recomputes or picks its own source. Named fields only: no array index
 * carries meaning. Unknown is explicit (known flags + UNKNOWN), 0 is a
 * confirmed zero. Pure function of (state, coupon daily snapshot, month,
 * current month).
 */
final class MonthSummary {
    final String month;
    long couponLedger = -1;          // ledger value used, -1 unknown
    long couponManual;               // manual Coupon additions
    long couponGross = -1;           // -1 unknown
    long tiktokCsv = -1;             // -1 unknown
    long tiktokManual;
    long tiktokGross = -1;           // -1 unknown
    long couponLoss, tiktokLoss;
    long couponNet = RevenueMath.UNKNOWN;
    long tiktokNet = RevenueMath.UNKNOWN;
    long totalNet = RevenueMath.UNKNOWN;
    long couponGoal = -1, tiktokGoal = -1;   // -1 unknown
    int excludedRows;                // malformed entries skipped
    boolean tiktokDaily;             // daily TikTok breakdown is known
    final Day[] days = new Day[32];

    static final class Day {
        long coupon = -1, tiktok = -1;
        long couponLoss, tiktokLoss;
        long total = RevenueMath.UNKNOWN;   // known parts minus daily losses
        boolean couponKnown, tiktokKnown, totalKnown;
    }

    private MonthSummary(String month) {
        this.month = month;
        for (int i = 0; i < days.length; i++) days[i] = new Day();
    }

    boolean couponKnown() { return couponGross >= 0; }
    boolean tiktokKnown() { return tiktokGross >= 0; }
    boolean totalKnown() { return totalNet != RevenueMath.UNKNOWN; }
    long totalGoal() {
        return couponGoal > 0 && tiktokGoal > 0
            ? CanonicalState.plus(couponGoal, tiktokGoal) : -1;
    }

    static MonthSummary of(JSONObject state, JSONObject couponDailySnapshot,
                           String month, String currentMonth) {
        MonthSummary r = new MonthSummary(month);
        if (!RevenueMath.validMonth(month)) return r;
        try {
            JSONObject rec = CanonicalState.months(state).optJSONObject(month);
            if (rec != null && rec.has("tiktokCsv") && !rec.isNull("tiktokCsv")) {
                long csv = rec.optLong("tiktokCsv", -1);
                r.tiktokCsv = csv >= 0 && csv <= RevenueMath.MAX_YEN ? csv : -1;
            }
            long[] manualTikTokByDay = new long[32];
            long[] manualCouponByDay = new long[32];
            JSONArray entries = CanonicalState.entries(state);
            for (int i = 0; i < entries.length(); i++) {
                JSONObject e;
                try { e = CanonicalState.normalizeEntry(entries.getJSONObject(i)); }
                catch (Exception malformed) { r.excludedRows++; continue; }
                if (e.has("deletedAt")) continue;
                String date = e.getString("date");
                if (!date.startsWith(month + "-")) continue;
                int day = Integer.parseInt(date.substring(8));
                if (day < 1 || day > CalendarDateMath.daysInMonth(month)) { r.excludedRows++; continue; }
                long amount = e.getLong("amount");
                switch (e.getString("kind")) {
                    case "manual_tiktok":
                        r.tiktokManual = CanonicalState.plus(r.tiktokManual, amount);
                        manualTikTokByDay[day] = CanonicalState.plus(manualTikTokByDay[day], amount);
                        break;
                    case "manual_coupon":
                        r.couponManual = CanonicalState.plus(r.couponManual, amount);
                        manualCouponByDay[day] = CanonicalState.plus(manualCouponByDay[day], amount);
                        break;
                    default: // loss
                        if ("tiktok".equals(e.getString("category"))) {
                            r.tiktokLoss = CanonicalState.plus(r.tiktokLoss, amount);
                            r.days[day].tiktokLoss = CanonicalState.plus(r.days[day].tiktokLoss, amount);
                        } else {
                            r.couponLoss = CanonicalState.plus(r.couponLoss, amount);
                            r.days[day].couponLoss = CanonicalState.plus(r.days[day].couponLoss, amount);
                        }
                }
            }
            // TikTok gross: CSV base plus manual additions. Without a CSV
            // base the month is unknown (manual-only months carry csv=0).
            r.tiktokGross = r.tiktokCsv < 0 ? -1
                : CanonicalState.plus(r.tiktokCsv, r.tiktokManual);
            // Coupon ledger value: monthly archive is the source. The daily
            // snapshot total is the same ledger value reconciled per day;
            // for finished months it wins over a possibly stale archive,
            // for the current month the archive (monthly fetch) wins.
            JSONObject archive = CanonicalState.couponMonthly(state);
            long archived = archive.has(month) ? archive.optLong(month, -1) : -1;
            if (archived < 0 || archived > RevenueMath.MAX_YEN) archived = -1;
            long snapshotTotal = couponDailySnapshot == null ? -1
                : couponDailySnapshot.optLong("total", -1);
            if (snapshotTotal < 0 || snapshotTotal > RevenueMath.MAX_YEN) snapshotTotal = -1;
            r.couponLedger = archived;
            if (snapshotTotal >= 0 && (archived < 0 || month.compareTo(currentMonth) < 0))
                r.couponLedger = snapshotTotal;
            // Manual Coupon alone is known revenue even before the ledger
            // value arrives; neither means unknown.
            r.couponGross = r.couponLedger < 0
                ? (r.couponManual > 0 ? r.couponManual : -1)
                : CanonicalState.plus(r.couponLedger, r.couponManual);

            r.tiktokNet = RevenueMath.net(r.tiktokGross, r.tiktokLoss);
            r.couponNet = RevenueMath.net(r.couponGross, r.couponLoss);
            r.totalNet = RevenueMath.netTotal(r.tiktokNet, r.couponNet);

            long[] goal = goalFor(state, month, currentMonth);
            r.couponGoal = goal[0]; r.tiktokGoal = goal[1];

            applyTikTokDaily(r, rec, manualTikTokByDay);
            applyCouponDaily(r, couponDailySnapshot, manualCouponByDay);
            for (int day = 1; day <= CalendarDateMath.daysInMonth(month); day++) {
                Day d = r.days[day];
                d.tiktokKnown = d.tiktok >= 0;
                d.couponKnown = d.coupon >= 0;
                // Daily total shows the known subtotal when either source
                // is known; the missing source stays unknown.
                d.totalKnown = d.couponKnown || d.tiktokKnown;
                if (d.totalKnown) {
                    long gross = CanonicalState.plus(d.couponKnown ? d.coupon : 0,
                        d.tiktokKnown ? d.tiktok : 0);
                    d.total = RevenueMath.net(gross,
                        CanonicalState.plus(d.couponLoss, d.tiktokLoss));
                }
            }
        } catch (Exception invalid) {
            // Corrupt state must never fabricate zeros.
            return new MonthSummary(month);
        }
        return r;
    }

    /**
     * Monthly goal resolution (§6): an explicit record wins. A finished
     * month without a record uses the fixed Coupon 1,000,000 / TikTok
     * 200,000. The current and future months inherit the latest record at
     * or before them, so a goal change applies from its month onward and
     * never rewrites finished months. Returns {coupon, tiktok}, -1 unknown.
     */
    static long[] goalFor(JSONObject state, String month, String currentMonth) {
        JSONObject goals = CanonicalState.goals(state);
        JSONObject exact = goals.optJSONObject(month);
        if (exact != null) return new long[]{exact.optLong("coupon", -1), exact.optLong("tiktok", -1)};
        if (month.compareTo(currentMonth) < 0)
            return new long[]{CanonicalState.FINISHED_COUPON_GOAL, CanonicalState.FINISHED_TIKTOK_GOAL};
        String best = null;
        for (String m : CanonicalState.sortedKeys(goals))
            if (m.compareTo(month) <= 0) best = m;
        if (best == null) return new long[]{-1, -1};
        JSONObject g = goals.optJSONObject(best);
        return new long[]{g.optLong("coupon", -1), g.optLong("tiktok", -1)};
    }

    /** Only fully dated, reconciled CSV snapshots become known daily values. */
    private static void applyTikTokDaily(MonthSummary r, JSONObject rec, long[] manualByDay) {
        if (rec == null || r.tiktokCsv < 0) return;
        boolean manualOnly = r.tiktokCsv == 0 && "manual-only".equals(rec.optString("source"));
        boolean datedCsv = rec.optBoolean("csvDailyComplete", false)
            && applyDays(rec.optJSONObject("daily"), r.month, r.tiktokCsv, r.days, true);
        if (!manualOnly && !datedCsv) return;
        String coverage = datedCsv ? rec.optString("csvCoveredThrough", "") : "";
        long checked = 0;
        for (int day = 1; day <= CalendarDateMath.daysInMonth(r.month); day++) {
            long imported = r.days[day].tiktok;
            String date = String.format(java.util.Locale.US, "%s-%02d", r.month, day);
            if (imported < 0 && manualByDay[day] == 0 && date.compareTo(coverage) > 0) continue;
            r.days[day].tiktok = CanonicalState.plus(Math.max(0, imported), manualByDay[day]);
            checked = CanonicalState.plus(checked, r.days[day].tiktok);
        }
        r.tiktokDaily = checked == r.tiktokGross;
        if (!r.tiktokDaily)
            for (int day = 1; day <= CalendarDateMath.daysInMonth(r.month); day++)
                r.days[day].tiktok = -1;
    }

    private static void applyCouponDaily(MonthSummary r, JSONObject snapshot, long[] manualByDay) {
        if (snapshot != null) {
            long total = snapshot.optLong("total", -1);
            if (total >= 0 && total == r.couponLedger)
                applyDays(snapshot.optJSONObject("days"), r.month,
                    snapshot.optLong("sum", -1), r.days, false);
        }
        // A day with a manual Coupon addition is known even when the
        // ledger daily breakdown has not been obtained.
        for (int day = 1; day <= CalendarDateMath.daysInMonth(r.month); day++) {
            if (manualByDay[day] <= 0) continue;
            r.days[day].coupon = r.days[day].coupon >= 0
                ? CanonicalState.plus(r.days[day].coupon, manualByDay[day]) : manualByDay[day];
        }
    }

    static boolean applyDays(JSONObject map, String month, long expected, Day[] target, boolean tiktok) {
        if (map == null || expected < 0) return false;
        long[] candidate = new long[32];
        java.util.Arrays.fill(candidate, -1L);
        long total = 0;
        for (String key : CanonicalState.sortedKeys(map)) {
            if (!key.startsWith(month + "-") || key.length() != 10) return false;
            int day;
            try { day = Integer.parseInt(key.substring(8)); } catch (Exception bad) { return false; }
            if (day < 1 || day > CalendarDateMath.daysInMonth(month)) return false;
            Object amount = map.opt(key);
            if (!(amount instanceof Number)) return false;
            long value = ((Number) amount).longValue();
            if (value < 0 || value > RevenueMath.MAX_YEN || ((Number) amount).doubleValue() != value)
                return false;
            total = CanonicalState.plus(total, value);
            candidate[day] = value;
        }
        if (total != expected) return false;
        for (int day = 1; day <= CalendarDateMath.daysInMonth(month); day++)
            if (tiktok) target[day].tiktok = candidate[day]; else target[day].coupon = candidate[day];
        return true;
    }

    /** Every month the state knows about, plus the current month, newest first. */
    static List<String> knownMonths(JSONObject state, String currentMonth) {
        java.util.TreeSet<String> months = new java.util.TreeSet<>();
        months.addAll(CanonicalState.sortedKeys(CanonicalState.months(state)));
        months.addAll(CanonicalState.sortedKeys(CanonicalState.couponMonthly(state)));
        JSONArray entries = CanonicalState.entries(state);
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = entries.optJSONObject(i);
            if (e == null || e.has("deletedAt")) continue;
            String date = e.optString("date", "");
            if (date.length() == 10 && RevenueMath.validMonth(date.substring(0, 7)))
                months.add(date.substring(0, 7));
        }
        if (RevenueMath.validMonth(currentMonth)) months.add(currentMonth);
        List<String> result = new ArrayList<>(months);
        java.util.Collections.reverse(result);
        return result;
    }
}
