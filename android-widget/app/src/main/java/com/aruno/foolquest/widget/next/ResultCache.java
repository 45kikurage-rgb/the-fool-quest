package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Device copy of the canonical state (code53 §3): resultCacheV1 holds
 * state + revision + fetched time + unsent ops. Display reads only this.
 * Legacy keys stay untouched as the rollback path. Before migration the
 * cache is a provisional conversion of the legacy data, so display is
 * unchanged until the user confirms migration.
 */
final class ResultCache {
    static final String KEY = "resultCacheV1";
    private static final ExecutorService SYNC = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean SYNCING = new AtomicBoolean(false);

    private ResultCache() {}

    static String currentMonth() { return RevenueMath.month(System.currentTimeMillis()); }

    static String legacyFingerprint(SharedPreferences p) throws Exception {
        return BackupFormat.sha(p.getString("nativeRevenueV1", "") + "\n"
            + p.getString("couponRevenueMonthlyV1", "") + "\n"
            + p.getString("couponMonth", "") + "/" + p.getLong("coupon", -1) + "\n"
            + p.getString("importMonth", "") + "/" + p.getLong("tiktok", -1));
    }

    private static JSONObject provisional(SharedPreferences p) throws Exception {
        String nativeRaw = p.getString("nativeRevenueV1", "");
        JSONObject nativeState = nativeRaw.isEmpty() ? null : new JSONObject(nativeRaw);
        String archiveRaw = p.getString("couponRevenueMonthlyV1", "");
        JSONObject archive = archiveRaw.isEmpty() ? null : new JSONObject(archiveRaw);
        return LegacyMigration.convert(nativeState, archive,
            p.getString("couponMonth", ""), p.getLong("coupon", -1),
            p.getString("importMonth", ""), p.getLong("tiktok", -1),
            p.getLong("goalCoupon", -1), p.getLong("goalTiktok", -1),
            currentMonth());
    }

    /** Load the cache, creating the provisional conversion on first use. */
    static JSONObject ensure(Context c) throws Exception {
        synchronized (BackupCoordinator.LOCK) {
            SharedPreferences p = RevenueStore.prefs(c);
            String raw = p.getString(KEY, "");
            if (!raw.isEmpty()) {
                JSONObject cache = new JSONObject(raw);
                // A legacy restore before migration replaces the legacy
                // keys; rebuild the provisional copy so it takes effect.
                if (!cache.optBoolean("localMigrated", false)
                        && !cache.optBoolean("canonicalImported", false)
                        && !ResultSyncCore.hasPending(cache)
                        && !legacyFingerprint(p).equals(cache.optString("legacyFingerprint"))) {
                    JSONObject rebuilt = ResultSyncCore.newCache(provisional(p), legacyFingerprint(p));
                    rebuilt.put("nativeOwner", cache.optBoolean("nativeOwner", false));
                    if (cache.has("serverMigrated"))
                        rebuilt.put("serverMigrated", cache.getBoolean("serverMigrated"));
                    save(c, rebuilt);
                    return rebuilt;
                }
                return cache;
            }
            JSONObject cache = ResultSyncCore.newCache(provisional(p), legacyFingerprint(p));
            save(c, cache);
            return cache;
        }
    }

    static void save(Context c, JSONObject cache) throws Exception {
        synchronized (BackupCoordinator.LOCK) {
            if (!RevenueStore.prefs(c).edit().putString(KEY, cache.toString()).commit())
                throw new IllegalStateException("端末に保存できませんでした");
        }
    }

    /**
     * First code53 launch: keep a pre-migration safety generation before
     * anything writes the new cache (external folder may be unselected;
     * the generation still stays on device).
     */
    static void ensureSafetyBackup(Context c) {
        try {
            synchronized (BackupCoordinator.LOCK) {
                SharedPreferences p = RevenueStore.prefs(c);
                if (!p.getString(KEY, "").isEmpty()) return;
                if (p.getString("nativeRevenueV1", "").isEmpty()
                        && p.getString("couponRevenueMonthlyV1", "").isEmpty()) return;
                BackupCoordinator.get(c).capture("safety", true);
            }
        } catch (Exception failure) {
            BackupCoordinator.get(c).failure(failure);
        }
    }

    /** Apply ops locally, queue them for sending, persist, render, sync. */
    static JSONObject applyLocal(Context c, JSONArray ops) throws Exception {
        JSONObject cache;
        synchronized (BackupCoordinator.LOCK) {
            cache = ensure(c);
            JSONObject state = CanonicalState.applyOps(ResultSyncCore.state(cache), ops);
            cache.put("state", state);
            // A migrate/replace payload already contains every earlier
            // unsent edit, so the queue restarts from this op.
            for (int i = 0; i < ops.length(); i++) {
                String type = ops.getJSONObject(i).optString("type");
                if ("migrate".equals(type) || "replace_state".equals(type)) {
                    cache.put("pendingOps", new JSONArray());
                    cache.remove("pendingRequestId");
                }
            }
            ResultSyncCore.queue(cache, ops, UUID.randomUUID().toString());
            save(c, cache);
        }
        renderAll(c);
        requestSync(c, null);
        return cache;
    }

    static void renderAll(Context c) {
        try { RevenueWidget.renderAll(c); } catch (RuntimeException ignored) {}
        try { CalendarWidget.renderAll(c); } catch (RuntimeException ignored) {}
    }

    interface SyncCallback { void done(String status, String message); }

    /** Background sync round; callback (nullable) runs on the sync thread. */
    static void requestSync(Context c, SyncCallback callback) {
        Context app = c.getApplicationContext();
        if (ResultApi.create(app) == null) {
            if (callback != null) callback.done("nokey", "接続キーが未設定です");
            return;
        }
        if (!SYNCING.compareAndSet(false, true)) {
            if (callback != null) callback.done("busy", "同期中です");
            return;
        }
        SYNC.execute(() -> {
            String status = "error", message = "";
            try {
                ResultSyncCore.Outcome outcome = doSync(app);
                status = outcome.status; message = outcome.message;
            } catch (Exception failure) {
                message = failure.getMessage() == null ? "同期できませんでした" : failure.getMessage();
            } finally {
                SYNCING.set(false);
                renderAll(app);
                if (callback != null) callback.done(status, message);
            }
        });
    }

    /**
     * Network runs outside the preference lock so the UI never waits on
     * it; ops queued while syncing are reapplied onto the synced cache.
     */
    private static ResultSyncCore.Outcome doSync(Context app) throws Exception {
        JSONObject before;
        synchronized (BackupCoordinator.LOCK) { before = ensure(app); }
        ResultSyncCore.Outcome outcome = ResultSyncCore.sync(before, ResultApi.create(app),
            deviceLabel(app), System.currentTimeMillis(),
            () -> UUID.randomUUID().toString());
        synchronized (BackupCoordinator.LOCK) {
            JSONObject now = ensure(app);
            java.util.Set<String> known = new java.util.HashSet<>();
            JSONArray beforePending = ResultSyncCore.pending(before);
            for (int i = 0; i < beforePending.length(); i++)
                known.add(beforePending.getJSONObject(i).optString("op_id"));
            JSONArray fresh = new JSONArray();
            JSONArray nowPending = ResultSyncCore.pending(now);
            for (int i = 0; i < nowPending.length(); i++) {
                JSONObject op = nowPending.getJSONObject(i);
                if (!known.contains(op.optString("op_id"))) fresh.put(op);
            }
            JSONObject merged = outcome.cache;
            if (fresh.length() > 0) {
                merged.put("state", CanonicalState.applyOps(
                    ResultSyncCore.state(merged), fresh));
                ResultSyncCore.queue(merged, fresh, UUID.randomUUID().toString());
            }
            save(app, merged);
            outcome.cache = merged;
        }
        return outcome;
    }

    /** Synchronous sync for the periodic/manual update job. */
    static String syncNow(Context c) {
        if (ResultApi.create(c) == null) return "nokey";
        if (!SYNCING.compareAndSet(false, true)) return "busy";
        try {
            return doSync(c).status;
        } catch (Exception failure) {
            return "error";
        } finally {
            SYNCING.set(false);
        }
    }

    private static String deviceLabel(Context c) {
        // Ledger requires a non-blank label of at most 100 chars without
        // control characters or URL-like text.
        String label = (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            .replaceAll("[\\x00-\\x1f\\x7f]", "").trim();
        if (label.length() > 100) label = label.substring(0, 100).trim();
        return label.isEmpty() ? "Android" : label;
    }

    /**
     * Drop queued ops without sending them. Used when adopting an
     * already-migrated server over this device's unmigrated data: the
     * confirmation promises this device's data is not sent, and queued
     * edits must not ride along through the conflict-reapply path.
     */
    static void discardPending(Context c) throws Exception {
        synchronized (BackupCoordinator.LOCK) {
            JSONObject cache = ensure(c);
            cache.put("pendingOps", new JSONArray());
            cache.remove("pendingRequestId");
            save(c, cache);
        }
    }

    /**
     * A legacy backup restore replaced the legacy keys. Convert it into
     * canonical ops (§4-4): before migration it becomes the provisional
     * state; after migration it is a replace_state op, so the server
     * generation history keeps the pre-restore state.
     */
    static void legacyRestored(Context c, boolean cacheFromBackup) throws Exception {
        synchronized (BackupCoordinator.LOCK) {
            SharedPreferences p = RevenueStore.prefs(c);
            String raw = p.getString(KEY, "");
            JSONObject cache = raw.isEmpty() ? null : new JSONObject(raw);
            if (cacheFromBackup && cache != null) {
                // The backup carried the canonical cache itself: keep its
                // state (entries included) and only refresh the Coupon
                // archive from the merged legacy projection, which the
                // restore already reconciled with the latest values.
                JSONObject state = ResultSyncCore.state(cache);
                JSONObject coupon = CanonicalState.couponMonthly(state);
                String archiveRaw = p.getString("couponRevenueMonthlyV1", "");
                if (!archiveRaw.isEmpty()) {
                    JSONObject archive = new JSONObject(archiveRaw);
                    for (String month : CanonicalState.sortedKeys(archive))
                        coupon.put(month, archive.getLong(month));
                }
                String flatMonth = p.getString("couponMonth", "");
                if (RevenueMath.validMonth(flatMonth) && p.getLong("coupon", -1) >= 0)
                    coupon.put(flatMonth, p.getLong("coupon", -1));
                state.put("couponMonthly", coupon);
                cache.put("state", state);
                cache.put("legacyFingerprint", legacyFingerprint(p));
                save(c, cache);
                renderAll(c);
                requestSync(c, null);
                return;
            }
            JSONObject converted = provisional(p);
            if (cache == null || !cache.optBoolean("localMigrated", false)) {
                JSONObject rebuilt = ResultSyncCore.newCache(converted, legacyFingerprint(p));
                if (cache != null) {
                    rebuilt.put("nativeOwner", cache.optBoolean("nativeOwner", false));
                    if (cache.has("serverMigrated"))
                        rebuilt.put("serverMigrated", cache.getBoolean("serverMigrated"));
                }
                save(c, rebuilt);
                renderAll(c);
                return;
            }
            JSONObject op = new JSONObject().put("op_id", UUID.randomUUID().toString())
                .put("type", "replace_state")
                .put("state", converted);
            JSONArray ops = new JSONArray().put(op);
            JSONObject state = CanonicalState.applyOps(ResultSyncCore.state(cache), ops);
            cache.put("state", state);
            cache.put("pendingOps", new JSONArray());
            cache.remove("pendingRequestId");
            ResultSyncCore.queue(cache, ops, UUID.randomUUID().toString());
            save(c, cache);
        }
        renderAll(c);
        requestSync(c, null);
    }

    /** Management-screen status lines: fetched time + unsent changes. */
    static String statusText(Context c) {
        try {
            JSONObject cache = ensure(c);
            StringBuilder out = new StringBuilder();
            if (!ResultToken.isSet(c)) out.append("正本：接続キー未設定（端末内の控えで表示中）");
            else if (!cache.optBoolean("localMigrated", false))
                out.append(cache.has("serverMigrated") && !cache.optBoolean("serverMigrated", true)
                    ? "正本：未移行（移行の確認ができます）" : "正本：未移行");
            else out.append("正本：移行済み（版").append(cache.optLong("revision", 0)).append("）");
            long fetchedAt = cache.optLong("fetchedAt", 0);
            out.append("\n取得時刻：").append(fetchedAt == 0 ? "未取得"
                : RevenueMath.date("yyyy-MM-dd HH:mm", fetchedAt));
            int pending = ResultSyncCore.pending(cache).length();
            if (pending > 0) {
                out.append("\n未送信の変更があります（").append(pending).append("件）");
                String syncError = cache.optString("lastSyncError", "");
                if ("error".equals(syncError) || "conflict".equals(syncError))
                    out.append("\n前回の送信は完了していません。自動で再送します。");
            }
            return out.toString();
        } catch (Exception invalid) {
            return "正本の状態を確認できません";
        }
    }
}
