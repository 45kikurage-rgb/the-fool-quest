package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.Arrays;

/**
 * Calendar presentation projection. All numbers come from MonthSummary
 * (the one extraction path, code53 §5); this class only reshapes the
 * named result into the arrays the existing calendar renderer consumes
 * (column order total, Coupon, TikTok at this boundary only).
 * Unknown day values are -1, never fabricated as zero.
 */
final class CalendarRevenueData {
    static final class Month {
        final long[] totals={-1L,-1L,-1L}; // total, coupon, TikTok
        final long[][] days=new long[32][3];
        final boolean[][] known=new boolean[32][3];
        final boolean[] totalKnown=new boolean[3];
        final long[][] losses=new long[32][2]; // TikTok Lite, Coupon
        final long[] dailyLosses=new long[32];
        int excludedLossRows;
        boolean tiktokDaily;
        Month(){for(long[] row:days)Arrays.fill(row,-1L);}
    }
    private CalendarRevenueData(){}
    static int daysInMonth(String month){return CalendarDateMath.daysInMonth(month);}
    static int firstWeekday(String month){return CalendarDateMath.firstWeekday(month);}
    static long sum(long a,long b){
        return a<0||b<0||a>RevenueMath.MAX_YEN-b?-1:a+b;
    }
    /** Kept for legacy-state validation; delegates to MonthSummary. */
    static boolean applyDays(JSONObject map,String month,long expected,long[][] target,int column){
        MonthSummary.Day[] days=new MonthSummary.Day[32];
        for(int i=0;i<days.length;i++)days[i]=new MonthSummary.Day();
        boolean tiktok=column==2;
        if(!MonthSummary.applyDays(map,month,expected,days,tiktok))return false;
        for(int day=1;day<=daysInMonth(month);day++)
            target[day][column]=tiktok?days[day].tiktok:days[day].coupon;
        return true;
    }
    static Month read(Context context,String selected){
        Month result=new Month();
        if(!RevenueMath.validMonth(selected))return result;
        try{
            SharedPreferences p=RevenueStore.prefs(context);
            JSONObject state=ResultSyncCore.state(ResultCache.ensure(context));
            MonthSummary summary=MonthSummary.of(state,
                CouponDailyReader.snapshot(p,selected),selected,ResultCache.currentMonth());
            result.totals[0]=summary.totalNet;
            result.totals[1]=summary.couponNet;
            result.totals[2]=summary.tiktokNet;
            result.totalKnown[0]=summary.totalKnown();
            result.totalKnown[1]=summary.couponKnown();
            result.totalKnown[2]=summary.tiktokKnown();
            result.tiktokDaily=summary.tiktokDaily;
            result.excludedLossRows=summary.excludedRows;
            for(int day=1;day<=daysInMonth(selected);day++){
                MonthSummary.Day d=summary.days[day];
                result.days[day][0]=d.total;
                result.days[day][1]=d.coupon;
                result.days[day][2]=d.tiktok;
                result.known[day][0]=d.totalKnown;
                result.known[day][1]=d.couponKnown;
                result.known[day][2]=d.tiktokKnown;
                result.losses[day][0]=d.tiktokLoss;
                result.losses[day][1]=d.couponLoss;
                result.dailyLosses[day]=d.tiktokLoss+d.couponLoss;
            }
        }catch(Exception invalid){
            return new Month();
        }
        return result;
    }
}
