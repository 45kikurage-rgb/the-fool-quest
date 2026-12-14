package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.Iterator;

/** Read-only presentation projection. Unknown day values are -1, never fabricated as zero. */
final class CalendarRevenueData {
    static final class Month {
        final long[] totals={-1L,-1L,-1L}; // total, coupon, TikTok
        final long[][] days=new long[32][3];
        final boolean[][] known=new boolean[32][3];
        final boolean[] totalKnown=new boolean[3];
        final long[][] losses=new long[32][2]; // TikTok Lite, Coupon
        final long[] dailyLosses=new long[32];
        int excludedLossRows; // malformed loss rows skipped by the projection (2-2)
        int excludedCouponManualRows; // malformed manual Coupon rows skipped (code52)
        boolean tiktokDaily;
        Month(){for(long[] row:days)Arrays.fill(row,-1L);}
    }
    private CalendarRevenueData(){}
    static int daysInMonth(String month){return CalendarDateMath.daysInMonth(month);}
    static int firstWeekday(String month){return CalendarDateMath.firstWeekday(month);}
    static long sum(long a,long b){
        return a<0||b<0||a>RevenueMath.MAX_YEN-b?-1:a+b;
    }
    /** Only fully dated, reconciled CSV snapshots become known daily values. */
    static boolean applyDays(JSONObject map,String month,long expected,long[][] target,int column){
        if(map==null||expected<0)return false;
        long[] candidate=new long[32];Arrays.fill(candidate,-1L);
        long total=0;
        for(Iterator<String> it=map.keys();it.hasNext();){
            String key=it.next();
            if(!key.matches("20[0-9]{2}-(0[1-9]|1[0-2])-([0-2][0-9]|3[01])")||!key.startsWith(month+"-"))return false;
            int day=Integer.parseInt(key.substring(8));
            if(day<1||day>daysInMonth(month))return false;
            Object amount=map.opt(key);
            if(!(amount instanceof Number))return false;
            long value=((Number)amount).longValue();
            if(value<0||value>RevenueMath.MAX_YEN||((Number)amount).doubleValue()!=value)return false;
            total=sum(total,value);
            if(total<0)return false;
            candidate[day]=value;
        }
        if(total!=expected)return false;
        for(int day=1;day<=daysInMonth(month);day++)target[day][column]=candidate[day];
        return true;
    }
    static Month read(Context context,String selected){
        Month result=new Month();
        if(!RevenueMath.validMonth(selected))return result;
        try{
            SharedPreferences p=RevenueStore.prefs(context);
            JSONObject state=new JSONObject(p.getString("nativeRevenueV1","{}"));
            JSONObject months=state.optJSONObject("months");
            JSONObject record=months==null?null:months.optJSONObject(selected);
            long csv=record==null?-1:record.optLong("csv",-1);
            if(csv<0||csv>RevenueMath.MAX_YEN)csv=-1;
            long[] manualByDay=new long[32];long manualTotal=0;
            JSONArray manual=state.optJSONArray("manual");
            if(manual!=null)for(int i=0;i<manual.length();i++){
                JSONObject item=manual.optJSONObject(i);
                if(item==null)continue;
                String date=item.optString("date","");
                if(!date.startsWith(selected+"-")||date.length()!=10)continue;
                int day=Integer.parseInt(date.substring(8));
                if(day<1||day>daysInMonth(selected))continue;
                long amount=item.optLong("amount",-1);
                if(amount<=0)continue;
                manualTotal=sum(manualTotal,amount);
                manualByDay[day]=sum(manualByDay[day],amount);
            }
            long tikTokLoss=0,couponLoss=0;
            JSONArray losses=state.optJSONArray("losses");
            if(state.has("losses")&&losses==null)throw new IllegalArgumentException("Invalid losses");
            if(losses!=null)for(int i=0;i<losses.length();i++){
                // Item 2-2: isolate malformed rows one by one. Previously a
                // single bad row threw and the whole month rendered unknown.
                JSONObject row=losses.optJSONObject(i);
                String date=row==null?"":row.optString("date","");
                long amount=row==null?-1:row.optLong("amount",-1);
                String category=row==null?"":row.optString("category","");
                int column="tiktok".equals(category)?0:"coupon".equals(category)?1:-1;
                if(row==null||date.length()!=10||amount<=0||column<0){result.excludedLossRows++;continue;}
                if(!date.startsWith(selected+"-"))continue;
                int day;
                try{day=Integer.parseInt(date.substring(8));}catch(Exception bad){result.excludedLossRows++;continue;}
                if(day<1||day>daysInMonth(selected)){result.excludedLossRows++;continue;}
                long newCell=sum(result.losses[day][column],amount);
                long newDaily=sum(result.dailyLosses[day],amount);
                long newTotal=sum(column==0?tikTokLoss:couponLoss,amount);
                if(newCell<0||newDaily<0||newTotal<0){result.excludedLossRows++;continue;}
                result.losses[day][column]=newCell;
                result.dailyLosses[day]=newDaily;
                if(column==0)tikTokLoss=newTotal;else couponLoss=newTotal;
            }
            long[] couponManualByDay=new long[32];long couponManualTotal=0;
            JSONArray couponManual=state.optJSONArray("couponManual");
            if(state.has("couponManual")&&couponManual==null)
                throw new IllegalArgumentException("Invalid manual Coupon revenue");
            if(couponManual!=null)for(int i=0;i<couponManual.length();i++){
                // Same row isolation as losses: a malformed row is skipped
                // and counted, never blanking the whole month.
                JSONObject row=couponManual.optJSONObject(i);
                String date=row==null?"":row.optString("date","");
                long amount=row==null?-1:row.optLong("amount",-1);
                if(row==null||date.length()!=10||amount<=0){result.excludedCouponManualRows++;continue;}
                if(!date.startsWith(selected+"-"))continue;
                int day;
                try{day=Integer.parseInt(date.substring(8));}catch(Exception bad){result.excludedCouponManualRows++;continue;}
                if(day<1||day>daysInMonth(selected)){result.excludedCouponManualRows++;continue;}
                long newCell=sum(couponManualByDay[day],amount);
                long newTotal=sum(couponManualTotal,amount);
                if(newCell<0||newTotal<0){result.excludedCouponManualRows++;continue;}
                couponManualByDay[day]=newCell;
                couponManualTotal=newTotal;
            }
            // The legacy site snapshot writes a monthly value to the existing widget cache.
            // It is a monthly fallback only: no daily breakdown may be inferred from it.
            long oldTotal=selected.equals(p.getString("importMonth",""))
                ?p.getLong("tiktok",-1):-1;
            long fromHistory=csv>=0?sum(csv,manualTotal):-1;
            // A dated native import owns the calendar for its month. The old site
            // snapshot remains a monthly fallback when no verified daily data exists.
            boolean manualOnly=csv==0&&record!=null&&"manual-only".equals(record.optString("source"));
            boolean datedCsv=record!=null&&record.optBoolean("csvDailyComplete",false)
                &&applyDays(record.optJSONObject("csvDaily"),selected,csv,result.days,2);
            if(manualOnly||datedCsv){
                String coverage=datedCsv?record.optString("csvCoveredThrough",""):"";
                long checked=0;
                for(int d=1;d<=daysInMonth(selected);d++){
                    long imported=result.days[d][2];
                    long manualAmount=manualByDay[d];
                    String date=String.format(java.util.Locale.US,"%s-%02d",selected,d);
                    if(imported<0&&manualAmount==0&&date.compareTo(coverage)>0)continue;
                    result.days[d][2]=sum(Math.max(0,imported),manualAmount);
                    checked=sum(checked,result.days[d][2]);
                }
                result.tiktokDaily=checked>=0&&checked==fromHistory;
                if(!result.tiktokDaily)
                    for(int d=1;d<=daysInMonth(selected);d++)result.days[d][2]=-1L;
            }
            long cached=oldTotal>=0&&oldTotal<=RevenueMath.MAX_YEN?oldTotal:-1;
            result.totals[2]=result.tiktokDaily?fromHistory:
                selected.equals(RevenueMath.month(System.currentTimeMillis()))&&cached>=0
                    ?cached:fromHistory>=0?fromHistory:cached;
            if(selected.equals(p.getString("couponMonth","")))result.totals[1]=p.getLong("coupon",-1);
            else{
                JSONObject history=new JSONObject(p.getString("couponRevenueMonthlyV1","{}"));
                if(history.has(selected))result.totals[1]=history.optLong(selected,-1);
                else if(record!=null)result.totals[1]=record.optLong("coupon",-1);
            }
            JSONObject couponMonth=CouponDailyReader.snapshot(p,selected);
            if(couponMonth!=null){
                long total=couponMonth.optLong("total",-1);
                if(result.totals[1]<0||!selected.equals(RevenueMath.month(System.currentTimeMillis())))
                    result.totals[1]=total;
                if(total==result.totals[1])
                    applyDays(couponMonth.optJSONObject("days"),selected,couponMonth.optLong("sum",-1),result.days,1);
            }
            // Manual Coupon revenue (code52) is added on top of the Ledger
            // projection; the Ledger cache/archive values stay untouched, so
            // a Ledger refresh can neither erase nor double-count it. A day
            // with a manual addition is known even when the Ledger daily
            // breakdown has not been obtained.
            if(couponManualTotal>0){
                for(int day=1;day<=daysInMonth(selected);day++){
                    long manualAmount=couponManualByDay[day];
                    if(manualAmount<=0)continue;
                    result.days[day][1]=result.days[day][1]>=0
                        ?sum(result.days[day][1],manualAmount):manualAmount;
                }
                result.totals[1]=result.totals[1]>=0
                    ?sum(result.totals[1],couponManualTotal):couponManualTotal;
            }
            result.totalKnown[2]=result.totals[2]>=0;
            result.totalKnown[1]=result.totals[1]>=0;
            result.totals[2]=RevenueMath.net(result.totals[2],tikTokLoss);
            result.totals[1]=RevenueMath.net(result.totals[1],couponLoss);
            result.totalKnown[0]=result.totalKnown[1]&&result.totalKnown[2];
            result.totals[0]=RevenueMath.netTotal(result.totals[1],result.totals[2]);
            for(int day=1;day<=daysInMonth(selected);day++){
                result.known[day][2]=result.days[day][2]>=0;
                result.known[day][1]=result.days[day][1]>=0;
                // T and C retain gross earnings; only the combined Total subtracts loss.
                // Show the available subtotal when either source is known, including zero.
                // Keep the missing source unknown; this is only a display projection.
                result.known[day][0]=result.known[day][1]||result.known[day][2];
                long knownTikTok=result.known[day][2]?result.days[day][2]:0L;
                long knownCoupon=result.known[day][1]?result.days[day][1]:0L;
                long gross=result.known[day][0]?sum(knownCoupon,knownTikTok):-1L;
                result.days[day][0]=gross>=0
                    ?RevenueMath.net(gross,result.dailyLosses[day])
                    :RevenueMath.UNKNOWN;
            }
        }catch(Exception invalid){
            // A corrupted local snapshot must never turn unknown daily revenue into zero.
            return new Month();
        }
        return result;
    }
}
