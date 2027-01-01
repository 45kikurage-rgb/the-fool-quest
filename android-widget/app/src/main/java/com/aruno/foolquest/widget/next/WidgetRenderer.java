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
        String[] current=new String[3]; String[] percents=new String[3];
        long now=System.currentTimeMillis();
        boolean showPercent=RevenueMath.month(now).equals(data.month);
        float font=s.font;
        for(int i=0;i<3;i++){current[i]=RevenueMath.moneyNet(values[i]);percents[i]=RevenueMath.gaugePercent(data.month,values[i],goals[i],now);}
        // Amount right-aligned, no goal; percent only in the current month.
        float percentWidth=showPercent?(l.right-l.labelEnd)*23f/52f:0;
        float amountWidth=l.right-l.labelEnd-3-percentWidth;
        p.setTextSize(font);
        font=Math.min(font,s.font*l.labelWidth()/p.measureText("Coupon"));
        font=Math.min(font,s.font*amountWidth/p.measureText("¥9,999,999"));
        if(showPercent)font=Math.min(font,s.font*percentWidth/p.measureText("999.99%"));
        for(int i=0;i<3;i++){
            font=Math.min(font,s.font*amountWidth/p.measureText(current[i]));
            if(showPercent)font=Math.min(font,s.font*percentWidth/p.measureText(percents[i]));
        }
        float gauge=Math.min(s.gauge,Math.max(1,l.rowHeight*.2f));
        font=Math.max(1,Math.min(font,(l.rowHeight-gauge-3)/1.3f));
        // Small-font hinting is not perfectly proportional to measurements at the
        // larger reference size. Validate the final raster font before drawing.
        p.setTextSize(font);
        for(int attempt=0;attempt<100&&font>1;attempt++){
            boolean fits=p.measureText("Coupon")<=l.labelWidth()&&p.measureText("¥9,999,999")<=amountWidth
                &&(!showPercent||p.measureText("999.99%")<=percentWidth);
            for(int i=0;i<3;i++)fits&=p.measureText(current[i])<=amountWidth
                &&(!showPercent||p.measureText(percents[i])<=percentWidth);
            if(fits)break;
            font=Math.max(1,font-.1f);p.setTextSize(font);
        }
        result.font=font; result.adjusted=font<s.font-.25f||gauge<s.gauge||l.adjustedPadding||s.gap>h*.1f;
        p.setTextSize(font); Paint.FontMetrics fm=p.getFontMetrics();
        float gap=Math.min(s.gap,h*.1f);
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
            c.drawText(current[i],showPercent?l.right-percentWidth:l.right,baseline,p);
            if(showPercent)c.drawText(percents[i],l.right,baseline,p);
            float gy=y+rowHeight-gauge;
            // Bar stays as a grayscale track at zero; it does not extend.
            p.setColor(Color.argb(72,Color.red(s.text),Color.green(s.text),Color.blue(s.text)));
            c.drawRoundRect(new RectF(l.left,gy,l.right,gy+gauge),gauge/2,gauge/2,p);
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
        StringBuilder b=new StringBuilder(d.month+" ");long[] v=d.values();
        for(int i:DISPLAY_ORDER)b.append(LABELS[i]).append(' ').append(RevenueMath.moneyNet(v[i])).append("。 ");
        return b.append(footer(d)).toString();
    }
}

