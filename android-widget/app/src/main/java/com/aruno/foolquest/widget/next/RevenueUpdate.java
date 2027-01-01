package com.aruno.foolquest.widget.next;

import android.content.Context;
import android.net.ConnectivityManager;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayList;
import java.util.List;

final class RevenueUpdate {
    private static final AtomicBoolean BUSY=new AtomicBoolean(false);
    private static final ExecutorService EXECUTOR=Executors.newSingleThreadExecutor();
    private static final Object LOCK=new Object();
    private static final List<Runnable> WAITERS=new ArrayList<>();
    static boolean busy(){return BUSY.get();}
    static void start(Context c,Runnable done){
        Context app=c.getApplicationContext();
        synchronized(LOCK){
            if(done!=null)WAITERS.add(done);
            if(!BUSY.compareAndSet(false,true))return;
        }
        try { RevenueWidget.renderAll(app); } catch(RuntimeException failed) { RenderStatus.recordFailure(app,"更新開始時の再描画",failed); }
        try { EXECUTOR.execute(()->{
            HttpURLConnection con=null;
            try {
                try {
                    String month=RevenueMath.month(System.currentTimeMillis());
                    ConnectivityManager connectivity=app.getSystemService(ConnectivityManager.class);
                    if(connectivity!=null&&connectivity.getActiveNetwork()==null)throw new RevenueHttp.Offline();
                    con=(HttpURLConnection)new URL(RevenueStore.API+month).openConnection();
                    String raw=RevenueHttp.read(con);long value;
                    try{value=RevenueStore.validateCoupon(raw,month);}catch(Exception invalid){throw new RevenueHttp.InvalidResponse();}
                    // A request crossing the JST month boundary must not become the new current month.
                    RevenueStore.saveCoupon(app,month,value);
                }catch(Exception e){
                    RevenueStore.saveFailure(app,RevenueFailure.code(e));
                }finally{
                    if(con!=null)con.disconnect();
                }
                // Item 2-5: the daily reader is independent of the monthly
                // fetch. A monthly failure (offline, invalid reply) must not
                // skip the daily refresh for the months the widgets show.
                try {
                    java.util.Set<String> months=new java.util.LinkedHashSet<>();
                    for(int id:CalendarWidget.ids(app))months.add(CalendarWidgetState.month(app,id));
                    for(String selected:months){
                        try{CouponDailyReader.refresh(app,selected);}
                        catch(Exception unavailable){/* Keep the monthly reader and last verified snapshot independent. */}
                    }
                }catch(RuntimeException ignored){/* Daily refresh must not block completion. */}
                // Canonical state fetch + unsent ops resend (code53 §3).
                // Independent of the monthly/daily readers above.
                try{ResultCache.syncNow(app);}catch(RuntimeException ignored){}
            } finally { complete(app); }
        }); } catch(RuntimeException unavailable) {
            try { RevenueStore.saveFailure(app,"SCHEDULE"); }
            finally { complete(app); }
        }
    }
    private static void redraw(Context app){
        // A launcher/RemoteViews failure must not block the reader or its callbacks.
        try { RevenueWidget.renderAll(app); } catch(RuntimeException failed) { RenderStatus.recordFailure(app,"更新後の再描画",failed); }
        try { CalendarWidget.renderAll(app); } catch(RuntimeException failed) { RenderStatus.recordFailure(app,"更新後の再描画",failed); }
    }
    private static void complete(Context app){
        List<Runnable> completed;
        synchronized(LOCK){BUSY.set(false);completed=new ArrayList<>(WAITERS);WAITERS.clear();}
        redraw(app);
        for(Runnable callback:completed){try{callback.run();}catch(RuntimeException ignored){}}
    }
}
