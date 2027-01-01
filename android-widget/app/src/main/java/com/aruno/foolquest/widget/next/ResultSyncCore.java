package com.aruno.foolquest.widget.next;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Device cache + sync decisions (code53 §2-3), pure and transport-free.
 * Cache shape (stored under resultCacheV1):
 * {state, revision, fetchedAt, pendingOps, pendingRequestId,
 *  serverMigrated (true/false/absent=unknown), localMigrated,
 *  legacyFingerprint, lastSyncError}
 * Display always reads state; pending ops are already applied to it.
 */
final class ResultSyncCore {
    interface Transport {
        Response getState() throws Exception;
        Response postOps(JSONObject request) throws Exception;
    }
    static final class Response {
        final int status; final JSONObject body;
        Response(int status, JSONObject body) { this.status = status; this.body = body; }
    }
    static final class Outcome {
        JSONObject cache;
        String status;   // ok / offline / conflict / unmigrated / error
        String message = "";
    }

    private ResultSyncCore() {}

    static JSONObject newCache(JSONObject state, String legacyFingerprint) throws Exception {
        JSONObject cache = new JSONObject();
        cache.put("state", state);
        cache.put("revision", CanonicalState.revision(state));
        cache.put("fetchedAt", 0);
        cache.put("pendingOps", new JSONArray());
        cache.put("localMigrated", CanonicalState.migrated(state));
        cache.put("legacyFingerprint", legacyFingerprint == null ? "" : legacyFingerprint);
        return cache;
    }

    static JSONObject state(JSONObject cache) { return cache.optJSONObject("state"); }
    static JSONArray pending(JSONObject cache) {
        JSONArray p = cache.optJSONArray("pendingOps");
        return p == null ? new JSONArray() : p;
    }
    static boolean hasPending(JSONObject cache) { return pending(cache).length() > 0; }

    /** Queue ops already applied to the local state. */
    static void queue(JSONObject cache, JSONArray ops, String requestId) throws Exception {
        JSONArray pending = pending(cache);
        for (int i = 0; i < ops.length(); i++) pending.put(ops.getJSONObject(i));
        cache.put("pendingOps", pending);
        if (!cache.has("pendingRequestId") || cache.optString("pendingRequestId").isEmpty())
            cache.put("pendingRequestId", requestId);
    }

    /**
     * One sync round: resend pending ops (409 -> adopt server state,
     * reapply, resend), otherwise fetch state. Network failure keeps
     * everything and reports offline; nothing is dropped silently.
     * A migrate op that meets an already-migrated server is NOT applied
     * over it: it is dropped and reported as conflict so the UI can warn
     * that this device's unmigrated data was not sent.
     */
    static Outcome sync(JSONObject cacheIn, Transport transport, String deviceLabel,
                        long now, java.util.function.Supplier<String> newRequestId) throws Exception {
        Outcome outcome = new Outcome();
        JSONObject cache = new JSONObject(cacheIn.toString());
        outcome.cache = cache;
        try {
            // Attempts cover batch splitting (single-op migrate/replace,
            // 100-op ledger cap) plus conflict retries.
            for (int attempt = 0; attempt < 16; attempt++) {
                JSONArray pending = pending(cache);
                if (pending.length() == 0) {
                    Response response = transport.getState();
                    if (response.status == 401 || response.status == 403)
                        return finish(outcome, "error", "接続キーを確認してください");
                    if (response.status != 200)
                        return finish(outcome, "error", "正本を取得できませんでした（" + response.status + "）");
                    JSONObject server = CanonicalState.normalize(stateBody(response.body));
                    cache.put("serverMigrated", CanonicalState.migrated(server));
                    cache.put("fetchedAt", now);
                    cache.remove("lastSyncError");
                    if (CanonicalState.migrated(server)) {
                        adopt(cache, server);
                        return finish(outcome, "ok", "");
                    }
                    return finish(outcome, "unmigrated", "");
                }
                // The queue holds the internal form; conversion to the
                // ledger contract happens here, at send time (ResultWire).
                JSONArray batch = firstBatch(pending);
                JSONObject request = new JSONObject()
                    .put("base_revision", cache.optLong("revision", 0))
                    .put("device_label", deviceLabel)
                    .put("request_id", cache.optString("pendingRequestId", newRequestId.get()))
                    .put("ops", ResultWire.toLedgerOps(batch, state(cache)));
                Response response = transport.postOps(request);
                if (response.status == 200) {
                    boolean wasMigrate = hasOpType(batch, "migrate");
                    JSONArray remaining = new JSONArray();
                    for (int i = batch.length(); i < pending.length(); i++)
                        remaining.put(pending.getJSONObject(i));
                    cache.put("pendingOps", remaining);
                    cache.remove("lastSyncError");
                    cache.put("fetchedAt", now);
                    cache.put("serverMigrated", true);
                    if (wasMigrate) cache.put("localMigrated", true);
                    if (remaining.length() > 0) {
                        // More batches follow. Keep the local state (it
                        // already contains the remaining edits); only the
                        // revision advances. The final ack adopts the
                        // server state.
                        long revision = responseRevision(response);
                        if (revision < 0) {
                            Response fetched = transport.getState();
                            if (fetched.status != 200)
                                return finish(outcome, "error",
                                    "送信後の正本を取得できませんでした。未送信の変更は保持しています。");
                            revision = CanonicalState.revision(
                                CanonicalState.normalize(stateBody(fetched.body)));
                        }
                        cache.put("revision", revision);
                        state(cache).put("revision", revision);
                        state(cache).put("migrated", true);
                        cache.put("localMigrated", true);
                        cache.put("pendingRequestId", newRequestId.get());
                        continue;
                    }
                    cache.remove("pendingRequestId");
                    JSONObject serverState = optStateBody(response.body);
                    if (serverState != null) {
                        adopt(cache, CanonicalState.normalize(serverState));
                    } else if (response.body != null && response.body.has("revision")) {
                        long revision = response.body.getLong("revision");
                        cache.put("revision", revision);
                        state(cache).put("revision", revision);
                        state(cache).put("migrated", true);
                        cache.put("localMigrated", true);
                    } else {
                        // No revision echoed: fetch to learn where we stand.
                        Response fetched = transport.getState();
                        if (fetched.status == 200) {
                            JSONObject server = CanonicalState.normalize(stateBody(fetched.body));
                            if (CanonicalState.migrated(server)) adopt(cache, server);
                        }
                    }
                    return finish(outcome, "ok", "");
                }
                if (response.status == 409) {
                    JSONObject serverState = optStateBody(response.body);
                    if (serverState == null) {
                        Response fetched = transport.getState();
                        if (fetched.status != 200)
                            return finish(outcome, "error", "競合後の正本を取得できませんでした");
                        serverState = stateBody(fetched.body);
                    }
                    JSONObject server = CanonicalState.normalize(serverState);
                    cache.put("serverMigrated", CanonicalState.migrated(server));
                    cache.put("fetchedAt", now);
                    if (!CanonicalState.migrated(server)
                            && hasOpType(pending, "migrate")
                            && !"migrate".equals(pending.getJSONObject(0).optString("type"))) {
                        // Ops queued before a migrate are already inside
                        // its payload; sending them first would only meet
                        // RESULT_NOT_MIGRATED. Start from the migrate.
                        JSONArray trimmed = new JSONArray();
                        boolean seen = false;
                        for (int i = 0; i < pending.length(); i++) {
                            if ("migrate".equals(pending.getJSONObject(i).optString("type")))
                                seen = true;
                            if (seen) trimmed.put(pending.getJSONObject(i));
                        }
                        cache.put("pendingOps", trimmed);
                        cache.put("pendingRequestId", newRequestId.get());
                        continue;
                    }
                    if (!CanonicalState.migrated(server)
                            && !hasOpType(pending, "migrate")) {
                        // Server has no canonical data yet and nothing
                        // queued can create it. Keep the local copy and
                        // the queue; migration must run first.
                        return finish(outcome, "error",
                            "正本はまだ未移行です。移行を確認してから送信してください。未送信の変更は保持しています。");
                    }
                    if (hasOpType(pending, "migrate") && CanonicalState.migrated(server)) {
                        // Another device migrated first. Adopt the server
                        // state; this device's data stays in the legacy
                        // keys and the UI warns instead of overwriting.
                        cache.put("pendingOps", new JSONArray());
                        cache.remove("pendingRequestId");
                        adopt(cache, server);
                        return finish(outcome, "conflict",
                            "正本は移行済みでした。この端末のデータと未送信の変更は送信していません。旧データは端末内に残ります。");
                    }
                    JSONArray remaining = new JSONArray();
                    JSONObject reapplied = server;
                    for (int i = 0; i < pending.length(); i++) {
                        JSONObject op = pending.getJSONObject(i);
                        if ("restore_revision".equals(op.optString("type"))) {
                            remaining.put(op); continue;
                        }
                        try {
                            reapplied = CanonicalState.applyOp(reapplied, op);
                            remaining.put(op);
                        } catch (Exception inapplicable) {
                            // e.g. entry already deleted on the server:
                            // the server state already reflects the intent.
                        }
                    }
                    cache.put("state", reapplied);
                    cache.put("revision", CanonicalState.revision(server));
                    cache.put("pendingOps", remaining);
                    cache.put("pendingRequestId", newRequestId.get());
                    if (remaining.length() == 0) {
                        adopt(cache, server);
                        return finish(outcome, "ok", "");
                    }
                    continue;
                }
                if (response.status == 401 || response.status == 403)
                    return finish(outcome, "error", "接続キーを確認してください");
                if (response.status == 413)
                    return finish(outcome, "error", "データ量が正本の上限を超えています。未送信の変更は保持しています。");
                if (response.status == 400)
                    return finish(outcome, "error", "送信内容が正本の形式に合いませんでした。未送信の変更は保持しています。");
                return finish(outcome, "error", "送信できませんでした（" + response.status + "）。未送信の変更は保持しています。");
            }
            return finish(outcome, "error", "競合が続いています。未送信の変更は保持しています。");
        } catch (java.io.IOException offline) {
            cache.put("lastSyncError", "offline");
            return finish(outcome, "offline", "通信できませんでした。未送信の変更は保持しています。");
        }
    }

    private static Outcome finish(Outcome outcome, String status, String message) throws Exception {
        outcome.status = status; outcome.message = message;
        if (!"ok".equals(status) && !"unmigrated".equals(status))
            outcome.cache.put("lastSyncError", status);
        return outcome;
    }

    private static void adopt(JSONObject cache, JSONObject server) throws Exception {
        // Keep the freshest Coupon archive we hold if the server payload
        // somehow omits a month the monthly fetch already confirmed.
        JSONObject merged = CanonicalState.couponMonthly(server);
        JSONObject local = CanonicalState.couponMonthly(state(cache));
        for (String month : CanonicalState.sortedKeys(local))
            if (!merged.has(month)) merged.put(month, local.get(month));
        server.put("couponMonthly", merged);
        cache.put("state", server);
        cache.put("revision", CanonicalState.revision(server));
        cache.put("localMigrated", true);
    }

    /**
     * Next request batch from the queue head. migrate / replace_state /
     * restore_revision are single-op requests on the ledger, and one
     * request carries at most 100 ops; edits queued after a migrate or
     * replace (or more than 100 offline edits) go in following requests
     * instead of failing the whole queue with a 400.
     */
    private static JSONArray firstBatch(JSONArray pending) throws Exception {
        JSONArray batch = new JSONArray();
        for (int i = 0; i < pending.length() && batch.length() < 100; i++) {
            String type = pending.getJSONObject(i).optString("type");
            boolean single = "migrate".equals(type) || "replace_state".equals(type)
                || "restore_revision".equals(type);
            if (single && batch.length() > 0) break;
            batch.put(pending.getJSONObject(i));
            if (single) break;
        }
        return batch;
    }

    private static long responseRevision(Response response) throws Exception {
        JSONObject serverState = optStateBody(response.body);
        if (serverState != null)
            return CanonicalState.normalize(serverState).optLong("revision", -1);
        if (response.body != null && response.body.has("revision"))
            return response.body.getLong("revision");
        return -1;
    }

    private static boolean hasOpType(JSONArray ops, String type) {
        for (int i = 0; i < ops.length(); i++)
            if (type.equals(ops.optJSONObject(i) == null ? "" : ops.optJSONObject(i).optString("type")))
                return true;
        return false;
    }

    /** GET /state body may be the state itself or wrapped in {state:...}. */
    static JSONObject stateBody(JSONObject body) throws Exception {
        if (body == null) throw new IllegalArgumentException("正本の応答が空です");
        JSONObject inner = body.optJSONObject("state");
        return inner == null ? body : inner;
    }
    private static JSONObject optStateBody(JSONObject body) {
        if (body == null) return null;
        JSONObject inner = body.optJSONObject("state");
        if (inner != null) return inner;
        return body.has("months") || body.has("entries") ? body : null;
    }
}
