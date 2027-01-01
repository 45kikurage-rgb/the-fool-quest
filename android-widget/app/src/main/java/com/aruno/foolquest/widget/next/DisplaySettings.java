package com.aruno.foolquest.widget.next;

import android.content.SharedPreferences;
import android.graphics.Color;

public final class DisplaySettings {
    int text = Color.WHITE, background = Color.BLACK;
    int total = 0xffffe24d, tiktok = 0xffff5252, coupon = 0xff4ade80;
    int targetLineColor = 0xffffd43b, targetLineWidth = 2;
    // Keep legacy target-line preferences intact; the new triangle has its own color.
    int targetMarkerColor = Color.WHITE, tickDivisor = 5;
    boolean paceColors = true;
    int paceAchieved = GaugePalette.FIRST_GREEN, paceBehind = GaugePalette.PACE_BEHIND, paceLow = GaugePalette.PACE_LOW, secondLap = GaugePalette.SECOND_LIME;
    int opacity = 100, font = 32, left = 17, right = 6, top = 0, bottom = 0, gap = 0, gauge = 20, textGap = 7;
    /** Daily-total text scale in percent (code51 extra item). 100 = the
     * pre-code51 size; the calendar's fit caps still apply on top. Stored
     * as a light key (see BackupFormat.lightKey). */
    int dailyTotalScalePct=100;
    /** Daily-total weight (code51 extra item, corrected design): the
     * bundled font is Bold-only, and the daily total additionally carries
     * Paint.FAKE_BOLD_TEXT_FLAG today. true = current look (fake bold on);
     * false = no fake bold, matching the C/T detail digits. Light key. */
    boolean dailyTotalBold=true;
    static DisplaySettings load(SharedPreferences p) {
        DisplaySettings s = new DisplaySettings();
        s.targetMarkerColor=p.getInt("colorTargetMarker",s.targetMarkerColor);
        s.tickDivisor=p.getInt("gaugeTickDivisor",s.tickDivisor);
        s.targetLineColor=p.getInt("colorTargetLine",s.targetLineColor);
        s.targetLineWidth=p.getInt("targetLineWidth",s.targetLineWidth);
        s.paceColors=p.getBoolean("paceColors",true);
        s.paceAchieved=p.getInt("colorPaceAchieved",s.paceAchieved);
        s.paceBehind=p.getInt("colorPaceBehind",s.paceBehind);
        s.paceLow=p.getInt("colorPaceLow",s.paceLow);
        s.secondLap=p.getInt("colorSecondLap",s.secondLap);
        s.text=p.getInt("text",s.text); s.background=p.getInt("background",s.background);
        s.total=p.getInt("colorTotal",s.total); s.tiktok=p.getInt("colorTiktok",s.tiktok); s.coupon=p.getInt("colorCoupon",s.coupon);
        s.opacity=p.getInt("opacity",100); s.font=p.getInt("font",s.font);
        s.left=p.getInt("left",s.left); s.right=p.getInt("right",s.right); s.top=p.getInt("top",s.top); s.bottom=p.getInt("bottom",s.bottom);
        s.gap=p.getInt("gap",s.gap); s.gauge=p.getInt("gauge",s.gauge); s.textGap=p.getInt("textGap",s.textGap);
        s.dailyTotalScalePct=p.getInt("dailyTotalScalePct",100);
        s.dailyTotalBold=p.getBoolean("dailyTotalBold",true); s.clamp(); return s;
    }
    void referenceLayout(){font=32;left=17;right=6;top=0;bottom=0;gap=0;gauge=20;textGap=7;dailyTotalScalePct=100;}
    /** Two-layer lap display applies to every month (code53 §6). */
    boolean isSecondLap(long value,long goal,String month,long now) {
        return RevenueMath.beyondGoal(value,goal);
    }
    /**
     * Gauge colors for one row. Current month keeps the pace colors;
     * other months use the row's fixed color with no pace coloring
     * (§12-5 A案): odd laps fixed, even laps the second-lap color,
     * lap 3+ rainbow. Returns {base, overlay} plus rainbow flags.
     */
    static final class GaugeColors {
        int base, overlay; boolean layered, baseRainbow, overlayRainbow;
    }
    GaugeColors gaugeColors(long value,long goal,String month,long now,int fixed) {
        GaugeColors colors=new GaugeColors();
        long lap=RevenueMath.lapCount(value,goal);
        colors.layered=lap>=2 && RevenueMath.beyondGoal(value,goal);
        boolean current=RevenueMath.month(now).equals(month);
        if(!colors.layered){
            colors.base=gaugeColor(value,goal,month,now,fixed);
            return colors;
        }
        if(current){
            colors.base=GaugePalette.previousColor(lap,paceAchieved,secondLap);
            colors.overlay=GaugePalette.currentColor(lap,paceAchieved,secondLap);
        }else{
            colors.base=(lap&1L)==0L?fixed:secondLap;
            colors.overlay=(lap&1L)==0L?secondLap:fixed;
        }
        colors.baseRainbow=GaugeDrawing.rainbowLap(lap-1);
        colors.overlayRainbow=GaugeDrawing.rainbowLap(lap);
        return colors;
    }
    int gaugeColor(long value,long goal,String month,long now,int fixed) {
        if(!RevenueMath.month(now).equals(month))return fixed;
        if(!paceColors)return fixed;
        switch(RevenueMath.pace(value,goal,month,now)) {
            case RevenueMath.PACE_ON_TRACK:return paceAchieved;
            case RevenueMath.PACE_BEHIND:return paceBehind;
            case RevenueMath.PACE_LOW:return paceLow;
            default:return GaugePalette.PACE_UNKNOWN;
        }
    }
    void clamp() {
        if(tickDivisor!=3&&tickDivisor!=4&&tickDivisor!=5)tickDivisor=5;
        targetLineWidth=bound(targetLineWidth,1,8);
        opacity=bound(opacity,0,100); font=bound(font,6,64);
        left=bound(left,0,128); right=bound(right,0,128); top=bound(top,0,128); bottom=bound(bottom,0,128);
        gap=bound(gap,0,96); gauge=bound(gauge,1,48); textGap=bound(textGap,0,48);
        dailyTotalScalePct=bound(dailyTotalScalePct,50,200);
    }
    private static int bound(int v,int a,int b){ return Math.max(a,Math.min(b,v)); }
    void save(SharedPreferences p) {
        clamp(); p.edit().putBoolean("paceColors",paceColors).putInt("text",text).putInt("background",background).putInt("colorTotal",total)
            .putInt("colorTargetMarker",targetMarkerColor).putInt("gaugeTickDivisor",tickDivisor)
            .putInt("colorTargetLine",targetLineColor).putInt("targetLineWidth",targetLineWidth)
            .putInt("colorTiktok",tiktok).putInt("colorCoupon",coupon).putInt("opacity",opacity).putInt("font",font)
            .putInt("colorPaceAchieved",paceAchieved).putInt("colorPaceBehind",paceBehind)
            .putInt("colorPaceLow",paceLow).putInt("colorSecondLap",secondLap).putInt("left",left).putInt("right",right).putInt("top",top).putInt("bottom",bottom).putInt("gap",gap).putInt("gauge",gauge).putInt("textGap",textGap).putInt("dailyTotalScalePct",dailyTotalScalePct).putBoolean("dailyTotalBold",dailyTotalBold).apply();
    }
}

