package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

final class WidgetRenderer {
    static final String[] LABELS={"Total","TikTok","Coupon"};
    // Display order only. The persisted revenue/goal array contract remains Total/TikTok/Coupon.
    static final int[] DISPLAY_ORDER={0,2,1};
    static final class Render { Bitmap bitmap; float font; boolean adjusted; float rowHeight,panelHeight; WidgetLayout layout; }
    static Render render(Context context,RevenueStore.Data data,DisplaySettings s,int w,int h) {return layout(context,data,s,w,h,true);}
    static Render measure(Context context,RevenueStore.Data data,DisplaySettings s,int w,int h) {return layout(context,data,s,w,h,false);}
    private static Render layout(Context context,RevenueStore.Data data,DisplaySettings s,int w,int h,boolean draw) {
        w=Math.max(120,Math.min(900,w)); h=Math.max(65,Math.min(600,h));
        // Render at twice dp resolution for crisp text, with a bounded RemoteViews payload.
        Render result=new Render();
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setTypeface(context.getResources().getFont(R.font.aru_widget_rounded));
        WidgetLayout l=new WidgetLayout(w,h,s.left,s.right,s.top,s.bottom,s.gap);
        long[] values=data.values(); long[] goals=data.goals();
        String[] current=new String[3]; String[] targets=new String[3]; String[] percents=new String[3];
        long now=System.currentTimeMillis();
        // Current month: classic form. Past/future months: amount only.
        boolean classic=RevenueMath.classicGauge(data.month,now);
        float font=s.font;
        for(int i=0;i<3;i++){current[i]=RevenueMath.moneyNet(values[i]);targets[i]=RevenueMath.money(goals[i]);percents[i]=RevenueMath.gaugePercent(data.month,values[i],goals[i],now);}
        float amountWidth=classic?l.moneyWidth():l.right-l.labelEnd-3;
        p.setTextSize(font);
        font=Math.min(font,s.font*l.labelWidth()/p.measureText("Coupon"));
        font=Math.min(font,s.font*amountWidth/p.measureText("¥9,999,999"));
        if(classic)font=Math.min(font,s.font*l.percentWidth()/p.measureText("9999.99%"));
        for(int i=0;i<3;i++){
            font=Math.min(font,s.font*amountWidth/p.measureText(current[i]));
            if(classic){
                font=Math.min(font,s.font*l.moneyWidth()/p.measureText(targets[i]));
                font=Math.min(font,s.font*l.percentWidth()/p.measureText(percents[i]));
            }
        }
        float gauge=Math.min(s.gauge,Math.max(1,l.rowHeight*.2f));
        font=Math.max(1,Math.min(font,(l.rowHeight-gauge-3)/1.3f));
        // Small-font hinting is not perfectly proportional to measurements at the
        // larger reference size. Validate the final raster font before drawing.
        p.setTextSize(font);
        for(int attempt=0;attempt<100&&font>1;attempt++){
            boolean fits=p.measureText("Coupon")<=l.labelWidth()&&p.measureText("¥9,999,999")<=amountWidth
                &&(!classic||p.measureText("9999.99%")<=l.percentWidth());
            for(int i=0;i<3;i++)fits&=p.measureText(current[i])<=amountWidth
                &&(!classic||(p.measureText(targets[i])<=l.moneyWidth()&&p.measureText(percents[i])<=l.percentWidth()));
            if(fits)break;
            font=Math.max(1,font-.1f);p.setTextSize(font);
        }
        result.font=font; result.adjusted=font<s.font-.25f||gauge<s.gauge||l.adjustedPadding||s.gap>h*.1f;
        p.setTextSize(font); Paint.FontMetrics fm=p.getFontMetrics();
        int[] colors={s.total,s.tiktok,s.coupon}; float gap=Math.min(s.gap,h*.1f);
        // Height follows content, never the launcher's spare vertical area.
        float rowHeight=Math.min(l.rowHeight,fm.bottom-fm.top+2+gauge);
        float panelHeight=l.top+rowHeight*3+gap*2+l.footerHeight+(h-l.bottom);
        result.rowHeight=rowHeight; result.panelHeight=panelHeight; result.layout=l;
        if(!draw)return result;
        result.bitmap=Bitmap.createBitmap(w*2,(int)Math.ceil(panelHeight*2),Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(result.bitmap); c.scale(2,2);
        p.setColor((s.background&0x00ffffff)|(Math.round(s.opacity*2.55f)<<24));
        c.drawRoundRect(new RectF(.5f,.5f,w-.5f,panelHeight-.5f),5,5,p);
        for(int row=0;row<3;row++) {
            int i=DISPLAY_ORDER[row];
            float y=l.top+row*(rowHeight+gap), baseline=y-fm.top;
            p.setColor(s.text);p.setTextAlign(Paint.Align.LEFT);c.drawText(LABELS[i],l.left,baseline,p);
            p.setTextAlign(Paint.Align.RIGHT);
            float gy=y+rowHeight-gauge;
            if(classic){
                c.drawText(current[i],l.currentEnd,baseline,p);c.drawText(targets[i],l.goalEnd,baseline,p);
                c.drawText(percents[i],l.percentEnd,baseline,p);
                p.setTextAlign(Paint.Align.CENTER);c.drawText("/",l.slashCenter,baseline,p);
                float trackRight=Math.max(l.left+1,l.right-GaugePalette.LAP_LABEL_WIDTH_DP);
                float trackWidth=trackRight-l.left;
                p.setColor(Color.argb(72,Color.red(s.text),Color.green(s.text),Color.blue(s.text)));
                c.drawRoundRect(new RectF(l.left,gy,trackRight,gy+gauge),gauge/2,gauge/2,p);
                long lap=RevenueMath.lapCount(values[i],goals[i]);
                float fill=RevenueMath.progress(values[i],goals[i]);
                boolean layered=lap>=2 && s.isSecondLap(values[i],goals[i],data.month,now);
                int active=GaugePalette.currentColor(lap,s.paceAchieved,s.secondLap);
                if(layered){
                    p.setColor(GaugePalette.previousColor(lap,s.paceAchieved,s.secondLap));
                    if(GaugeDrawing.rainbowLap(lap-1))GaugeDrawing.rainbow(c,p,l.left,gy,trackWidth,gauge);
                    else c.drawRoundRect(new RectF(l.left,gy,trackRight,gy+gauge),gauge/2,gauge/2,p);
                    p.setColor(active);
                    if(GaugeDrawing.rainbowLap(lap))GaugeDrawing.rainbow(c,p,l.left,gy,trackWidth*fill,gauge);
                    else c.drawRect(l.left,gy,l.left+trackWidth*fill,gy+gauge,p);
                }else if(fill>0){
                    p.setColor(s.gaugeColor(values[i],goals[i],data.month,now,colors[i]));
                    c.drawRoundRect(new RectF(l.left,gy,l.left+trackWidth*fill,gy+gauge),gauge/2,gauge/2,p);
                }
                GaugeDrawing.divisions(c,l.left,gy,trackWidth,gauge,1f/s.tickDivisor,2f);
                if(i==0)GaugeDrawing.targetMarker(c,l.left,gy,trackWidth,gauge,
                    RevenueMath.targetProgress(data.month,goals[i],now),s.targetMarkerColor);
                if(lap>=2){
                    GaugeDrawing.lapLabel(context,c,lap,layered?active:GaugePalette.PACE_UNKNOWN,l.right,gy,gauge);
                }
            }else{
                c.drawText(current[i],l.right,baseline,p);
                // Past/future months: bar stays a grayscale track at zero.
                p.setColor(Color.argb(72,Color.red(s.text),Color.green(s.text),Color.blue(s.text)));
                c.drawRoundRect(new RectF(l.left,gy,l.right,gy+gauge),gauge/2,gauge/2,p);
            }
        }
        if(l.footerHeight>0){
            p.setTextSize(8);p.setTextAlign(Paint.Align.LEFT);p.setColor(s.text);
            String info=footer(data);
            while(p.measureText(info)>l.right-l.left && p.getTextSize()>5) p.setTextSize(p.getTextSize()-.25f);
            c.drawText(info,l.left,panelHeight-(h-l.bottom)-1,p);
        }
        return result;
    }
    static String footer(RevenueStore.Data d){
        if(d.loading) return "更新中";
        if(!d.error.isEmpty()) return RevenueFailure.label(d.errorCode)+"・前回値を表示";
        if(d.couponAt==0) return "初回取得待ち";
        return "";
    }
    static String description(RevenueStore.Data d){
        StringBuilder b=new StringBuilder(d.month+" ");long[] v=d.values(),g=d.goals();
        long now=System.currentTimeMillis();
        for(int i:DISPLAY_ORDER){
            b.append(LABELS[i]).append(' ').append(RevenueMath.moneyNet(v[i]));
            if(RevenueMath.classicGauge(d.month,now))
                b.append('/').append(RevenueMath.money(g[i])).append(' ').append(RevenueMath.percentNet(v[i],g[i]));
            b.append("。 ");
        }
        return b.append(footer(d)).toString();
    }
}

