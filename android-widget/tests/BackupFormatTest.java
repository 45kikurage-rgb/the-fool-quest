package com.aruno.foolquest.widget.next;
import java.util.*;
import org.json.*;
public final class BackupFormatTest {
    static int checks;
    static void ok(boolean condition,String why){checks++;if(!condition)throw new AssertionError(why);}
    interface Operation{void run()throws Exception;}
    static void rejects(Operation operation,String why)throws Exception{boolean no=false;try{operation.run();}catch(Exception expected){no=true;}ok(no,why);}
    public static void main(String[] args)throws Exception {
        JSONObject nativeData=new JSONObject().put("format",RevenueManager.FORMAT).put("version",1)
            .put("months",new JSONObject().put("2026-11",new JSONObject().put("csv",300).put("csvDailyComplete",true).put("csvDaily",new JSONObject().put("2026-11-01",300))))
            .put("manual",new JSONArray().put(new JSONObject().put("id","manual-1").put("date","2026-11-01").put("amount",25)))
            .put("losses",new JSONArray().put(new JSONObject().put("id","loss-1").put("date","2026-11-01").put("amount",7).put("category","coupon")))
            .put("couponManual",new JSONArray().put(new JSONObject().put("id","coupon-manual-1").put("date","2026-11-02").put("amount",60)))
            .put("goals",new JSONObject().put("tiktok",123000).put("coupon",456000));
        Map<String,Object> p=new HashMap<>();p.put("nativeRevenueV1",nativeData.toString());p.put("font",37);p.put("goalTotal",579000L);
        p.put("calendar.forecastHidden.3",1);p.put("calendar.filter.3",2);p.put("paceColors",true);p.put("myBestCouponDailyCredentialV1","secret-value");p.put("password","not-for-backup");
        p.put("calendarHeaderMonthAlign",0);p.put("calendarHeaderCategoryAlign",1);p.put("calendarHeaderAmountAlign",2);
        String json=BackupFormat.create(p,"change",1794096000000L,35);
        JSONObject parsed=BackupFormat.parse(json);Map<String,Object> out=BackupFormat.decode(parsed.getJSONObject("preferences"));
        ok(!json.contains("secret-value")&&!json.contains("not-for-backup"),"credential values excluded");
        ok(!out.containsKey("calendarHeaderMonthAlign")&&!out.containsKey("calendarHeaderCategoryAlign")&&!out.containsKey("calendarHeaderAmountAlign"),"retired header positions are not written (code53 baseline)");
        ok(out.get("font") instanceof Integer&&out.get("goalTotal") instanceof Long,"integer versus long types preserved");
        ok(out.get("calendar.forecastHidden.3").equals(1),"forecast visibility preserved");
        ok(out.get("paceColors") instanceof Boolean,"boolean preserved");
        ok(new JSONObject((String)out.get("nativeRevenueV1")).getJSONArray("losses").getJSONObject(0).getLong("amount")==7,"category loss preserved");
        ok(new JSONObject((String)out.get("nativeRevenueV1")).getJSONArray("couponManual").getJSONObject(0).getLong("amount")==60,"manual Coupon revenue preserved");
        ok(BackupFormat.records(out)==4,"monthly manual coupon-manual loss count verified");
        ok(BackupFormat.summary(parsed).contains("クーポン収益手動：1"),"summary counts manual Coupon revenue");
        // Backups written before code52 have no couponManual field and
        // must still parse and restore unchanged.
        JSONObject legacyNative=new JSONObject(nativeData.toString());legacyNative.remove("couponManual");
        Map<String,Object> legacy=new HashMap<>(p);legacy.put("nativeRevenueV1",legacyNative.toString());
        String legacyJson=BackupFormat.create(legacy,"change",1794096000000L,51);
        Map<String,Object> legacyOut=BackupFormat.decode(BackupFormat.parse(legacyJson).getJSONObject("preferences"));
        ok(!new JSONObject((String)legacyOut.get("nativeRevenueV1")).has("couponManual")
            &&BackupFormat.records(legacyOut)==3,"pre-code52 backup without couponManual still restores");
        rejects(()->BackupFormat.parse(json.replace("579000","579001")),"corrupted payload checksum refused");
        JSONObject env=new JSONObject(json),body=new JSONObject(env.getString("body"));body.put("version",2);
        String bodyText=body.toString();String unsupported=new JSONObject().put("body",bodyText).put("sha256",BackupFormat.sha(bodyText)).toString();
        rejects(()->BackupFormat.parse(unsupported),"future format fails safely even with a valid hash");
        Map<String,Object> broken=new HashMap<>(p);broken.put("font",37L);rejects(()->BackupFormat.create(broken,"change",1794096000000L,35),"wrong stored setting type refused");
        JSONObject wrong=new JSONObject(nativeData.toString());wrong.getJSONObject("months").getJSONObject("2026-11").put("csv",301);broken.put("font",37);broken.put("nativeRevenueV1",wrong.toString());
        rejects(()->BackupFormat.create(broken,"change",1794096000000L,35),"CSV day sum mismatch refused");
        p.put("couponRevenueDailyV2",new JSONObject().put("2026-11",new JSONObject().put("total",50).put("sum",50).put("days",new JSONObject().put("2026-11-01",49))).toString());
        rejects(()->BackupFormat.create(p,"daily",1794096000000L,35),"invalid read-only daily cache refused");
        p.remove("couponRevenueDailyV2");
        ok(BackupFormat.canonical(BackupFormat.encode(p)).equals(BackupFormat.canonical(BackupFormat.encode(out))),"round-trip matches full typed settings and data");
        ok(BackupFormat.summary(parsed).contains("SHA-256"),"preview reports integrity");
        // Item 2-4: pin the allowlist classification itself, so a future edit
        // cannot silently move a key between the backup transaction, the
        // light display-state path and the unrecorded set.
        ok("int".equals(BackupFormat.type("font"))&&"long".equals(BackupFormat.type("goalTotal"))
            &&"string".equals(BackupFormat.type("nativeRevenueV1"))&&"boolean".equals(BackupFormat.type("paceColors")),"core key types");
        ok("string".equals(BackupFormat.type("calendar.month.12"))&&"int".equals(BackupFormat.type("calendar.filter.3"))
            &&"int".equals(BackupFormat.type("calendar.summary.3"))&&"int".equals(BackupFormat.type("calendar.forecastHidden.3")),"calendar key types");
        ok(BackupFormat.type("error")==null&&BackupFormat.type("errorCode")==null
            &&BackupFormat.type("lastFailureCode")==null&&BackupFormat.type("lastFailureAt")==null
            &&BackupFormat.type("myBestCouponDailyCredentialV1")==null,"status and credential keys stay out of backups");
        ok(BackupFormat.lightKey("calendar.month.3")&&BackupFormat.lightKey("calendar.summary.12")
            &&BackupFormat.lightKey("dailyTotalScalePct")&&BackupFormat.lightKey("dailyTotalBold")
            &&"boolean".equals(BackupFormat.type("dailyTotalBold"))
            &&BackupFormat.lightKey("resultCacheV1")&&"string".equals(BackupFormat.type("resultCacheV1"))
            &&BackupFormat.type("resultCanonicalCredentialV1")==null
            &&!BackupFormat.lightKey("nativeRevenueV1")&&!BackupFormat.lightKey("goalTotal")
            &&!BackupFormat.lightKey("font")&&!BackupFormat.lightKey("couponRevenueDailyV2"),"only calendar display state is light");
        System.out.println("PASS "+checks+" backup format checks");
    }
}
