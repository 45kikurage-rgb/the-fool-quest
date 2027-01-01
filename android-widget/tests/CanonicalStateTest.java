package com.aruno.foolquest.widget.next;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * code53 canonical model tests with a real-format fixture
 * (2026-10..2027-01, unknown month, manual rows, losses, daily with and
 * without coverage). Run from scripts/test.sh extended suite.
 */
public final class CanonicalStateTest {
    static int checks;
    static void ok(boolean valid, String label) {
        checks++;
        if (!valid) throw new AssertionError(label);
    }
    static void eq(long actual, long expected, String label) {
        checks++;
        if (actual != expected)
            throw new AssertionError(label + ": expected " + expected + " got " + actual);
    }

    static JSONObject fixtureNative() throws Exception {
        return new JSONObject()
            .put("format", "the-fool-quest-migration").put("version", 1)
            .put("months", new JSONObject()
                .put("2026-10", new JSONObject().put("csv", 100000)
                    .put("file", "oct.csv").put("count", 2).put("source", "csv")
                    .put("csvDailyComplete", true)
                    .put("csvCoveredThrough", "2026-10-31")
                    .put("csvDaily", new JSONObject()
                        .put("2026-10-01", 60000).put("2026-10-02", 40000)))
                .put("2026-11", new JSONObject().put("csv", 0).put("source", "manual-only"))
                .put("2026-12", new JSONObject().put("source", "csv"))
                .put("2027-01", new JSONObject().put("csv", 50000)
                    .put("file", "jan.csv").put("count", 3).put("source", "csv")))
            .put("manual", new JSONArray()
                .put(row("m1", "2026-10-03", 5000))
                .put(row("m2", "2026-11-10", 20000))
                .put(row("m3", "2027-01-05", 1000)))
            .put("couponManual", new JSONArray()
                .put(row("c1", "2026-10-05", 10000))
                .put(row("c2", "2027-01-06", 7000)))
            .put("losses", new JSONArray()
                .put(loss("l1", "2026-10-04", "tiktok", 3000))
                .put(loss("l2", "2026-10-06", "coupon", 2000))
                .put(loss("l3", "2026-11-11", "coupon", 5000)))
            .put("goals", new JSONObject().put("tiktok", 300000).put("coupon", 900000));
    }
    static JSONObject row(String id, String date, long amount) throws Exception {
        return new JSONObject().put("id", id).put("date", date).put("amount", amount);
    }
    static JSONObject loss(String id, String date, String category, long amount) throws Exception {
        return row(id, date, amount).put("category", category);
    }
    static JSONObject fixtureArchive() throws Exception {
        return new JSONObject().put("2026-10", 800000).put("2026-11", 0).put("2026-12", 900000);
    }
    static JSONObject converted() throws Exception {
        return LegacyMigration.convert(fixtureNative(), fixtureArchive(),
            "", -1, "", -1, -1, -1, "2027-01");
    }

    public static void main(String[] args) throws Exception {
        JSONObject state = converted();

        // Migration reconciliation: pre and post agree for every month.
        List<LegacyMigration.Reconciliation> rows = LegacyMigration.reconcile(
            fixtureNative(), fixtureArchive(), "", -1, state, "2027-01");
        eq(rows.size(), 4, "reconciliation covers 2026-10..2027-01");
        for (LegacyMigration.Reconciliation row : rows)
            ok(row.agree, "migration agrees " + row.month);

        // Month summaries: named fields, unknown vs zero, losses.
        MonthSummary oct = MonthSummary.of(state, null, "2026-10", "2027-01");
        eq(oct.tiktokGross, 105000, "oct tiktok gross");
        eq(oct.couponGross, 810000, "oct coupon gross");
        eq(oct.tiktokNet, 102000, "oct tiktok net");
        eq(oct.couponNet, 808000, "oct coupon net");
        eq(oct.totalNet, 910000, "oct total net");
        eq(oct.couponGoal, 1000000, "finished coupon goal fixed");
        eq(oct.tiktokGoal, 200000, "finished tiktok goal fixed");
        ok(oct.tiktokDaily, "oct tiktok daily reconciled");
        eq(oct.days[1].tiktok, 60000, "oct day1 tiktok");
        eq(oct.days[3].tiktok, 5000, "oct day3 manual tiktok known");
        eq(oct.days[4].total, -3000, "oct day4 loss-only total");
        eq(oct.days[5].coupon, 10000, "oct day5 manual coupon known");

        MonthSummary nov = MonthSummary.of(state, null, "2026-11", "2027-01");
        ok(nov.couponKnown() && nov.couponGross == 0, "nov coupon confirmed zero");
        eq(nov.couponNet, -5000, "nov coupon net negative");
        eq(nov.tiktokNet, 20000, "nov manual-only tiktok");
        eq(nov.totalNet, 15000, "nov total");

        MonthSummary dec = MonthSummary.of(state, null, "2026-12", "2027-01");
        ok(!dec.tiktokKnown(), "dec tiktok unknown");
        ok(dec.couponKnown(), "dec coupon known");
        ok(!dec.totalKnown(), "dec total unknown when one side unknown");

        MonthSummary jan = MonthSummary.of(state, null, "2027-01", "2027-01");
        eq(jan.couponGross, 7000, "jan manual coupon known before ledger");
        eq(jan.couponLedger, -1, "jan ledger unknown");
        eq(jan.tiktokNet, 51000, "jan tiktok net");
        eq(jan.couponGoal, 900000, "current coupon goal from legacy");
        eq(jan.tiktokGoal, 300000, "current tiktok goal from legacy");

        // Coupon daily snapshot: past month total + reconciled days.
        JSONObject snapshot = new JSONObject().put("total", 800000).put("sum", 800000)
            .put("days", new JSONObject().put("2026-10-01", 800000));
        MonthSummary octDaily = MonthSummary.of(state, snapshot, "2026-10", "2027-01");
        eq(octDaily.days[1].coupon, 800000, "coupon daily snapshot day");
        eq(octDaily.couponNet, 808000, "snapshot does not change month net");

        // Goal resolution: future inherits, finished stays fixed.
        long[] future = MonthSummary.goalFor(state, "2027-03", "2027-01");
        eq(future[0], 900000, "future coupon goal inherited");
        eq(future[1], 300000, "future tiktok goal inherited");
        JSONObject goalChanged = CanonicalState.applyOp(state, new JSONObject()
            .put("type", "set_goal").put("month", "2027-01")
            .put("coupon", 1200000).put("tiktok", 400000));
        eq(MonthSummary.of(goalChanged, null, "2026-10", "2027-01").couponGoal,
            1000000, "goal change does not rewrite finished month");
        eq(MonthSummary.goalFor(goalChanged, "2027-02", "2027-01")[0],
            1200000, "goal change applies onward");

        // History rows: one builder, column order total/Coupon/TikTok.
        List<MonthSummary> summaries = new ArrayList<>();
        for (String month : MonthSummary.knownMonths(state, "2027-01"))
            summaries.add(MonthSummary.of(state, null, month, "2027-01"));
        List<HistoryRows.Row> history = HistoryRows.build(summaries);
        HistoryRows.Row all = history.get(0);
        eq(all.coupon, 1710000, "all coupon known sum");
        eq(all.tiktok, 173000, "all tiktok known sum");
        eq(all.total, 1883000, "all total is coupon+tiktok known sums");
        eq(all.unknownMonths, 1, "all unknown month count");
        ok(all.cells()[1].equals(HistoryRows.amount(all.total))
            && all.cells()[2].equals(HistoryRows.amount(all.coupon))
            && all.cells()[3].equals(HistoryRows.amount(all.tiktok)),
            "all row column order");
        HistoryRows.Row year2026 = null, octRow = null;
        for (HistoryRows.Row row : history) {
            if ("2026年".equals(row.label)) year2026 = row;
            if ("2026-10".equals(row.month)) octRow = row;
        }
        ok(year2026 != null && octRow != null, "year and month rows exist");
        eq(year2026.coupon, 1703000, "2026 coupon column is coupon");
        eq(year2026.tiktok, 122000, "2026 tiktok column is tiktok");
        ok(year2026.cells()[2].equals("1,703,000")
            && year2026.cells()[3].equals("122,000"),
            "year row cells not inverted");
        ok(octRow.cells()[2].equals("808,000") && octRow.cells()[3].equals("102,000"),
            "month row cells not inverted");
        ok(HistoryRows.HEADER[1].equals("合計") && HistoryRows.HEADER[2].equals("Coupon")
            && HistoryRows.HEADER[3].equals("TikTok"), "header column order");

        // Ops: add/update/delete tombstone, set_goal.
        JSONObject withEntry = CanonicalState.applyOp(state, new JSONObject()
            .put("type", "add_entry").put("entry", new JSONObject()
                .put("id", "x1").put("kind", "loss").put("date", "2027-01-07")
                .put("category", "coupon").put("amount", 1000)));
        eq(MonthSummary.of(withEntry, null, "2027-01", "2027-01").couponNet,
            6000, "add_entry loss applies");
        JSONObject deleted = CanonicalState.applyOp(withEntry, new JSONObject()
            .put("type", "delete_entry").put("id", "x1").put("deletedAt", "2027-01-08"));
        eq(MonthSummary.of(deleted, null, "2027-01", "2027-01").couponNet,
            7000, "delete_entry tombstone excluded");

        syncTests(state);
        contractTests();
        syncBatchTests(state);
        exportTests(state);
        legacyBackupTests();
        gaugeTests();

        System.out.println("PASS " + checks + " canonical state checks");
    }

    static final class FakeTransport implements ResultSyncCore.Transport {
        final List<JSONObject> posts = new ArrayList<>();
        final List<ResultSyncCore.Response> postResponses = new ArrayList<>();
        ResultSyncCore.Response getResponse;
        boolean offline;
        public ResultSyncCore.Response getState() throws Exception {
            if (offline) throw new java.io.IOException("offline");
            return getResponse;
        }
        public ResultSyncCore.Response postOps(JSONObject request) throws Exception {
            posts.add(new JSONObject(request.toString()));
            if (offline) throw new java.io.IOException("offline");
            return postResponses.remove(0);
        }
    }

    static void syncTests(JSONObject state) throws Exception {
        // Offline: pending kept, same request_id on resend (idempotent).
        JSONObject cache = ResultSyncCore.newCache(state, "fp");
        cache.put("localMigrated", true);
        JSONObject op = new JSONObject().put("op_id", "op1").put("type", "set_goal")
            .put("month", "2027-01").put("coupon", 900000).put("tiktok", 300000);
        ResultSyncCore.queue(cache, new JSONArray().put(op), "req-1");
        FakeTransport offline = new FakeTransport(); offline.offline = true;
        ResultSyncCore.Outcome out = ResultSyncCore.sync(cache, offline, "test", 1000,
            () -> "req-new");
        ok("offline".equals(out.status), "offline status");
        eq(ResultSyncCore.pending(out.cache).length(), 1, "offline keeps pending");
        ok("req-1".equals(out.cache.optString("pendingRequestId")), "request id kept");
        FakeTransport online = new FakeTransport();
        online.postResponses.add(new ResultSyncCore.Response(200,
            new JSONObject().put("revision", 7)));
        out = ResultSyncCore.sync(out.cache, online, "test", 2000, () -> "req-new");
        ok("ok".equals(out.status), "resend ok");
        ok("req-1".equals(online.posts.get(0).getString("request_id")),
            "resend reuses request id");
        eq(ResultSyncCore.pending(out.cache).length(), 0, "pending cleared after ack");
        eq(out.cache.optLong("revision"), 7, "revision updated");

        // 409: adopt server state, reapply pending, resend on new base.
        JSONObject server = CanonicalState.copy(state);
        server.put("revision", 5); server.put("migrated", true);
        server = CanonicalState.applyOp(server, new JSONObject()
            .put("type", "add_entry").put("entry", new JSONObject()
                .put("id", "srv1").put("kind", "manual_coupon")
                .put("date", "2027-01-09").put("amount", 3000)));
        JSONObject localCache = ResultSyncCore.newCache(state, "fp");
        localCache.put("localMigrated", true); localCache.put("revision", 4);
        JSONObject localOp = new JSONObject().put("op_id", "op2").put("type", "add_entry")
            .put("entry", new JSONObject().put("id", "loc1").put("kind", "manual_coupon")
                .put("date", "2027-01-10").put("amount", 2000));
        ResultSyncCore.queue(localCache, new JSONArray().put(localOp), "req-2");
        FakeTransport conflict = new FakeTransport();
        conflict.postResponses.add(new ResultSyncCore.Response(409,
            new JSONObject().put("state", server)));
        conflict.postResponses.add(new ResultSyncCore.Response(200,
            new JSONObject().put("revision", 6)));
        out = ResultSyncCore.sync(localCache, conflict, "test", 3000, () -> "req-3");
        ok("ok".equals(out.status), "conflict resolved");
        eq(conflict.posts.get(1).getLong("base_revision"), 5, "resend on server revision");
        MonthSummary merged = MonthSummary.of(ResultSyncCore.state(out.cache),
            null, "2027-01", "2027-01");
        eq(merged.couponManual, 12000, "server and local entries both kept");

        // Migrate meeting an already-migrated server: conflict, no overwrite.
        JSONObject migrateCache = ResultSyncCore.newCache(state, "fp");
        ResultSyncCore.queue(migrateCache, new JSONArray().put(new JSONObject()
            .put("op_id", "op3").put("type", "migrate").put("state", state)), "req-4");
        FakeTransport migrated = new FakeTransport();
        migrated.postResponses.add(new ResultSyncCore.Response(409,
            new JSONObject().put("state", server)));
        out = ResultSyncCore.sync(migrateCache, migrated, "test", 4000, () -> "req-5");
        ok("conflict".equals(out.status), "migrate conflict reported");
        eq(ResultSyncCore.pending(out.cache).length(), 0, "migrate op dropped on conflict");
        eq(out.cache.optLong("revision"), 5, "server state adopted on conflict");

        // Unmigrated server: provisional local state is kept.
        JSONObject freshCache = ResultSyncCore.newCache(state, "fp");
        FakeTransport unmigrated = new FakeTransport();
        unmigrated.getResponse = new ResultSyncCore.Response(200,
            new JSONObject().put("state", CanonicalState.empty()));
        out = ResultSyncCore.sync(freshCache, unmigrated, "test", 5000, () -> "req-6");
        ok("unmigrated".equals(out.status), "unmigrated status");
        eq(MonthSummary.of(ResultSyncCore.state(out.cache), null, "2026-10", "2027-01")
            .totalNet, 910000, "provisional kept while unmigrated");
    }

    /** Canonical JSON text with sorted keys, for shape comparison. */
    static String canonical(Object value) throws Exception {
        if (value instanceof JSONObject) {
            JSONObject o = (JSONObject) value;
            List<String> keys = CanonicalState.sortedKeys(o);
            StringBuilder out = new StringBuilder("{");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) out.append(',');
                out.append(JSONObject.quote(keys.get(i))).append(':')
                    .append(canonical(o.get(keys.get(i))));
            }
            return out.append('}').toString();
        }
        if (value instanceof JSONArray) {
            JSONArray a = (JSONArray) value;
            StringBuilder out = new StringBuilder("[");
            for (int i = 0; i < a.length(); i++) {
                if (i > 0) out.append(',');
                out.append(canonical(a.get(i)));
            }
            return out.append(']').toString();
        }
        if (value == JSONObject.NULL) return "null";
        if (value instanceof String) return JSONObject.quote((String) value);
        return String.valueOf(value);
    }

    /**
     * App->ledger contract: the shared fixture (identical copy in the
     * ledger repo, test/contract-fixture.json) pins every op type.
     * Internal ops convert to exactly the ledger form; the queued
     * internal form is not mutated, and conversion is deterministic so
     * an idempotent resend carries identical content.
     */
    static void contractTests() throws Exception {
        String raw = new String(java.nio.file.Files.readAllBytes(
            java.nio.file.Paths.get("tests/contract-fixture.json")), "UTF-8");
        JSONObject fixture = new JSONObject(raw);
        JSONArray internal = fixture.getJSONArray("internalOps");
        String internalBefore = canonical(internal);
        JSONArray converted = ResultWire.toLedgerOps(
            internal, fixture.getJSONObject("internalState"));
        ok(canonical(converted).equals(
            canonical(fixture.getJSONArray("expectedLedgerOps"))),
            "contract fixture conversion matches ledger form");
        ok(canonical(internal).equals(internalBefore),
            "conversion does not mutate queued internal ops");
        JSONArray again = ResultWire.toLedgerOps(
            new JSONArray(internalBefore), fixture.getJSONObject("internalState"));
        ok(canonical(again).equals(canonical(converted)),
            "conversion is deterministic for idempotent resend");
        // Legacy ids outside the ledger charset map deterministically,
        // and the same id maps the same way in every op type.
        JSONArray legacyIds = ResultWire.toLedgerOps(new JSONArray()
            .put(new JSONObject().put("type", "add_entry").put("entry",
                new JSONObject().put("id", "旧:id.1").put("kind", "loss")
                    .put("date", "2027-01-06").put("category", "coupon")
                    .put("amount", 100)))
            .put(new JSONObject().put("type", "delete_entry").put("id", "旧:id.1")),
            fixture.getJSONObject("internalState"));
        String mapped = legacyIds.getJSONObject(0).getString("id");
        ok(mapped.matches("[A-Za-z0-9_-]{1,128}"), "legacy id mapped to ledger charset");
        ok(mapped.equals(legacyIds.getJSONObject(1).getString("id")),
            "legacy id mapping consistent across ops");
        // Out-of-range edits are refused before they can queue.
        boolean rejected = false;
        try {
            CanonicalState.applyOp(fixture.getJSONObject("internalState"),
                new JSONObject().put("type", "add_entry").put("entry",
                    new JSONObject().put("id", "old1").put("kind", "loss")
                        .put("date", "2026-09-30").put("category", "coupon")
                        .put("amount", 100)));
        } catch (IllegalArgumentException expected) { rejected = true; }
        ok(rejected, "pre-2026-10 entry refused at apply time");
        // Coupon monthly archive is ledger-owned and never sent.
        ok(!canonical(converted).contains("couponMonthly")
            && !canonical(converted).contains("coupon_monthly"),
            "coupon monthly archive not sent");
    }

    /**
     * Edits queued after a migrate/replace, and queues over the ledger
     * 100-op cap, are sent as following requests instead of failing the
     * whole queue. Sent ops are in ledger form; the queue stays internal.
     */
    static void syncBatchTests(JSONObject state) throws Exception {
        JSONObject cache = ResultSyncCore.newCache(state, "fp");
        JSONArray ops = new JSONArray()
            .put(new JSONObject().put("op_id", "op-m").put("type", "migrate")
                .put("state", state))
            .put(new JSONObject().put("op_id", "op-g").put("type", "set_goal")
                .put("month", "2027-02").put("coupon", 1300000).put("tiktok", 260000));
        ResultSyncCore.queue(cache, ops, "req-batch");
        FakeTransport transport = new FakeTransport();
        transport.postResponses.add(new ResultSyncCore.Response(200,
            new JSONObject().put("revision", 1)));
        transport.postResponses.add(new ResultSyncCore.Response(200,
            new JSONObject().put("revision", 2)));
        ResultSyncCore.Outcome out = ResultSyncCore.sync(
            cache, transport, "test", 6000, () -> "req-batch-2");
        ok("ok".equals(out.status), "migrate plus edit syncs");
        eq(transport.posts.size(), 2, "migrate sent alone, edit follows");
        eq(transport.posts.get(0).getJSONArray("ops").length(), 1,
            "migrate is a single-op request");
        ok(transport.posts.get(0).getJSONArray("ops").getJSONObject(0)
            .get("months") instanceof JSONArray, "migrate months are row array");
        JSONObject sentGoal = transport.posts.get(1).getJSONArray("ops").getJSONObject(0);
        eq(sentGoal.getLong("coupon_goal"), 1300000, "set_goal sent in ledger form");
        eq(transport.posts.get(1).getLong("base_revision"), 1,
            "second batch on new revision");
        eq(ResultSyncCore.pending(out.cache).length(), 0, "batch queue cleared");

        JSONObject bigCache = ResultSyncCore.newCache(state, "fp");
        bigCache.put("localMigrated", true);
        JSONArray many = new JSONArray();
        for (int i = 0; i < 101; i++)
            many.put(new JSONObject().put("op_id", "op-" + i).put("type", "set_goal")
                .put("month", "2027-02").put("coupon", 1000 + i).put("tiktok", 2000));
        ResultSyncCore.queue(bigCache, many, "req-many");
        FakeTransport big = new FakeTransport();
        big.postResponses.add(new ResultSyncCore.Response(200,
            new JSONObject().put("revision", 3)));
        big.postResponses.add(new ResultSyncCore.Response(200,
            new JSONObject().put("revision", 4)));
        out = ResultSyncCore.sync(bigCache, big, "test", 7000, () -> "req-many-2");
        ok("ok".equals(out.status), "101 ops sync in chunks");
        eq(big.posts.get(0).getJSONArray("ops").length(), 100, "first chunk capped");
        eq(big.posts.get(1).getJSONArray("ops").length(), 1, "second chunk remainder");
    }

    static void exportTests(JSONObject state) throws Exception {
        String json = CanonicalExport.encode(state, 123456789L);
        ok(!json.contains("Bearer") && !json.contains("resultCanonicalCredential"),
            "export carries no credential");
        JSONObject decoded = CanonicalExport.decode(json);
        eq(MonthSummary.of(decoded, null, "2026-10", "2027-01").totalNet,
            910000, "export roundtrip");
        String tampered = json.replace("910000", "910001").replace("800000", "800001");
        boolean rejected = false;
        try { CanonicalExport.decode(tampered); }
        catch (BackupFormat.ChecksumMismatch expected) { rejected = true; }
        ok(rejected, "export checksum mismatch rejected");
    }

    static void legacyBackupTests() throws Exception {
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("nativeRevenueV1", fixtureNative().toString());
        prefs.put("couponRevenueMonthlyV1", fixtureArchive().toString());
        prefs.put("calendarHeaderMonthAlign", 0);
        prefs.put("calendarHeaderCategoryAlign", 1);
        prefs.put("calendarHeaderAmountAlign", 2);
        // Hand-craft a code52-era backup body that still carries the
        // retired header alignment keys, with a valid checksum.
        JSONObject preferences = BackupFormat.encode(prefs);
        preferences.put("calendarHeaderMonthAlign",
            new JSONObject().put("type", "int").put("value", 0));
        preferences.put("calendarHeaderCategoryAlign",
            new JSONObject().put("type", "int").put("value", 1));
        preferences.put("calendarHeaderAmountAlign",
            new JSONObject().put("type", "int").put("value", 2));
        String body = BackupFormat.canonical(new JSONObject()
            .put("format", BackupFormat.FORMAT).put("version", 1)
            .put("package", BackupFormat.PACKAGE).put("savedAt", 1000)
            .put("appVersion", 52).put("kind", "safety")
            .put("records", BackupFormat.records(BackupFormat.select(prefs)))
            .put("preferences", preferences).put("credentialsIncluded", false)
            .put("couponAuthority", "Ledger-read-only"));
        String backup = new JSONObject().put("body", body)
            .put("sha256", BackupFormat.sha(body)).toString();
        JSONObject parsed = BackupFormat.parse(backup);
        Map<String, Object> decoded = BackupFormat.decode(parsed.getJSONObject("preferences"));
        ok(!decoded.containsKey("calendarHeaderMonthAlign"),
            "retired header settings read over in old backup");
        JSONObject converted = LegacyMigration.fromBackupPreferences(decoded, "2027-01");
        eq(MonthSummary.of(converted, null, "2026-10", "2027-01").totalNet,
            910000, "legacy backup converts to canonical ops state");
        boolean rejected = false;
        try { BackupFormat.parse(backup.replace("800000", "800001")); }
        catch (BackupFormat.ChecksumMismatch expected) { rejected = true; }
        ok(rejected, "legacy backup checksum mismatch rejected");
    }

    static void gaugeTests() {
        DisplaySettings settings = new DisplaySettings();
        long now = System.currentTimeMillis();
        String current = RevenueMath.month(now);
        // Past month over 100%: layered, fixed/second colors, no pace.
        DisplaySettings.GaugeColors past = settings.gaugeColors(
            1500000, 1000000, "2026-10", now, 0xff112233);
        ok(past.layered, "past month lap layered");
        eq(past.base, 0xff112233, "past lap1 base is fixed color");
        eq(past.overlay, settings.secondLap, "past lap2 overlay is second color");
        DisplaySettings.GaugeColors past3 = settings.gaugeColors(
            2500000, 1000000, "2026-10", now, 0xff112233);
        ok(past3.overlayRainbow, "past lap3 rainbow overlay");
        DisplaySettings.GaugeColors pastSingle = settings.gaugeColors(
            500000, 1000000, "2026-10", now, 0xff112233);
        eq(pastSingle.base, 0xff112233, "past single lap fixed color");
        ok(!current.equals("2026-10"), "fixture month is not current");
        eq(RevenueMath.targetProgress("2026-10", 1000000, now) == -1f ? 1 : 0, 1,
            "today marker only in current month");
    }
}
