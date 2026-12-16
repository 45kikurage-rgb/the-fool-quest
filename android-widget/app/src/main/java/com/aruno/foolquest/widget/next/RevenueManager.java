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
 * Local TikTok/goal/history owner. The Ledger Coupon value stays read-only;
 * manually added Coupon revenue (code52) is kept in a separate local array
 * and only added on top for display, never written back into the Ledger
 * cache or the monthly archive.
 */
final class RevenueManager {
    static final String FORMAT = "the-fool-quest-migration";
    private static final String KEY = "nativeRevenueV1";
    private static final String COUPON_HISTORY = "couponRevenueMonthlyV1";
    private static final long MAX = 9007199254740991L;
    private final Context context;
    private final SharedPreferences preferences;
    private JSONObject state;

    RevenueManager(Context context) throws Exception {
        this.context = context.getApplicationContext();
        preferences = RevenueStore.prefs(this.context);
        synchronized(BackupCoordinator.LOCK){
            String raw = preferences.getString(KEY, "");
            if (raw.isEmpty()) {
                state = new JSONObject();
                state.put("format", FORMAT);
                state.put("version", 1);
                state.put("months", new JSONObject());
                state.put("manual", new JSONArray());
                JSONObject goals = new JSONObject();
                long t = preferences.getLong("goalTiktok", -1);
                long c = preferences.getLong("goalCoupon", -1);
                goals.put("tiktok", t > 0 ? t : 500000L);
                goals.put("coupon", c > 0 ? c : 500000L);
                state.put("goals", goals);
                String month=RevenueMath.month(System.currentTimeMillis());
                if(month.equals(preferences.getString("importMonth",""))) {
                    long old=preferences.getLong("tiktok",-1);
                    if(old>=0) {
                        JSONObject record=new JSONObject();
                        record.put("csv",old);
                        record.put("source","widget-original");
                        state.getJSONObject("months").put(month,record);
                    }
                }
                persist();
            } else {
                state = new JSONObject(raw);
                validate(state);
            }
        }
    }

    static synchronized void archiveCoupon(Context c,String month,long amount) {
        if(!RevenueMath.validMonth(month)||amount<0||amount>MAX)throw new IllegalArgumentException("Coupon月次履歴が不正です");
        SharedPreferences p=RevenueStore.prefs(c);
        try {
            JSONObject months=new JSONObject(p.getString(COUPON_HISTORY,"{}"));
            if(months.has(month)&&months.getLong(month)==amount)return;
            if(months.length()>=240&&!months.has(month))
                throw new IllegalStateException("Coupon月次履歴の保存上限です");
            months.put(month,amount);
            if(!p.edit().putString(COUPON_HISTORY,months.toString()).commit())
                throw new IllegalStateException("Coupon月次履歴を保存できませんでした");
        }catch(org.json.JSONException e){throw new IllegalStateException("Coupon月次履歴が不正です",e);}
    }
    JSONObject couponHistory() throws Exception {
        return new JSONObject(preferences.getString(COUPON_HISTORY,"{}"));
    }
    List<String> archivedCouponMonths() throws Exception {
        List<String> result=new ArrayList<>();
        Iterator<String> keys=couponHistory().keys();
        while(keys.hasNext())result.add(keys.next());
        return result;
    }
    JSONObject snapshot() throws Exception {
        JSONObject copy=new JSONObject(state.toString());
        JSONObject records=copy.getJSONObject("months"), archived=couponHistory();
        Iterator<String> months=archived.keys();
        while(months.hasNext()) {
            String m=months.next();
            if(!RevenueMath.validMonth(m))continue;
            JSONObject record=records.optJSONObject(m);
            if(record==null){record=new JSONObject();records.put(m,record);}
            record.put("coupon",archived.getLong(m));
        }
        return copy;
    }
    JSONObject months() throws Exception { return state.getJSONObject("months"); }
    JSONArray manual() throws Exception { return state.getJSONArray("manual"); }
    /** Optional field: legacy v1 backups remain loadable without migration. */
    JSONArray losses() { JSONArray value=state.optJSONArray("losses");return value==null?new JSONArray():value; }
    /** Optional field (code52): manual Coupon revenue, separate from Ledger. */
    JSONArray couponManual() { JSONArray value=state.optJSONArray("couponManual");return value==null?new JSONArray():value; }
    /** A manual Coupon row the display projections can use, or null. */
    private static JSONObject validCouponManualRow(JSONArray rows,int i){
        try{
            JSONObject row=rows.getJSONObject(i);
            checkDate(row.getString("date"));
            strictNumber(row.get("amount"),true);
            return row;
        }catch(Exception malformed){return null;}
    }
    /** Rows the display projections must exclude as unreadable. */
    static int couponManualExcludedCount(JSONArray rows){
        int excluded=0;
        for(int i=0;rows!=null&&i<rows.length();i++)if(validCouponManualRow(rows,i)==null)excluded++;
        return excluded;
    }
    static long couponManualSum(JSONArray rows,String month) throws Exception {
        // Display projection: one malformed row is skipped (and counted by
        // couponManualExcludedCount); validate() stays strict on save.
        long total=0;
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=validCouponManualRow(rows,i);
            if(row==null)continue;
            if(row.getString("date").startsWith(month+"-"))
                total=plus(total,strictNumber(row.get("amount"),true));
        }
        return total;
    }
    long couponManualTotal(String month) throws Exception {
        requireMonth(month);
        return couponManualSum(couponManual(),month);
    }
    /** One pass over the manual Coupon rows: totals per month. */
    java.util.Map<String,Long> couponManualTotalsByMonth() {
        java.util.Map<String,Long> totals=new java.util.HashMap<>();
        JSONArray rows=couponManual();
        for(int i=0;i<rows.length();i++){
            JSONObject row=validCouponManualRow(rows,i);
            if(row==null)continue;
            try{
                String month=row.getString("date").substring(0,7);
                Long current=totals.get(month);
                totals.put(month,plus(current==null?0L:current,strictNumber(row.get("amount"),true)));
            }catch(Exception overflow){/* validated rows cannot overflow; skip defensively */}
        }
        return totals;
    }
    /** Manual Coupon total for the widget projection; -1 when unreadable. */
    static long readCouponManual(SharedPreferences preferences,String month){
        try {
            JSONObject snapshot=new JSONObject(preferences.getString(KEY,"{}"));
            JSONArray rows=snapshot.optJSONArray("couponManual");
            if(snapshot.has("couponManual")&&rows==null)return -1;
            return couponManualSum(rows,month);
        }catch(Exception invalid){
            android.util.Log.e("AruMyBest","Invalid manual Coupon revenue",invalid);
            return -1; // Unknown is safer than displaying a wrong gain.
        }
    }
    static String requireCategory(String category){
        if(!"tiktok".equals(category)&&!"coupon".equals(category))
            throw new IllegalArgumentException("損失の種類が不正です");
        return category;
    }
    /** A loss row the display projections can use, or null when malformed. */
    private static JSONObject validLossRow(JSONArray rows,int i){
        try{
            JSONObject row=rows.getJSONObject(i);
            checkDate(row.getString("date"));
            requireCategory(row.getString("category"));
            strictNumber(row.get("amount"),true);
            return row;
        }catch(Exception malformed){return null;}
    }
    /** Rows the display projections must exclude as unreadable (item 2-2). */
    static int lossExcludedCount(JSONArray rows){
        int excluded=0;
        for(int i=0;rows!=null&&i<rows.length();i++)if(validLossRow(rows,i)==null)excluded++;
        return excluded;
    }
    static long lossSum(JSONArray rows,String month,String category) throws Exception {
        // Display projection (item 2-2): one malformed row no longer fails
        // the whole month; it is skipped and counted by lossExcludedCount.
        // Save-time strictness is unchanged: validate() checks every row
        // and rejects the entire state when any row is malformed.
        long total=0;
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=validLossRow(rows,i);
            if(row==null)continue;
            if(row.getString("date").startsWith(month+"-")&&category.equals(row.getString("category")))
                total=plus(total,strictNumber(row.get("amount"),true));
        }
        return total;
    }
    /** One pass over the manual rows: totals per month (item 2-3). */
    java.util.Map<String,Long> manualTotals() throws Exception {
        java.util.Map<String,Long> totals=new java.util.HashMap<>();
        JSONArray rows=manual();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            String month=row.getString("date").substring(0,7);
            Long current=totals.get(month);
            totals.put(month,plus(current==null?0L:current,row.getLong("amount")));
        }
        return totals;
    }
    /** One pass over the loss rows: {tiktok, coupon} totals per month (2-3). */
    java.util.Map<String,long[]> lossTotalsByMonth() {
        java.util.Map<String,long[]> totals=new java.util.HashMap<>();
        JSONArray rows=losses();
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=validLossRow(rows,i);
            if(row==null)continue;
            try{
                String month=row.getString("date").substring(0,7);
                long[] pair=totals.get(month);
                if(pair==null){pair=new long[2];totals.put(month,pair);}
                int column="tiktok".equals(row.getString("category"))?0:1;
                pair[column]=plus(pair[column],strictNumber(row.get("amount"),true));
            }catch(Exception overflow){/* validated rows cannot overflow; skip defensively */}
        }
        return totals;
    }
    long lossTotal(String month,String category) throws Exception {
        requireMonth(month);requireCategory(category);
        return lossSum(losses(),month,category);
    }
    static long[] readLosses(SharedPreferences preferences,String month){
        try {
            JSONObject snapshot=new JSONObject(preferences.getString(KEY,"{}"));
            JSONArray rows=snapshot.optJSONArray("losses");
            return new long[]{lossSum(rows,month,"tiktok"),lossSum(rows,month,"coupon")};
        }catch(Exception invalid){
            android.util.Log.e("AruMyBest","Invalid local losses",invalid);
            return null; // Unknown is safer than incorrectly displaying an unadjusted gain.
        }
    }
    long netTikTok(String month) throws Exception {return RevenueMath.net(tiktok(month),lossTotal(month,"tiktok"));}
    long netCoupon(String month) throws Exception {return RevenueMath.net(coupon(month),lossTotal(month,"coupon"));}
    long netTotal(String month) throws Exception {return RevenueMath.netTotal(netTikTok(month),netCoupon(month));}
    JSONObject goals() throws Exception { return state.getJSONObject("goals"); }
    String month() { return RevenueMath.month(System.currentTimeMillis()); }
    static long safe(long n, boolean positive) {
        if(n<0 || n>MAX || (positive && n==0)) throw new IllegalArgumentException("金額の範囲を確認してください");
        return n;
    }
    static long parseAmount(String text,boolean positive) {
        String v=text.replace(",","").replace("¥","").trim();
        if(!v.matches("[0-9]{1,16}"))throw new IllegalArgumentException("金額は0以上の整数で入力してください");
        return safe(Long.parseLong(v), positive);
    }
    static String requireMonth(String s) {
        if(!RevenueMath.validMonth(s)) throw new IllegalArgumentException("対象月が不正です");
        return s;
    }
    static long plus(long a,long b) {
        if(a<0 || b<0 || a>MAX-b)throw new IllegalArgumentException("金額が上限を超えています");
        return a+b;
    }
    long goal(String key) throws Exception {return goals().getLong(key);}
    void setGoals(long t,long c) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            safe(t,true);safe(c,true);plus(t,c);
            goals().put("tiktok",t);goals().put("coupon",c);
            persistAndRender();
        }
    }
    long csvBase(String key) throws Exception {
        JSONObject v=months().optJSONObject(key);
        return v==null?-1:v.optLong("csv",-1);
    }
    long manualTotal(String key) throws Exception {
        long result=0;
        JSONArray rows=manual();
        for(int i=0;i<rows.length();i++) {
            JSONObject row=rows.getJSONObject(i);
            if(key.equals(row.getString("date").substring(0,7)))result=plus(result,row.getLong("amount"));
        }
        return result;
    }
    long tiktok(String key) throws Exception {
        long base=csvBase(key);
        if(base<0) return -1;
        return plus(base,manualTotal(key));
    }
    /** Ledger-sourced Coupon value only; manual additions never enter it. */
    long couponLedger(String key) throws Exception {
        if(key.equals(month())) {
            RevenueStore.Data d=RevenueStore.read(context);
            if(key.equals(d.couponMonth))return d.couponLedger;
        }
        JSONObject archived=couponHistory();
        if(archived.has(key))return archived.getLong(key);
        JSONObject old=months().optJSONObject(key);
        return old==null?-1:old.optLong("coupon",-1);
    }
    /**
     * Gross Coupon revenue for display: the Ledger value plus the separate
     * manual additions. When the Ledger value is not obtained yet, the
     * manual part alone is the known gross (never fabricated Ledger data);
     * with neither, the month stays unknown (-1).
     */
    long coupon(String key) throws Exception {
        long ledger=couponLedger(key),manual=couponManualTotal(key);
        if(ledger<0)return manual>0?manual:-1;
        return plus(ledger,manual);
    }
    void setCsv(String key,long amount,String filename,int count) throws Exception {
        saveCsv(key,amount,filename,count,null,false,"");
    }
    void setCsv(String key,VatonRevenueCsv.CsvResult parsed,String filename) throws Exception {
        setCsv(key,parsed,filename,"");
    }
    void setCsv(String key,VatonRevenueCsv.CsvResult parsed,String filename,String acquired) throws Exception {
        if(parsed.datesComplete && !key.equals(parsed.datesMonth))
            throw new IllegalArgumentException("CSVの日付と対象月が一致しません");
        saveCsv(key,parsed.total,filename,parsed.count,parsed.days,
            parsed.datesComplete&&key.equals(parsed.datesMonth),acquired);
    }
    private void saveCsv(String key,long amount,String filename,int count,
                         java.util.Map<String,Long> dayAmounts,boolean complete,String acquired) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            requireMonth(key);safe(amount,false);
            // Prepare and validate an independent copy: malformed CSV must never mutate
            // the live in-memory history or erase the last-good daily breakdown.
            String saved=preferences.getString(KEY,state.toString());
            JSONObject candidate=new JSONObject(saved);
            JSONObject candidateMonths=candidate.getJSONObject("months");
            JSONObject record=candidateMonths.optJSONObject(key);
            if(record==null){record=new JSONObject();candidateMonths.put(key,record);}
            if(!complete&&record.optBoolean("csvDailyComplete",false))
                throw new IllegalArgumentException("保存済みの日別履歴を更新するには日付付きCSVを選んでください");
            record.put("csv",amount);
            record.put("file",filename);
            record.put("count",count);
            record.put("source","csv");
            record.remove("csvDaily");
            record.remove("csvDailyComplete");
            record.remove("csvCoveredThrough");
            if(complete && dayAmounts!=null) {
                JSONObject days=new JSONObject();long checked=0;
                for(java.util.Map.Entry<String,Long> entry:dayAmounts.entrySet()){
                    checkDate(entry.getKey());
                    if(!entry.getKey().startsWith(key+"-"))
                        throw new IllegalArgumentException("CSVの日付が対象月と一致しません");
                    checked=plus(checked,safe(entry.getValue(),false));
                    days.put(entry.getKey(),entry.getValue());
                }
                if(checked!=amount)throw new IllegalArgumentException("CSVの日別合計が月計と一致しません");
                record.put("csvDaily",days);
                record.put("csvDailyComplete",true);
                if(!acquired.isEmpty()){
                    checkDate(acquired);
                    if(acquired.compareTo(RevenueMath.date("yyyy-MM-dd",System.currentTimeMillis()))>0)
                        throw new IllegalArgumentException("CSV取得日は今日以前を入力してください");
                    for(String day:dayAmounts.keySet()){
                        if(day.compareTo(acquired)>0)
                            throw new IllegalArgumentException("CSV取得日はCSVの明細日以降を入力してください");
                    }
                    String last=String.format(Locale.US,"%s-%02d",key,CalendarDateMath.daysInMonth(key));
                    record.put("csvCoveredThrough",acquired.compareTo(last)>0?last:acquired);
                }
            }
            validate(candidate);
            JSONObject old=new JSONObject(saved);
            state=candidate;
            try{saveAndRender(true,key.equals(month()));}catch(Exception e){state=old;throw e;}
        }
    }
    static void checkDate(String date) throws Exception {
        if(!date.matches("20[0-9]{2}-(0[1-9]|1[0-2])-([0-2][0-9]|3[01])"))
            throw new IllegalArgumentException("日付はyyyy-MM-dd形式で入力してください");
        SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
        format.setLenient(false);
        if(!date.equals(format.format(format.parse(date))))
            throw new IllegalArgumentException("存在しない日付です");
    }
    void addManual(String date,long amount) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            checkDate(date);
            safe(amount,true);
            if(manual().length()>=10000)throw new IllegalArgumentException("履歴件数の上限です");
            // A manual-only month starts with a zero CSV baseline, without inventing CSV data.
            String key=date.substring(0,7);
            if(csvBase(key)<0) { JSONObject record=new JSONObject();record.put("csv",0);record.put("source","manual-only");months().put(key,record); }
            plus(plus(csvBase(key),manualTotal(key)),amount);
            JSONObject row=new JSONObject();
            row.put("id",java.util.UUID.randomUUID().toString());
            row.put("date",date);
            row.put("amount",amount);
            manual().put(row);
            persistAndRender();
        }
    }
    void addLoss(String date,String category,long amount) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            checkDate(date);requireCategory(category);safe(amount,true);
            JSONArray rows=losses();
            if(rows.length()>=10000)throw new IllegalArgumentException("損失履歴件数の上限です");
            JSONObject candidate=new JSONObject(state.toString());
            JSONArray newRows=candidate.optJSONArray("losses");
            if(newRows==null){newRows=new JSONArray();candidate.put("losses",newRows);}
            JSONObject row=new JSONObject();
            row.put("id",java.util.UUID.randomUUID().toString());
            row.put("date",date);row.put("category",category);row.put("amount",amount);
            newRows.put(row);
            validate(candidate);
            JSONObject old=state;state=candidate;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
    }
    void updateLoss(String id,String date,String category,long amount) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            checkDate(date);requireCategory(category);safe(amount,true);
            JSONObject candidate=new JSONObject(state.toString());
            JSONArray rows=candidate.optJSONArray("losses");
            if(rows==null)throw new IllegalArgumentException("損失履歴が見つかりません");
            boolean found=false;
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                if(id.equals(row.optString("id"))){
                    row.put("date",date);row.put("category",category);row.put("amount",amount);
                    found=true;break;
                }
            }
            if(!found)throw new IllegalArgumentException("損失履歴が見つかりません");
            validate(candidate);
            JSONObject old=state;state=candidate;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
    }
    void deleteLoss(String id) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            JSONObject candidate=new JSONObject(state.toString());
            JSONArray rows=candidate.optJSONArray("losses"),updated=new JSONArray();
            boolean found=false;
            if(rows!=null)for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                if(id.equals(row.optString("id")))found=true;else updated.put(row);
            }
            if(!found)throw new IllegalArgumentException("損失履歴が見つかりません");
            candidate.put("losses",updated);
            JSONObject old=state;state=candidate;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
    }
    void addCouponManual(String date,long amount) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            checkDate(date);safe(amount,true);
            if(couponManual().length()>=10000)
                throw new IllegalArgumentException("クーポン収益の手動追加履歴件数の上限です");
            JSONObject candidate=new JSONObject(state.toString());
            JSONArray rows=candidate.optJSONArray("couponManual");
            if(rows==null){rows=new JSONArray();candidate.put("couponManual",rows);}
            JSONObject row=new JSONObject();
            row.put("id",java.util.UUID.randomUUID().toString());
            row.put("date",date);row.put("amount",amount);
            rows.put(row);
            validate(candidate);
            JSONObject old=state;state=candidate;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
    }
    void updateCouponManual(String id,String date,long amount) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            checkDate(date);safe(amount,true);
            JSONObject candidate=new JSONObject(state.toString());
            JSONArray rows=candidate.optJSONArray("couponManual");
            if(rows==null)throw new IllegalArgumentException("クーポン収益の手動追加履歴が見つかりません");
            boolean found=false;
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                if(id.equals(row.optString("id"))){
                    row.put("date",date);row.put("amount",amount);
                    found=true;break;
                }
            }
            if(!found)throw new IllegalArgumentException("クーポン収益の手動追加履歴が見つかりません");
            validate(candidate);
            JSONObject old=state;state=candidate;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
    }
    void deleteCouponManual(String id) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            JSONObject candidate=new JSONObject(state.toString());
            JSONArray rows=candidate.optJSONArray("couponManual"),updated=new JSONArray();
            boolean found=false;
            if(rows!=null)for(int i=0;i<rows.length();i++){
                JSONObject row=rows.getJSONObject(i);
                if(id.equals(row.optString("id")))found=true;else updated.put(row);
            }
            if(!found)throw new IllegalArgumentException("クーポン収益の手動追加履歴が見つかりません");
            candidate.put("couponManual",updated);
            JSONObject old=state;state=candidate;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
    }
    void deleteManual(String id) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            JSONArray fresh=new JSONArray();boolean found=false;
            for(int i=0;i<manual().length();i++) {
                JSONObject v=manual().getJSONObject(i);
                if(id.equals(v.optString("id")))found=true;
                else fresh.put(v);
            }
            if(!found)throw new IllegalArgumentException("履歴が見つかりません");
            state.put("manual",fresh);persistAndRender();
        }
    }
    void updateManual(String id,String date,long amount) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            checkDate(date);safe(amount,true);
            if(csvBase(date.substring(0,7))<0) { JSONObject record=new JSONObject();record.put("csv",0);record.put("source","manual-only");months().put(date.substring(0,7),record); }
            JSONArray changed=new JSONArray();boolean found=false;
            for(int i=0;i<manual().length();i++) {
                JSONObject entry=manual().getJSONObject(i);
                if(id.equals(entry.optString("id"))) {
                    found=true;
                    JSONObject edited=new JSONObject(entry.toString());
                    edited.put("date",date);edited.put("amount",amount);
                    changed.put(edited);
                }else changed.put(entry);
            }
            if(!found)throw new IllegalArgumentException("履歴が見つかりません");
            JSONObject candidate=new JSONObject(state.toString());
            candidate.put("manual",changed);
            validate(candidate);
            JSONObject old=state;state=candidate;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
    }
    private void reloadConfirmed() throws Exception {
        String saved=preferences.getString(KEY,"");
        if(saved.isEmpty())throw new IllegalStateException("収益履歴が見つかりません。バックアップから復旧してください");
        JSONObject fresh=new JSONObject(saved);validate(fresh);state=fresh;
    }
    void persist() throws Exception {
        if(!preferences.edit().putString(KEY,state.toString()).commit())
            throw new IllegalStateException("端末に保存できませんでした");
    }
    void persistAndRender() throws Exception {
        saveAndRender(true,true);
    }
    void projectWidget() throws Exception {
        synchronized(BackupCoordinator.LOCK){reloadConfirmed();saveAndRender(false,true);}
    }
    private void saveAndRender(boolean saveHistory,boolean projectCurrentMonth) throws Exception {
        SharedPreferences.Editor ed=preferences.edit();
        if(saveHistory)ed.putString(KEY,state.toString());
        if(projectCurrentMonth){
            JSONObject g=goals();
            long t=g.getLong("tiktok"),c=g.getLong("coupon");
            ed.putLong("goalTiktok",t).putLong("goalCoupon",c).putLong("goalTotal",plus(t,c));
            String currentMonth=month();
            long current=tiktok(currentMonth);
            if(current>=0) {
                ed.putString("importMonth",currentMonth).putLong("tiktok",current)
                    .putLong("importAt",System.currentTimeMillis());
            } else {
                ed.remove("importMonth").remove("tiktok");
            }
        }
        java.util.Map<String,?> previous=preferences.getAll();
        if(!ed.commit()){
            // SharedPreferences can change the in-memory map even if the disk write fails.
            SharedPreferences.Editor rollback=preferences.edit();
            for(String key:new String[]{KEY,"goalTiktok","goalCoupon","goalTotal","importMonth","tiktok","importAt"}){
                if(KEY.equals(key)?!saveHistory:!projectCurrentMonth)continue;
                Object value=previous.get(key);
                if(value instanceof String)rollback.putString(key,(String)value);
                else if(value instanceof Long)rollback.putLong(key,(Long)value);
                else if(value==null)rollback.remove(key);
            }
            rollback.commit();
            throw new IllegalStateException("端末に保存できませんでした");
        }
        try {
            if(projectCurrentMonth)RevenueWidget.renderAll(context);
            CalendarWidget.renderAll(context);
        } catch(RuntimeException e) {
            android.util.Log.w("AruMyBest","Widget refresh failed after saving revenue",e);
        }
    }
    String backup() throws Exception { return snapshot().toString(); }

    void replaceFromJson(String json) throws Exception {
        synchronized(BackupCoordinator.LOCK){
            reloadConfirmed();
            if(json.length()>2_000_000)throw new IllegalArgumentException("ファイルが大きすぎます");
            JSONObject incoming=new JSONObject(json);validate(incoming);
            // Stage validated data first; never erase the previous state for a malformed import.
            JSONObject old=state;state=incoming;
            try{persistAndRender();}catch(Exception e){state=old;throw e;}
        }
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
