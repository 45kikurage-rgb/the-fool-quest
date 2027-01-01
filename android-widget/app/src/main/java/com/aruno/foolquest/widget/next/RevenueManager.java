package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.text.SimpleDateFormat;

/**
 * Revenue owner backed by the canonical cache (code53). Every mutation
 * becomes an op: applied to the device copy at once, queued as unsent,
 * and sent to the ledger canonical store when a key is configured.
 * Legacy keys are read only to build the pre-migration provisional copy
 * and are otherwise left untouched as the rollback path. Display numbers
 * come from MonthSummary, never from a second calculation here.
 */
final class RevenueManager {
    static final String FORMAT = "the-fool-quest-migration";
    private static final String KEY = "nativeRevenueV1";
    private static final String COUPON_HISTORY = "couponRevenueMonthlyV1";
    private static final long MAX = 9007199254740991L;
    private final Context context;
    private final SharedPreferences preferences;

    RevenueManager(Context context) throws Exception {
        this.context = context.getApplicationContext();
        preferences = RevenueStore.prefs(this.context);
        synchronized (BackupCoordinator.LOCK) {
            JSONObject cache = ResultCache.ensure(this.context);
            // Opening revenue management makes the app the owner, as
            // creating nativeRevenueV1 did before code53: the legacy
            // site snapshot can no longer overwrite managed data.
            if (!cache.optBoolean("nativeOwner", false)) {
                cache.put("nativeOwner", true);
                ResultCache.save(this.context, cache);
            }
        }
    }

    private JSONObject cache() throws Exception { return ResultCache.ensure(context); }
    JSONObject state() throws Exception { return ResultSyncCore.state(cache()); }
    MonthSummary summary(String month) throws Exception {
        return MonthSummary.of(state(), CouponDailyReader.snapshot(preferences, month),
            month, ResultCache.currentMonth());
    }

    private static JSONObject op(String type) throws Exception {
        return new JSONObject().put("op_id", java.util.UUID.randomUUID().toString())
            .put("type", type);
    }
    private void apply(JSONArray ops) throws Exception {
        ResultCache.applyLocal(context, ops);
    }
    private JSONObject entryOp(String kind, String date, String category, long amount) throws Exception {
        JSONObject entry = new JSONObject()
            .put("id", java.util.UUID.randomUUID().toString())
            .put("kind", kind).put("date", date).put("amount", amount)
            .put("createdAt", RevenueMath.date("yyyy-MM-dd'T'HH:mm:ss", System.currentTimeMillis()));
        if (category != null) entry.put("category", category);
        return op("add_entry").put("entry", entry);
    }
    /** Manual TikTok needs a month record; manual-only starts at csv=0. */
    private void ensureTikTokMonth(JSONArray ops, String month) throws Exception {
        if (csvBase(month) >= 0) return;
        for (int i = 0; i < ops.length(); i++) {
            JSONObject queued = ops.getJSONObject(i);
            if ("upsert_tiktok_month".equals(queued.optString("type"))
                    && month.equals(queued.optString("month"))) return;
        }
        ops.put(op("upsert_tiktok_month").put("month", month)
            .put("tiktokCsv", 0).put("fileName", "").put("entryCount", 0)
            .put("source", "manual-only").put("csvDailyComplete", false)
            .put("daily", new JSONObject()));
    }

    static synchronized void archiveCoupon(Context c, String month, long amount) {
        if (!RevenueMath.validMonth(month) || amount < 0 || amount > MAX)
            throw new IllegalArgumentException("Coupon月次履歴が不正です");
        SharedPreferences p = RevenueStore.prefs(c);
        try {
            // Legacy archive stays updated for rollback to code52.
            JSONObject months = new JSONObject(p.getString(COUPON_HISTORY, "{}"));
            if (!(months.has(month) && months.getLong(month) == amount)) {
                if (months.length() >= 240 && !months.has(month))
                    throw new IllegalStateException("Coupon月次履歴の保存上限です");
                months.put(month, amount);
                if (!p.edit().putString(COUPON_HISTORY, months.toString()).commit())
                    throw new IllegalStateException("Coupon月次履歴を保存できませんでした");
            }
            // Canonical cache archive is what display reads. Once
            // migrated with a key configured, the state response is the
            // Coupon monthly source: the legacy monthly endpoint cannot
            // distinguish "no row yet" from a confirmed zero, so its
            // value must not fabricate an archive month. The legacy
            // archive above still updates for rollback.
            synchronized (BackupCoordinator.LOCK) {
                JSONObject cache = ResultCache.ensure(c);
                if (cache.optBoolean("localMigrated", false) && ResultToken.isSet(c))
                    return;
                JSONObject state = ResultSyncCore.state(cache);
                JSONObject coupon = CanonicalState.couponMonthly(state);
                if (!coupon.has(month) || coupon.getLong(month) != amount) {
                    coupon.put(month, amount);
                    state.put("couponMonthly", coupon);
                    cache.put("state", state);
                    ResultCache.save(c, cache);
                }
            }
        } catch (org.json.JSONException e) {
            throw new IllegalStateException("Coupon月次履歴が不正です", e);
        } catch (Exception e) {
            throw new IllegalStateException("Coupon月次履歴を保存できませんでした", e);
        }
    }
    JSONObject couponHistory() throws Exception {
        return CanonicalState.couponMonthly(state());
    }
    List<String> archivedCouponMonths() throws Exception {
        return CanonicalState.sortedKeys(couponHistory());
    }

    /** Legacy-shaped snapshot (backup file / migration file compatibility). */
    JSONObject snapshot() throws Exception {
        JSONObject state = state();
        JSONObject root = new JSONObject().put("format", FORMAT).put("version", 1);
        JSONObject months = new JSONObject();
        JSONObject canonicalMonths = CanonicalState.months(state);
        JSONObject coupon = CanonicalState.couponMonthly(state);
        java.util.TreeSet<String> all = new java.util.TreeSet<>();
        all.addAll(CanonicalState.sortedKeys(canonicalMonths));
        all.addAll(CanonicalState.sortedKeys(coupon));
        for (String month : all) {
            JSONObject rec = canonicalMonths.optJSONObject(month);
            JSONObject out = new JSONObject();
            if (rec != null) {
                if (!rec.isNull("tiktokCsv")) out.put("csv", rec.getLong("tiktokCsv"));
                if (!rec.optString("fileName").isEmpty()) out.put("file", rec.optString("fileName"));
                if (rec.optInt("entryCount") != 0) out.put("count", rec.optInt("entryCount"));
                if (!rec.optString("source").isEmpty()) out.put("source", rec.optString("source"));
                if (rec.optBoolean("csvDailyComplete", false)) {
                    out.put("csvDaily", rec.optJSONObject("daily"));
                    out.put("csvDailyComplete", true);
                    if (rec.has("csvCoveredThrough"))
                        out.put("csvCoveredThrough", rec.getString("csvCoveredThrough"));
                }
            }
            if (coupon.has(month)) out.put("coupon", coupon.getLong(month));
            months.put(month, out);
        }
        root.put("months", months);
        root.put("manual", legacyRows("manual_tiktok"));
        root.put("couponManual", legacyRows("manual_coupon"));
        root.put("losses", legacyRows("loss"));
        MonthSummary current = summary(month());
        root.put("goals", new JSONObject()
            .put("tiktok", current.tiktokGoal > 0 ? current.tiktokGoal : 500000L)
            .put("coupon", current.couponGoal > 0 ? current.couponGoal : 500000L));
        return root;
    }
    private JSONArray legacyRows(String kind) throws Exception {
        JSONArray out = new JSONArray();
        JSONArray entries = CanonicalState.entries(state());
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = entries.getJSONObject(i);
            if (!kind.equals(e.optString("kind")) || e.has("deletedAt")) continue;
            JSONObject row = new JSONObject().put("id", e.getString("id"))
                .put("date", e.getString("date")).put("amount", e.getLong("amount"));
            if ("loss".equals(kind)) row.put("category", e.getString("category"));
            out.put(row);
        }
        return out;
    }
    JSONObject months() throws Exception { return snapshot().getJSONObject("months"); }
    JSONArray manual() throws Exception { return legacyRows("manual_tiktok"); }
    JSONArray losses() {
        try { return legacyRows("loss"); } catch (Exception e) { return new JSONArray(); }
    }
    JSONArray couponManual() {
        try { return legacyRows("manual_coupon"); } catch (Exception e) { return new JSONArray(); }
    }

    long couponManualTotal(String month) throws Exception {
        requireMonth(month);
        return summary(month).couponManual;
    }
    static String requireCategory(String category) {
        if (!"tiktok".equals(category) && !"coupon".equals(category))
            throw new IllegalArgumentException("損失の種類が不正です");
        return category;
    }
    long lossTotal(String month, String category) throws Exception {
        requireMonth(month); requireCategory(category);
        MonthSummary s = summary(month);
        return "tiktok".equals(category) ? s.tiktokLoss : s.couponLoss;
    }
    long netTikTok(String month) throws Exception { return summary(month).tiktokNet; }
    long netCoupon(String month) throws Exception { return summary(month).couponNet; }
    long netTotal(String month) throws Exception { return summary(month).totalNet; }
    JSONObject goals() throws Exception {
        MonthSummary s = summary(month());
        return new JSONObject()
            .put("tiktok", s.tiktokGoal > 0 ? s.tiktokGoal : 500000L)
            .put("coupon", s.couponGoal > 0 ? s.couponGoal : 500000L);
    }
    String month() { return ResultCache.currentMonth(); }
    static long safe(long n, boolean positive) {
        if (n < 0 || n > MAX || (positive && n == 0))
            throw new IllegalArgumentException("金額の範囲を確認してください");
        return n;
    }
    static long parseAmount(String text, boolean positive) {
        String v = text.replace(",", "").replace("¥", "").trim();
        if (!v.matches("[0-9]{1,16}"))
            throw new IllegalArgumentException("金額は0以上の整数で入力してください");
        return safe(Long.parseLong(v), positive);
    }
    static String requireMonth(String s) {
        if (!RevenueMath.validMonth(s)) throw new IllegalArgumentException("対象月が不正です");
        return s;
    }
    static long plus(long a, long b) {
        if (a < 0 || b < 0 || a > MAX - b)
            throw new IllegalArgumentException("金額が上限を超えています");
        return a + b;
    }
    long goal(String key) throws Exception { return goals().getLong(key); }
    /** Goal change applies from the current month onward (§6). */
    void setGoals(long t, long c) throws Exception {
        safe(t, true); safe(c, true); plus(t, c);
        apply(new JSONArray().put(op("set_goal").put("month", month())
            .put("coupon", c).put("tiktok", t)));
    }
    long csvBase(String key) throws Exception {
        JSONObject rec = CanonicalState.months(state()).optJSONObject(key);
        return rec == null || rec.isNull("tiktokCsv") ? -1 : rec.optLong("tiktokCsv", -1);
    }
    long manualTotal(String key) throws Exception { return summary(key).tiktokManual; }
    long tiktok(String key) throws Exception { return summary(key).tiktokGross; }
    long couponLedger(String key) throws Exception { return summary(key).couponLedger; }
    long coupon(String key) throws Exception { return summary(key).couponGross; }

    void setCsv(String key, long amount, String filename, int count) throws Exception {
        saveCsv(key, amount, filename, count, null, false, "");
    }
    void setCsv(String key, VatonRevenueCsv.CsvResult parsed, String filename) throws Exception {
        setCsv(key, parsed, filename, "");
    }
    void setCsv(String key, VatonRevenueCsv.CsvResult parsed, String filename, String acquired) throws Exception {
        if (parsed.datesComplete && !key.equals(parsed.datesMonth))
            throw new IllegalArgumentException("CSVの日付と対象月が一致しません");
        saveCsv(key, parsed.total, filename, parsed.count, parsed.days,
            parsed.datesComplete && key.equals(parsed.datesMonth), acquired);
    }
    private void saveCsv(String key, long amount, String filename, int count,
                         java.util.Map<String, Long> dayAmounts, boolean complete,
                         String acquired) throws Exception {
        requireMonth(key); safe(amount, false);
        JSONObject existing = CanonicalState.months(state()).optJSONObject(key);
        if (!complete && existing != null && existing.optBoolean("csvDailyComplete", false))
            throw new IllegalArgumentException("保存済みの日別履歴を更新するには日付付きCSVを選んでください");
        JSONObject op = op("upsert_tiktok_month").put("month", key)
            .put("tiktokCsv", amount).put("fileName", filename)
            .put("entryCount", count).put("source", "csv")
            .put("csvDailyComplete", complete);
        JSONObject daily = new JSONObject();
        if (complete && dayAmounts != null) {
            long checked = 0;
            for (java.util.Map.Entry<String, Long> entry : dayAmounts.entrySet()) {
                checkDate(entry.getKey());
                if (!entry.getKey().startsWith(key + "-"))
                    throw new IllegalArgumentException("CSVの日付が対象月と一致しません");
                checked = plus(checked, safe(entry.getValue(), false));
                daily.put(entry.getKey(), entry.getValue());
            }
            if (checked != amount)
                throw new IllegalArgumentException("CSVの日別合計が月計と一致しません");
            if (!acquired.isEmpty()) {
                checkDate(acquired);
                if (acquired.compareTo(RevenueMath.date("yyyy-MM-dd", System.currentTimeMillis())) > 0)
                    throw new IllegalArgumentException("CSV取得日は今日以前を入力してください");
                for (String day : dayAmounts.keySet())
                    if (day.compareTo(acquired) > 0)
                        throw new IllegalArgumentException("CSV取得日はCSVの明細日以降を入力してください");
                String last = String.format(Locale.US, "%s-%02d", key,
                    CalendarDateMath.daysInMonth(key));
                op.put("csvCoveredThrough", acquired.compareTo(last) > 0 ? last : acquired);
            }
        }
        op.put("daily", daily);
        apply(new JSONArray().put(op));
    }

    void addManual(String date, long amount) throws Exception {
        checkDate(date); safe(amount, true);
        if (manual().length() >= 10000) throw new IllegalArgumentException("履歴件数の上限です");
        JSONArray ops = new JSONArray();
        ensureTikTokMonth(ops, date.substring(0, 7));
        ops.put(entryOp("manual_tiktok", date, null, amount));
        apply(ops);
    }
    void addLoss(String date, String category, long amount) throws Exception {
        checkDate(date); requireCategory(category); safe(amount, true);
        if (losses().length() >= 10000) throw new IllegalArgumentException("損失履歴件数の上限です");
        apply(new JSONArray().put(entryOp("loss", date, category, amount)));
    }
    void updateLoss(String id, String date, String category, long amount) throws Exception {
        checkDate(date); requireCategory(category); safe(amount, true);
        apply(new JSONArray().put(op("update_entry").put("id", id)
            .put("date", date).put("category", category).put("amount", amount)));
    }
    void deleteLoss(String id) throws Exception { deleteEntry(id); }
    void addCouponManual(String date, long amount) throws Exception {
        checkDate(date); safe(amount, true);
        if (couponManual().length() >= 10000)
            throw new IllegalArgumentException("クーポン収益の手動追加履歴件数の上限です");
        apply(new JSONArray().put(entryOp("manual_coupon", date, null, amount)));
    }
    void updateCouponManual(String id, String date, long amount) throws Exception {
        checkDate(date); safe(amount, true);
        apply(new JSONArray().put(op("update_entry").put("id", id)
            .put("date", date).put("amount", amount)));
    }
    void deleteCouponManual(String id) throws Exception { deleteEntry(id); }
    void deleteManual(String id) throws Exception { deleteEntry(id); }
    void updateManual(String id, String date, long amount) throws Exception {
        checkDate(date); safe(amount, true);
        JSONArray ops = new JSONArray();
        ensureTikTokMonth(ops, date.substring(0, 7));
        ops.put(op("update_entry").put("id", id).put("date", date).put("amount", amount));
        apply(ops);
    }
    private void deleteEntry(String id) throws Exception {
        apply(new JSONArray().put(op("delete_entry").put("id", id)
            .put("deletedAt", RevenueMath.date("yyyy-MM-dd'T'HH:mm:ss", System.currentTimeMillis()))));
    }

    void projectWidget() throws Exception {
        synchronized (BackupCoordinator.LOCK) { ResultCache.ensure(context); }
        ResultCache.renderAll(context);
    }
    String backup() throws Exception { return snapshot().toString(); }

    /**
     * Legacy migration/backup JSON import: converted to canonical ops
     * (§4-4). Before migration it replaces the provisional copy; after
     * migration it is a replace_state op so server history keeps the
     * pre-import state.
     */
    void replaceFromJson(String json) throws Exception {
        if (json.length() > 2_000_000) throw new IllegalArgumentException("ファイルが大きすぎます");
        JSONObject incoming = new JSONObject(json);
        validate(incoming);
        JSONObject converted = LegacyMigration.convert(incoming, null, "", -1, "", -1,
            -1, -1, month());
        // The legacy file's Coupon month values are an archive snapshot;
        // keep any fresher archive the cache already holds.
        JSONObject currentCoupon = couponHistory();
        JSONObject merged = CanonicalState.couponMonthly(converted);
        for (String m : CanonicalState.sortedKeys(currentCoupon))
            merged.put(m, currentCoupon.get(m));
        converted.put("couponMonthly", merged);
        String outOfRange = CanonicalState.firstOutOfRange(converted);
        if (outOfRange != null)
            throw new IllegalArgumentException(
                "2026-10より前のデータ（" + outOfRange + "）は正本へ取り込めません");
        JSONObject cache = cache();
        if (!cache.optBoolean("localMigrated", false)) {
            JSONObject rebuilt = ResultSyncCore.newCache(converted,
                ResultCache.legacyFingerprint(preferences));
            rebuilt.put("nativeOwner", true);
            rebuilt.put("canonicalImported", true);
            if (cache.has("serverMigrated"))
                rebuilt.put("serverMigrated", cache.getBoolean("serverMigrated"));
            ResultCache.save(context, rebuilt);
            ResultCache.renderAll(context);
            return;
        }
        apply(new JSONArray().put(op("replace_state").put("state", converted)));
    }

    /** Canonical export import (§9): replace through ops, history kept. */
    void replaceCanonical(JSONObject imported) throws Exception {
        String outOfRange = CanonicalState.firstOutOfRange(imported);
        if (outOfRange != null)
            throw new IllegalArgumentException(
                "2026-10より前のデータ（" + outOfRange + "）は正本へ取り込めません");
        JSONObject cache = cache();
        if (!cache.optBoolean("localMigrated", false)) {
            JSONObject rebuilt = ResultSyncCore.newCache(imported,
                ResultCache.legacyFingerprint(preferences));
            rebuilt.put("nativeOwner", true);
            rebuilt.put("canonicalImported", true);
            ResultCache.save(context, rebuilt);
            ResultCache.renderAll(context);
            return;
        }
        apply(new JSONArray().put(op("replace_state").put("state", imported)));
    }
    static void checkDate(String date) throws Exception {
        if(!date.matches("20[0-9]{2}-(0[1-9]|1[0-2])-([0-2][0-9]|3[01])"))
            throw new IllegalArgumentException("日付はyyyy-MM-dd形式で入力してください");
        SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
        format.setLenient(false);
        if(!date.equals(format.format(format.parse(date))))
            throw new IllegalArgumentException("存在しない日付です");
    }
    static long strictNumber(Object raw,boolean positive) {
        if(!(raw instanceof Number))throw new IllegalArgumentException("金額は数値で指定してください");
        double n=((Number)raw).doubleValue();
        if(!Double.isFinite(n)||n!=Math.floor(n)||n<0||n>MAX||(positive&&n==0))
            throw new IllegalArgumentException("金額に不正な値が含まれています");
        return (long)n;
    }
    static void validate(JSONObject root) throws Exception {
        if(!FORMAT.equals(root.optString("format"))||root.optInt("version")!=1)
            throw new IllegalArgumentException("Aruno-Resultの移行ファイルではありません");
        JSONObject months=root.getJSONObject("months");
        if(months.length()>240)throw new IllegalArgumentException("月別履歴が多すぎます");
        Iterator<String> keys=months.keys();
        while(keys.hasNext()) {
            String k=requireMonth(keys.next());JSONObject v=months.getJSONObject(k);
            if(v.has("csv"))strictNumber(v.get("csv"),false);
            if(v.has("coupon"))strictNumber(v.get("coupon"),false);
            if(v.has("csvDaily")||v.has("csvDailyComplete")){
                if(!v.optBoolean("csvDailyComplete",false)||!v.has("csv"))
                    throw new IllegalArgumentException("日別CSVの集計状態が不正です");
                long base=strictNumber(v.get("csv"),false);
                long[][] verify=new long[32][3];
                if(!CalendarRevenueData.applyDays(v.optJSONObject("csvDaily"),k,base,verify,2))
                    throw new IllegalArgumentException("日別CSVと月計が一致しません");
            }
            if(v.has("csvCoveredThrough")){
                String date=v.getString("csvCoveredThrough");
                checkDate(date);
                if(!date.startsWith(k+"-")||!v.optBoolean("csvDailyComplete",false))
                    throw new IllegalArgumentException("CSVの取得範囲が不正です");
                Iterator<String> dates=v.getJSONObject("csvDaily").keys();
                while(dates.hasNext())if(dates.next().compareTo(date)>0)
                    throw new IllegalArgumentException("CSV明細が取得日を超えています");
            }
        }
        JSONArray manual=root.getJSONArray("manual");
        if(manual.length()>10000)throw new IllegalArgumentException("手動追加履歴が多すぎます");
        java.util.HashSet<String> ids=new java.util.HashSet<>();
        for(int i=0;i<manual.length();i++) {
            JSONObject row=manual.getJSONObject(i);
            String date=row.getString("date");
            checkDate(date);
            String id=row.getString("id");
            if(!ids.add(id)||id.length()>100||id.isEmpty())throw new IllegalArgumentException("履歴IDが重複しています");
            strictNumber(row.get("amount"),true);
            JSONObject base=months.optJSONObject(date.substring(0,7));
            if(base==null||!base.has("csv"))throw new IllegalArgumentException("手動追加の月にCSV元データがありません");
        }
        JSONArray losses=root.optJSONArray("losses");
        if(root.has("losses")&&losses==null)throw new IllegalArgumentException("損失履歴が不正です");
        if(losses!=null){
            if(losses.length()>10000)throw new IllegalArgumentException("損失履歴が多すぎます");
            java.util.HashSet<String> lossIds=new java.util.HashSet<>();
            java.util.Map<String,Long> categoryTotals=new java.util.HashMap<>();
            java.util.Map<String,Long> dailyTotals=new java.util.HashMap<>();
            for(int i=0;i<losses.length();i++){
                JSONObject row=losses.getJSONObject(i);
                String date=row.getString("date");
                checkDate(date);
                String category=requireCategory(row.getString("category"));
                long amount=strictNumber(row.get("amount"),true);
                // Validate the losses themselves, including months without CSV data,
                // and the combined per-day loss used by the calendar.
                String monthCategory=date.substring(0,7)+"/"+category;
                categoryTotals.put(monthCategory,plus(categoryTotals.getOrDefault(monthCategory,0L),amount));
                dailyTotals.put(date,plus(dailyTotals.getOrDefault(date,0L),amount));
                String id=row.getString("id");
                if(id.isEmpty()||id.length()>100||!lossIds.add(id))
                    throw new IllegalArgumentException("損失履歴IDが不正です");
            }
        }
        JSONArray couponManual=root.optJSONArray("couponManual");
        if(root.has("couponManual")&&couponManual==null)
            throw new IllegalArgumentException("クーポン収益の手動追加履歴が不正です");
        java.util.Map<String,Long> couponManualByMonth=new java.util.HashMap<>();
        if(couponManual!=null){
            if(couponManual.length()>10000)
                throw new IllegalArgumentException("クーポン収益の手動追加履歴が多すぎます");
            java.util.HashSet<String> couponManualIds=new java.util.HashSet<>();
            for(int i=0;i<couponManual.length();i++){
                JSONObject row=couponManual.getJSONObject(i);
                String date=row.getString("date");
                checkDate(date);
                long amount=strictNumber(row.get("amount"),true);
                String month=date.substring(0,7);
                couponManualByMonth.put(month,
                    plus(couponManualByMonth.getOrDefault(month,0L),amount));
                String id=row.getString("id");
                if(id.isEmpty()||id.length()>100||!couponManualIds.add(id))
                    throw new IllegalArgumentException("クーポン収益の手動追加履歴IDが不正です");
            }
            // The display gross (Ledger value recorded in months, when
            // present, plus manual additions) must stay projectable.
            for(java.util.Map.Entry<String,Long> entry:couponManualByMonth.entrySet()){
                JSONObject base=months.optJSONObject(entry.getKey());
                if(base!=null&&base.has("coupon"))
                    plus(strictNumber(base.get("coupon"),false),entry.getValue());
            }
        }
        JSONObject goals=root.getJSONObject("goals");
        plus(strictNumber(goals.get("tiktok"),true),strictNumber(goals.get("coupon"),true));
        // Ensure totals can be projected without overflow. Aggregate the
        // manual rows once instead of rescanning them for every month (2-3).
        java.util.Map<String,Long> manualByMonth=new java.util.HashMap<>();
        for(int i=0;i<manual.length();i++) {
            JSONObject row=manual.getJSONObject(i);
            String m=row.getString("date").substring(0,7);
            Long current=manualByMonth.get(m);
            manualByMonth.put(m,plus(current==null?0L:current,row.getLong("amount")));
        }
        for(Iterator<String> it=months.keys();it.hasNext();) {
            String m=it.next();long base=months.getJSONObject(m).optLong("csv",-1);
            if(base>=0)plus(base,manualByMonth.getOrDefault(m,0L));
        }
    }
}
