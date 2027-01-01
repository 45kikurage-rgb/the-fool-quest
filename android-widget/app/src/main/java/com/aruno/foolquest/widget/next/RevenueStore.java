package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.JSONObject;

/** Last-good display projection only. Never writes to Ledger or the web source. */
final class RevenueStore {
    static final String API = "https://aruno-consolidated-ledger-api.45kikurage.workers.dev/api/v1/revenue/monthly?month=";
    static SharedPreferences prefs(Context c){ return BackupCoordinator.get(c).preferences; }
    static final class Data {
        String month, importMonth, couponMonth, error, errorCode;
        long tiktok=-1,coupon=-1,goalTotal=-1,goalTiktok=-1,goalCoupon=-1,couponAt,importAt;
        /** Ledger-sourced Coupon value only; coupon is the display gross. */
        long couponLedger=-1,couponManual;
        long lossTiktok,lossCoupon;
        boolean lossesValid=true,couponManualValid=true,loading;
        long[] values(){
            if(!lossesValid||!couponManualValid)return new long[]{RevenueMath.UNKNOWN,RevenueMath.UNKNOWN,RevenueMath.UNKNOWN};
            long t=RevenueMath.net(tiktok,lossTiktok),c=RevenueMath.net(coupon,lossCoupon);
            return new long[]{RevenueMath.netTotal(t,c),t,c};
        }
        long[] goals(){ return new long[]{goalTotal,goalTiktok,goalCoupon}; }
    }
    static Data read(Context c) { return read(c, RevenueMath.month(System.currentTimeMillis())); }
    /**
     * Gauge projection for one month, from the canonical cache through
     * MonthSummary. No previous-month fallback (§12-4): an unobtained
     * current month shows unknown, and the combined widget's gauge
     * follows its calendar's selected month (§6).
     */
    static Data read(Context c, String month) {
        SharedPreferences p=prefs(c); Data d=new Data(); d.month=month;
        d.importMonth=p.getString("importMonth",""); d.couponMonth=p.getString("couponMonth","");
        d.couponAt=p.getLong("couponAt",0); d.importAt=p.getLong("importAt",0);
        try {
            JSONObject cache=ResultCache.ensure(c);
            JSONObject state=ResultSyncCore.state(cache);
            MonthSummary summary=MonthSummary.of(state,
                CouponDailyReader.snapshot(p,month),month,ResultCache.currentMonth());
            d.tiktok=summary.tiktokGross;
            d.couponLedger=summary.couponLedger;
            d.couponManual=summary.couponManual;
            d.coupon=summary.couponGross;
            d.lossTiktok=summary.tiktokLoss;
            d.lossCoupon=summary.couponLoss;
            d.goalCoupon=summary.couponGoal;
            d.goalTiktok=summary.tiktokGoal;
            d.goalTotal=summary.totalGoal();
            if(cache.optLong("fetchedAt",0)>d.couponAt)d.couponAt=cache.optLong("fetchedAt",0);
        } catch(Exception invalid) {
            d.lossesValid=false; d.couponManualValid=false;
        }
        d.loading=RevenueUpdate.busy(); d.error=p.getString("error",""); d.errorCode=p.getString("errorCode",""); return d;
    }
    static long validateCoupon(String raw,String expected) throws Exception {
        JSONObject j=new JSONObject(raw);
        if(!expected.equals(j.optString("month"))) throw new IllegalArgumentException("APIの対象月が一致しません");
        Object value=j.get("coupon_revenue");
        if(!(value instanceof Number)) throw new IllegalArgumentException("APIの収益型が不正です");
        double v=((Number)value).doubleValue();
        if(!Double.isFinite(v)||v<0||v>RevenueMath.MAX_YEN||v!=Math.floor(v)) throw new IllegalArgumentException("APIの収益が不正です");
        return (long)v;
    }
    static void saveCoupon(Context c,String month,long value) {
        SharedPreferences p=prefs(c);
        String previous=p.getString("couponMonth","");
        long old=p.getLong("coupon",-1);
        // Archive prior month's last-good projection before replacing it.
        if(!month.equals(previous)&&RevenueMath.validMonth(previous)&&old>=0)
            RevenueManager.archiveCoupon(c,previous,old);
        RevenueManager.archiveCoupon(c,month,value);
        p.edit().putString("couponMonth",month).putLong("coupon",value).putLong("couponAt",System.currentTimeMillis()).remove("error").remove("errorCode").apply();
    }
    static void saveFailure(Context c,String code) {
        long now=System.currentTimeMillis();
        prefs(c).edit().putString("error",RevenueFailure.label(code)).putString("errorCode",code)
            .putString("lastFailureCode",code).putLong("lastFailureAt",now).apply();
    }
    static final class Import {
        String month; long tiktok,goalTotal,goalTiktok,goalCoupon,at;
        static Import parse(Uri uri) {
            if(uri==null||!"tfqwidget".equals(uri.getScheme())||!"snapshot".equals(uri.getHost())||!"1".equals(uri.getQueryParameter("v")))
                throw new IllegalArgumentException("THE FOOL QUESTの連携データを選んでください");
            Import i=new Import(); i.month=uri.getQueryParameter("month");
            if(!RevenueMath.validMonth(i.month)||!i.month.equals(RevenueMath.month(System.currentTimeMillis()))) throw new IllegalArgumentException("当月のデータだけ受け取れます");
            i.tiktok=RevenueMath.yen(uri.getQueryParameter("tiktok"),false);
            i.goalTotal=RevenueMath.yen(uri.getQueryParameter("goalTotal"),true);
            i.goalTiktok=RevenueMath.yen(uri.getQueryParameter("goalTiktok"),true);
            i.goalCoupon=RevenueMath.yen(uri.getQueryParameter("goalCoupon"),true);
            i.at=RevenueMath.yen(uri.getQueryParameter("at"),true);
            if(i.at>System.currentTimeMillis()+300000L || i.at<System.currentTimeMillis()-86400000L) throw new IllegalArgumentException("連携データが古いです。サイトで再作成してください");
            return i;
        }
        private static void checkNativeOwner(SharedPreferences p) {
            boolean canonical=false;
            try {
                String raw=p.getString(ResultCache.KEY,"");
                JSONObject cache=raw.isEmpty()?null:new JSONObject(raw);
                canonical=cache!=null&&(cache.optBoolean("localMigrated",false)||cache.optBoolean("nativeOwner",false));
            } catch(Exception ignored) {}
            if(canonical||!p.getString("nativeRevenueV1","").isEmpty())
                throw new IllegalArgumentException("アプリ内の収益管理を開始済みのため、旧サイトの表示値は取り込めません。収益管理画面のCSV取込・手動追加・月間目標設定を使用してください。旧サイトの履歴は「バックアップ・復元」から移行できます。");
        }
        static void checkAvailable(Context c) {
            synchronized(BackupCoordinator.LOCK){checkNativeOwner(prefs(c));}
        }
        void save(Context c) {
            synchronized(BackupCoordinator.LOCK){
                SharedPreferences p=prefs(c);
                // Native history owns both revenue and goals once created. Recheck at
                // commit time because it may have been created after the confirmation.
                checkNativeOwner(p);
                if(at<p.getLong("importAt",0)) throw new IllegalArgumentException("新しいデータが既に保存されています");
                p.edit().putString("importMonth",month).putLong("tiktok",tiktok).putLong("goalTotal",goalTotal)
                    .putLong("goalTiktok",goalTiktok).putLong("goalCoupon",goalCoupon).putLong("importAt",at).apply();
            }
            CalendarWidget.renderAll(c);
        }
    }
}
