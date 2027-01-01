package com.aruno.foolquest.widget.next;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.util.TypedValue;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Offline-capable native revenue management; Ledger Coupon stays read-only,
 * manual Coupon revenue is a separate local addition (code52). */
public final class ManagementActivity extends Activity {
    private static final int OPEN_CSV=1, OPEN_MIGRATION=2, SAVE_BACKUP=3, SAVE_CANONICAL=4, OPEN_CANONICAL=5;
    static final String EXTRA_WIDGET_TAP="com.aruno.foolquest.widget.next.OPEN_REVENUE";
    static PendingIntent tapIntent(Context context) {
        Intent intent=new Intent(context,ManagementActivity.class)
            .putExtra(EXTRA_WIDGET_TAP,true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context,2,intent,
            PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    private RevenueManager model;
    private boolean showingHome;
    private LinearLayout content;
    private TextView status;
    private int background=0xff101010, foreground=0xffeeeeee;
    private final DayChangeObserver dayChanges=new DayChangeObserver(this,()->{
        if(model!=null&&showingHome)execute(this::showHome);
    });
    private interface Task {void run() throws Exception;}
    private void execute(Task t){try{t.run();}catch(Exception e){alert("操作できません",e.getMessage()==null?"保存・入力を確認してください":e.getMessage());}}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        execute(()->{model=new RevenueManager(this);model.projectWidget();showHome();});
        if(getIntent().getBooleanExtra(EXTRA_WIDGET_TAP,false))refreshFromWidget();
    }
    @Override protected void onResume(){super.onResume();if(model!=null)execute(()->{model=new RevenueManager(this);showHome();});dayChanges.start();}
    @Override protected void onPause(){dayChanges.stop();super.onPause();}
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);setIntent(intent);
        if(intent!=null && intent.getBooleanExtra(EXTRA_WIDGET_TAP,false)) {
            if(model!=null)execute(this::showHome);
            refreshFromWidget();
        }
    }
    private void refreshFromWidget() {
        if(model==null)return;
        RevenueJob.cancelQueuedManual(this);
        RevenueUpdate.start(this,()->runOnUiThread(()->{
            if(!isFinishing()&&!isDestroyed()&&showingHome)execute(this::showHome);
        }));
        if(showingHome&&status!=null)status.setText("更新中（正常値は維持）");
    }
    private void alert(String title,String message){
        if(isFinishing())return;
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK",null).setNeutralButton("バックアップ・復旧",(d,w)->startActivity(new Intent(this,BackupActivity.class))).show());
    }
    private void screen(String title) {
        showingHome=false;
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);scroll.setBackgroundColor(background);
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16),dp(24),dp(16),dp(28));scroll.addView(content);setContentView(scroll);
        TextView head=text(title,22);head.setGravity(Gravity.CENTER_VERTICAL);content.addView(head);
    }
    private TextView text(String value,int size) {
        TextView t=new TextView(this);t.setText(value);t.setTextColor(foreground);
        t.setTextSize(size);t.setPadding(dp(4),dp(10),dp(4),dp(10));BundledFont.apply(t);return t;
    }
    private void info(String value){TextView t=text(value,13);t.setTextColor(0xffbbbbbb);content.addView(t);}
    private Button action(String name,Task task) {
        Button button=new Button(this);button.setAllCaps(false);button.setText(name);BundledFont.apply(button);
        button.setOnClickListener(v->execute(task));content.addView(button,new LinearLayout.LayoutParams(-1,-2));return button;
    }
    private void heading(String value) {
        TextView t=text(value,18);t.setTextColor(0xffcaff40);content.addView(t);
    }
    private void section(String value) {
        TextView t=text(value,14);t.setTextColor(0xffffd43b);
        t.setPadding(dp(4),dp(20),dp(4),dp(6));content.addView(t);
    }
    static final String[] CSV_ACQUIRE_CHOICES={"自動で取得（ポイント履歴）","Chromeでポイント履歴を開く"};
    /** Where a balance-fix entry is stored: increase adds revenue, decrease is a loss. */
    static String balanceFixRoute(String category,boolean increase){
        RevenueManager.requireCategory(category);
        if(increase)return "coupon".equals(category)?"couponManual":"manual";
        return "loss:"+category;
    }
    private Button makeButton(String name,Task task,boolean primary){
        Button button=new Button(this);button.setAllCaps(false);button.setText(name);
        button.setSingleLine(true);button.setTextSize(15);BundledFont.apply(button);
        button.setAutoSizeTextTypeUniformWithConfiguration(11,15,1,TypedValue.COMPLEX_UNIT_SP);
        if(primary){button.setBackgroundColor(0xffffd43b);button.setTextColor(0xff111111);}
        button.setOnClickListener(v->execute(task));return button;
    }
    private LinearLayout twoColumns(){
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
        content.addView(row,new LinearLayout.LayoutParams(-1,-2));return row;
    }
    private LinearLayout columnBox(LinearLayout row,String title,boolean first){
        LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(10),dp(10),dp(10),dp(10));
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xff161616);bg.setStroke(dp(1),0xff333333);bg.setCornerRadius(dp(12));
        col.setBackground(bg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1f);
        if(first)lp.rightMargin=dp(5);else lp.leftMargin=dp(5);
        row.addView(col,lp);
        TextView head=text(title,17);head.setPadding(dp(2),0,dp(2),dp(6));col.addView(head);
        return col;
    }
    /** One fixed-height metric row so Coupon/TikTok rows line up in the same band. */
    private void metricRow(LinearLayout col,String label,String value,String tag,boolean gold){
        android.text.SpannableString span=new android.text.SpannableString(label+"\n"+value);
        span.setSpan(new android.text.style.AbsoluteSizeSpan(12,true),0,label.length(),0);
        span.setSpan(new android.text.style.ForegroundColorSpan(0xffbbbbbb),0,label.length(),0);
        span.setSpan(new android.text.style.AbsoluteSizeSpan(16,true),label.length()+1,span.length(),0);
        if(gold)span.setSpan(new android.text.style.ForegroundColorSpan(0xffffd43b),label.length()+1,span.length(),0);
        TextView t=new TextView(this);t.setText(span);t.setTextColor(foreground);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(dp(2),0,dp(2),0);
        if(tag!=null)t.setTag(tag);
        BundledFont.apply(t);
        col.addView(t,new LinearLayout.LayoutParams(-1,dp(48)));
    }
    private Button columnButton(LinearLayout col,String name,Task task,boolean primary){
        Button button=makeButton(name,task,primary);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(52));
        lp.topMargin=dp(8);col.addView(button,lp);return button;
    }
    private void halfButton(LinearLayout row,String name,Task task,boolean first){
        Button button=makeButton(name,task,false);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(52),1f);
        if(first)lp.rightMargin=dp(5);else lp.leftMargin=dp(5);
        row.addView(button,lp);
    }
    private void settingRow(String name,Task task){
        Button button=makeButton(name+"　›",task,false);
        button.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        button.setBackgroundColor(0xff181818);button.setTextColor(foreground);
        button.setPadding(dp(14),0,dp(14),0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(52));
        lp.topMargin=dp(6);content.addView(button,lp);
    }
    private String money(long yen){return RevenueMath.money(yen);}
    private String netMoney(long yen){return RevenueMath.moneyNet(yen);}
    private String today(){return RevenueMath.date("yyyy-MM-dd",System.currentTimeMillis());}
    private void showCouponDailyConnection(){
        android.widget.EditText key=new android.widget.EditText(this);
        key.setSingleLine(true);
        key.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setTypeface(getResources().getFont(R.font.aru_widget_rounded));
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20),0,dp(20),0);
        Button help=new Button(this);help.setText("専用キーの確認ページを開く");help.setAllCaps(false);BundledFont.apply(help);
        help.setOnClickListener(v->openUrl("https://aruno-consolidated-ledger-api.45kikurage.workers.dev/api/v1/admin/mybest-reader-key"));
        form.addView(help);form.addView(key);
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("クーポン日別の接続設定")
            .setMessage("通常のパスワードではなく、日別収益の読取専用キーを入力します。確認ページで管理者認証後に表示されるキーをコピーし、ここへ貼り付けて保存してください。")
            .setView(form).setNegativeButton("戻る",null)
            .setNeutralButton("接続解除",(d,w)->execute(()->{
                CouponDailyReader.setToken(this,"");CalendarWidget.renderAll(this);showHome();
            }))
            .setPositiveButton("保存",(d,w)->execute(()->{
                String token=key.getText().toString().trim();
                if(token.isEmpty())throw new IllegalArgumentException("読取専用キーを入力してください");
                CouponDailyReader.setToken(this,token);
                RevenueJob.requestRefresh(this);
                showHome();
            })).show());
    }
    private void showHome() throws Exception {
        screen(getString(R.string.app_name));showingHome=true;
        String month=model.month();
        // One extraction result for the whole home screen (§5).
        MonthSummary summary=model.summary(month);
        long tiktok=summary.tiktokGross,coupon=summary.couponGross;
        long tLoss=summary.tiktokLoss,cLoss=summary.couponLoss;
        long total=summary.totalNet;
        long tg=model.goal("tiktok"),cg=model.goal("coupon");
        long goalTotal;
        try{goalTotal=CanonicalState.plus(tg,cg);}
        catch(IllegalArgumentException overflow){goalTotal=CanonicalState.MAX;}
        long now=System.currentTimeMillis();
        long cTarget=RevenueMath.targetThroughToday(month,cg,now);
        long tTarget=RevenueMath.targetThroughToday(month,tg,now);
        heading(month+" 収益");
        content.addView(text("Total   "+netMoney(total)+" / "+money(goalTotal),19));
        long gross;
        if(tiktok<0||coupon<0)gross=-1;
        else try{gross=CanonicalState.plus(tiktok,coupon);}
        catch(IllegalArgumentException overflow){gross=-1;}
        info("収益 "+money(gross)+" − 損失 "+money(tLoss+cLoss));
        TextView totalTarget=text("今日までの目標（"+RevenueMath.date("M/d",now)+"） "
            +money(cTarget<0||tTarget<0?-1:cTarget+tTarget),13);
        totalTarget.setTag("target-total");totalTarget.setTextColor(0xffffd43b);
        totalTarget.setPadding(dp(4),0,dp(4),dp(8));content.addView(totalTarget);

        section("更新");
        LinearLayout updateRow=twoColumns();
        LinearLayout couponCol=columnBox(updateRow,"Coupon",true);
        metricRow(couponCol,"収益",money(coupon),null,false);
        metricRow(couponCol,"損失",money(cLoss),null,false);
        metricRow(couponCol,"今日までの目標",money(cTarget),"target-coupon",true);
        columnButton(couponCol,"データ更新",()->{
            RevenueUpdate.start(this,()->runOnUiThread(()->execute(this::showHome)));
            if(status!=null)status.setText("更新中（正常値は維持）");
        },true);
        TextView dailyStatus=text(CouponDailyReader.status(this,month)
            .replace("クーポン日別：","日別：")
            .replaceAll("（\\d{4}-\\d{2}-\\d{2} (\\d{2}:\\d{2})）"," $1"),12);
        dailyStatus.setTextColor(0xffbbbbbb);dailyStatus.setGravity(Gravity.CENTER_VERTICAL);
        dailyStatus.setPadding(dp(2),0,dp(2),0);
        dailyStatus.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams dailyLp=new LinearLayout.LayoutParams(-1,dp(52));
        dailyLp.topMargin=dp(8);couponCol.addView(dailyStatus,dailyLp);
        LinearLayout tiktokCol=columnBox(updateRow,"TikTok",false);
        metricRow(tiktokCol,"収益",money(tiktok),null,false);
        metricRow(tiktokCol,"損失",money(tLoss),null,false);
        metricRow(tiktokCol,"今日までの目標",money(tTarget),"target-tiktok",true);
        columnButton(tiktokCol,"CSV取得",this::showCsvAcquire,false);
        columnButton(tiktokCol,"CSV読込",()->pick("text/*",OPEN_CSV),false);
        status=text(RevenueUpdate.busy()?"更新中（正常値は維持）":"",13);content.addView(status);
        info(ResultCache.statusText(this));

        long couponManual=model.couponManualTotal(month);
        if(couponManual>0){
            long ledger=model.couponLedger(month);
            info("Coupon収益のうち手動追加 "+money(couponManual)
                +(ledger>=0?"（台帳取得分 "+money(ledger)+"）":"（台帳取得分は未取得）"));
        }
        if(coupon<0)info("Couponは未取得です。ネットワーク接続後に更新してください。");
        else if(model.couponLedger(month)<0)
            info("Couponの台帳取得分は未取得です。手動追加分のみ表示しています。");
        if(tiktok<0)info("TikTokは未登録です。CSVまたはサイトの旧データを取り込んでください。");
        info("ウィジェットは同じ端末内の収益・目標を表示します。Couponの台帳取得分は中央管理台帳の読取専用で、手動追加分は別に加算します。");
        int excludedRows=summary.excludedRows;
        if(excludedRows>0)info("読み取れなかった記録が"+excludedRows+"件あります。表示から除外しています。");
        String renderFailure=RenderStatus.latest(this);
        if(!renderFailure.isEmpty())info(renderFailure);

        section("収支修正");
        LinearLayout fixRow=twoColumns();
        halfButton(fixRow,"Coupon",()->showBalanceFix("coupon"),true);
        halfButton(fixRow,"TikTok",()->showBalanceFix("tiktok"),false);

        section("履歴・目標");
        LinearLayout historyRowLayout=twoColumns();
        halfButton(historyRowLayout,"収支修正の履歴",this::showHistory,true);
        halfButton(historyRowLayout,"月間目標を設定",this::showGoals,false);

        section("設定");
        settingRow("表示設定・進捗ゲージ",()->startActivity(new Intent(this,SettingsActivity.class)));
        settingRow("クーポン日別の接続設定",this::showCouponDailyConnection);
        settingRow("正本（中央台帳）の接続・移行",this::showCanonical);
        settingRow("バックアップ・復元",this::showBackupMenu);
        if(!BackupCoordinator.get(this).meta.getString("error","").isEmpty() || BackupCoordinator.get(this).meta.getString("tree","").isEmpty()){
            info(BackupCoordinator.get(this).status());
            action("自動バックアップの保存先を設定・確認",()->startActivity(new Intent(this,BackupActivity.class)));
        }
    }
    private void showCsvAcquire(){
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("CSV取得")
            .setItems(CSV_ACQUIRE_CHOICES,(d,w)->execute(()->{
                if(w==0)startActivity(new Intent(this,PayFetchActivity.class));
                else openUrl("https://wallet.vaton.jp/point/point_logs");
            }))
            .setNegativeButton("やめる",null).show());
    }
    private void showBackupMenu() throws Exception {
        screen("バックアップ・復元");
        action("← 収益管理へ戻る",this::showHome);
        action("自動バックアップ・復旧を開く",()->startActivity(new Intent(this,BackupActivity.class)));
        info(BackupCoordinator.get(this).status());
        heading("サイトからの一度限りの移行");
        info("旧サイトと同じChromeで「移行ファイル作成」を開き、保存したJSONをここで取り込んでください。現在のアプリデータを上書きする前に確認します。");
        action("旧サイトの移行ファイル作成ページ",()->
            openUrl("https://the-fool-quest.45kikurage.workers.dev/manage-export.html"));
        action("GitHub Pages版の移行ファイル作成ページ",()->
            openUrl("https://45kikurage-rgb.github.io/the-fool-quest/manage-export.html"));
        action("旧サイトのJSONを取り込む",()->pick("application/json",OPEN_MIGRATION));
        action("アプリの全履歴をJSONでバックアップ",()->{
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE,"the-fool-quest-backup-"+today()+".json");
            startActivityForResult(intent,SAVE_BACKUP);
        });
        info("サイト内の元データは削除しません。バックアップも端末外に保存してください。");
    }
    private void openUrl(String url) {
        Intent browser=new Intent(Intent.ACTION_VIEW,Uri.parse(url));
        browser.setPackage("com.android.chrome");
        try { startActivity(browser); }
        catch(Exception e) {
            browser.setPackage(null);
            try { startActivity(browser); }
            catch(Exception unavailable) { alert("ブラウザを開けません",url); }
        }
    }
    private void pick(String mime,int code) {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType(mime);i.addCategory(Intent.CATEGORY_OPENABLE);
        if(code==OPEN_MIGRATION)i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/plain","application/octet-stream"});
        if(code==OPEN_CSV)i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/csv","text/plain","text/comma-separated-values","application/vnd.ms-excel","application/octet-stream"});
        startActivityForResult(i,code);
    }
    private String csvAcquisitionDate(Uri uri, VatonRevenueCsv.CsvResult parsed) {
        if (!parsed.datesComplete) return "";
        String column=android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED;
        try (android.database.Cursor cursor=getContentResolver().query(uri,new String[]{column},null,null,null)) {
            if(cursor==null||!cursor.moveToFirst())return "";
            int index=cursor.getColumnIndex(column);
            if(index<0||cursor.isNull(index))return "";
            return VatonRevenueCsv.suggestAcquiredDate(parsed,cursor.getLong(index),System.currentTimeMillis());
        } catch(IllegalArgumentException|SecurityException ignored) {
            return "";
        }
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        execute(()->{
            if(request==SAVE_CANONICAL) {
                try(OutputStream stream=getContentResolver().openOutputStream(uri)) {
                    if(stream==null)throw new IllegalArgumentException("出力先が開けません");
                    stream.write(CanonicalExport.encode(model.state(),System.currentTimeMillis())
                        .getBytes(StandardCharsets.UTF_8));
                }
                alert("書き出し完了","正本JSONを保存しました。鍵は含まれていません。");
            }else if(request==SAVE_BACKUP) {
                try(OutputStream stream=getContentResolver().openOutputStream(uri)) {
                    if(stream==null)throw new IllegalArgumentException("出力先が開けません");
                    stream.write(model.backup().getBytes(StandardCharsets.UTF_8));
                }
                alert("バックアップ完了","ファイルを保存しました。既存サイトの記録は変更していません。");
            }else {
                byte[] input=readLimited(uri,request==OPEN_CSV||request==OPEN_CANONICAL?4_000_000:2_000_000);
                if(request==OPEN_CSV) {
                    VatonRevenueCsv.CsvResult parsed=VatonRevenueCsv.parseCsv(input);
                    String name=uri.getLastPathSegment();
                    if(name==null)name="選択したCSV";
                    final String file=name;
                    String month=parsed.datesComplete ? parsed.datesMonth : model.month();
                    long old=model.csvBase(month);
                    EditText acquired=new EditText(this);
                    acquired.setSingleLine(true);BundledFont.apply(acquired);
                    acquired.setHint("取得日（任意） yyyy-MM-dd");
                    String candidate=csvAcquisitionDate(uri,parsed);
                    if(!candidate.isEmpty())acquired.setText(candidate);
                    AlertDialog.Builder confirm=new AlertDialog.Builder(this).setTitle("CSV反映の確認")
                        .setMessage("対象月："+month+"\n新CSV："+money(parsed.total)+"（"+parsed.count+"件）"
                            +"\n日別："+(parsed.datesComplete?"保存可能":"日付を確認できないため月計のみ")
                            +"\n既存CSV："+money(old)
                            +"\n\n既存CSV合計を置き換えます。手動追加分は別に保持します。"
                            +(parsed.datesComplete?"\n取得日まで明細のない日は0円で表示します。":"")
                            +(!candidate.isEmpty()?"\nファイルの最終更新日時から取得日を入力しました。違う場合は修正してください。":""))
                        .setNegativeButton("やめる",null)
                        .setPositiveButton("この金額に更新",(d,w)->execute(()->{
                            model.setCsv(month,parsed,file,acquired.getText().toString().trim());showHome();
                        }));
                    if(parsed.datesComplete)confirm.setView(acquired);
                    BundledFont.applyDialog(confirm.show());
                } else if(request==OPEN_CANONICAL) {
                    JSONObject imported=CanonicalExport.decode(decodeUtf8(input));
                    BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("正本JSONの読込")
                        .setMessage(CanonicalExport.summary(imported)
                            +"\n\n現在の正本をこの内容で置き換えます。置き換え前の状態は世代履歴に残ります。")
                        .setNegativeButton("キャンセル",null)
                        .setPositiveButton("置き換える",(d,w)->execute(()->{
                            BackupCoordinator.get(this).capture("safety",true);
                            model.replaceCanonical(imported);showHome();
                            alert("読込完了","正本を置き換えました。未送信の場合は自動で再送します。");
                        })).show());
                } else if(request==OPEN_MIGRATION) {
                    String json=decodeUtf8(input);
                    JSONObject payload=new JSONObject(json);
                    RevenueManager.validate(payload);
                    int n=payload.getJSONObject("months").length(),m=payload.getJSONArray("manual").length();
                    BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("旧サイトの履歴を移行")
                        .setMessage("対象：月別"+n+"件／手動追加"+m+"件\n\nアプリ内の既存履歴・目標を移行ファイルの内容で置き換えます。既存アプリデータを残す場合、先にJSONバックアップしてください。Couponの当月値は中央管理台帳から取得します。")
                        .setNegativeButton("キャンセル",null)
                        .setPositiveButton("移行する",(d,w)->execute(()->{
                            BackupCoordinator.get(this).capture("safety",true);
                            model.replaceFromJson(json);showHome();
                            alert("移行完了","収益・目標・過去の履歴を取り込みました。実際の金額と照合してください。");
                        })).show());
                }
            }
        });
    }
    private String decodeUtf8(byte[] bytes) throws Exception {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
        }catch(CharacterCodingException e){throw new IllegalArgumentException("UTF-8で読み取れません");}
    }
    private byte[] readLimited(Uri uri,int limit) throws Exception {
        try(InputStream stream=getContentResolver().openInputStream(uri)){
            if(stream==null)throw new IllegalArgumentException("ファイルが開けません");
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int count;
            while((count=stream.read(buffer))!=-1){
                if(out.size()+count>limit)throw new IllegalArgumentException("ファイルサイズが上限を超えています");
                out.write(buffer,0,count);
            }
            return out.toByteArray();
        }
    }
    private EditText field(String initial,boolean number){
        EditText input=new EditText(this);input.setSingleLine(true);input.setText(initial);
        input.setTextColor(0xff222222);BundledFont.apply(input);
        if(number)input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        return input;
    }
    private LinearLayout form(String[] labels,EditText[] inputs) {
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(16),dp(12),dp(16),dp(8));
        for(int i=0;i<inputs.length;i++){
            TextView label=new TextView(this);label.setText(labels[i]);label.setTextColor(0xff333333);BundledFont.apply(label);
            group.addView(label);group.addView(inputs[i]);
        }
        return group;
    }
    private void showBalanceFix(String category) throws Exception {
        RevenueManager.requireCategory(category);
        boolean coupon="coupon".equals(category);
        EditText date=field(today(),false),value=field("",true);
        boolean[] increase={true};
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(16),dp(12),dp(16),dp(8));
        TextView dateLabel=new TextView(this);dateLabel.setText("日付（yyyy-MM-dd）");
        dateLabel.setTextColor(0xff333333);BundledFont.apply(dateLabel);
        group.addView(dateLabel);group.addView(date);
        LinearLayout seg=new LinearLayout(this);seg.setOrientation(LinearLayout.HORIZONTAL);
        Button plus=new Button(this),minus=new Button(this);
        for(Button b:new Button[]{plus,minus}){b.setAllCaps(false);b.setTextSize(16);BundledFont.apply(b);}
        plus.setText("＋ 増やす");minus.setText("－ 減らす");
        Runnable paint=()->{
            plus.setBackgroundColor(increase[0]?0xffffd43b:0xffeeeeee);
            plus.setTextColor(0xff111111);
            minus.setBackgroundColor(increase[0]?0xffeeeeee:0xffffd43b);
            minus.setTextColor(0xff111111);
        };
        plus.setOnClickListener(v->{increase[0]=true;paint.run();});
        minus.setOnClickListener(v->{increase[0]=false;paint.run();});
        paint.run();
        LinearLayout.LayoutParams segLp=new LinearLayout.LayoutParams(0,dp(52),1f);
        segLp.rightMargin=dp(4);seg.addView(plus,segLp);
        LinearLayout.LayoutParams segLp2=new LinearLayout.LayoutParams(0,dp(52),1f);
        segLp2.leftMargin=dp(4);seg.addView(minus,segLp2);
        LinearLayout.LayoutParams segRowLp=new LinearLayout.LayoutParams(-1,-2);
        segRowLp.topMargin=dp(10);segRowLp.bottomMargin=dp(10);
        group.addView(seg,segRowLp);
        TextView amountLabel=new TextView(this);amountLabel.setText("金額（円）");
        amountLabel.setTextColor(0xff333333);BundledFont.apply(amountLabel);
        group.addView(amountLabel);group.addView(value);
        if(coupon){
            TextView note=new TextView(this);
            note.setText("増やす分は中央管理台帳の取得分とは別に加算します。台帳を再取得しても消えたり二重に数えたりしません。");
            note.setTextColor(0xff555555);note.setTextSize(12);BundledFont.apply(note);
            group.addView(note);
        }
        BundledFont.applyDialog(new AlertDialog.Builder(this)
            .setTitle((coupon?"Coupon":"TikTok")+"の収支修正")
            .setView(group)
            .setNegativeButton("やめる",null)
            .setPositiveButton("保存",(d,w)->execute(()->{
                long amount=RevenueManager.parseAmount(value.getText().toString(),true);
                String day=date.getText().toString();
                switch(balanceFixRoute(category,increase[0])){
                    case "couponManual":model.addCouponManual(day,amount);break;
                    case "manual":model.addManual(day,amount);break;
                    default:model.addLoss(day,category,amount);break;
                }
                showHome();
            })).show());
    }
    private void showGoals() throws Exception {
        EditText t=field(String.valueOf(model.goal("tiktok")),true);
        EditText c=field(String.valueOf(model.goal("coupon")),true);
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("月間目標設定")
            .setView(form(new String[]{"Coupon（円）","TikTok（円）"},new EditText[]{c,t}))
            .setNegativeButton("キャンセル",null)
            .setPositiveButton("保存",(d,w)->execute(()->{
                model.setGoals(RevenueManager.parseAmount(t.getText().toString(),true),
                    RevenueManager.parseAmount(c.getText().toString(),true));
                showHome();
            })).show());
    }
    private String tableAmount(long yen) {
        return yen==RevenueMath.UNKNOWN?"—":
            (yen<0?"−":"")+String.format(Locale.JAPAN,"%,d",Math.abs(yen));
    }
    private TextView historyCell(String label,int position,boolean header,boolean strong) {
        TextView cell=new TextView(this);
        cell.setText(label);
        cell.setTextColor(0xfff6f6f6);
        // Aggregate labels carry the unknown-month note on a second
        // line so it cannot clip inside the narrow label column.
        cell.setSingleLine(!label.contains("\n"));
        cell.setGravity((position==0?Gravity.START:Gravity.END)|Gravity.CENTER_VERTICAL);
        cell.setPadding(dp(position==0?4:2),dp(3),dp(position==0?1:3),dp(3));
        // Every cell uses the bundled font, not only header/total rows
        // (user font policy 2026-11-30).
        BundledFont.apply(cell);
        cell.setAutoSizeTextTypeUniformWithConfiguration(9,header?12:13,1,TypedValue.COMPLEX_UNIT_SP);
        android.graphics.drawable.GradientDrawable border=new android.graphics.drawable.GradientDrawable();
        border.setColor(0xff090909);
        border.setStroke(dp(1),0xffeeeeee);
        cell.setBackground(border);
        cell.setContentDescription(label);
        return cell;
    }
    private LinearLayout historyRow(LinearLayout table,String[] data,boolean header,boolean strong,String description,Task tap) {
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        float[] weights={0.19f,0.27f,0.27f,0.27f};
        for(int i=0;i<4;i++){
            TextView cell=historyCell(data[i],i,header,strong);
            row.addView(cell,new LinearLayout.LayoutParams(0,dp(header?44:50),weights[i]));
        }
        if(tap!=null){
            row.setClickable(true);
            row.setFocusable(true);
            row.setContentDescription(description+"　詳細を開く");
            row.setOnClickListener(v->execute(tap));
        }else row.setContentDescription(description);
        table.addView(row,new LinearLayout.LayoutParams(-1,-2));
        return row;
    }
    private void showHistory() throws Exception {
        screen("収支修正の履歴");
        action("← 管理トップへ",this::showHome);
        info("単位：円　損失控除後の収支を表示。月を押すと増やす／減らすの編集・削除ができます。");
        // One extraction (MonthSummary) and one row builder (HistoryRows)
        // for all-period, year and month rows alike (code53 §5/§7).
        List<MonthSummary> summaries=new ArrayList<>();
        for(String month:MonthSummary.knownMonths(model.state(),model.month()))
            summaries.add(model.summary(month));
        LinearLayout table=new LinearLayout(this);
        table.setOrientation(LinearLayout.VERTICAL);
        table.setBackgroundColor(0xff090909);
        content.addView(table,new LinearLayout.LayoutParams(-1,-2));
        historyRow(table,HistoryRows.HEADER,true,true,"収益履歴の項目",null);
        for(HistoryRows.Row row:HistoryRows.build(summaries)){
            String[] cells=row.cells();
            if(row.month==null&&row.unknownMonths>0)cells[0]=row.label+"\n"+row.unknownNote();
            Task tap=row.month==null?null:()->showMonthDetails(row.month);
            historyRow(table,cells,false,row.strong,
                (row.month==null?row.label:row.month)+"収益"+row.unknownNote(),tap);
        }
    }
    private void showMonthDetails(String month) throws Exception {
        screen(month+" 収益");
        action("← 収支修正の履歴へ",this::showHistory);
        MonthSummary summary=model.summary(month);
        content.addView(text("Coupon："+netMoney(summary.couponNet)+
            "（損失 "+money(summary.couponLoss)+"）",18));
        content.addView(text("TikTok："+netMoney(summary.tiktokNet)+
            "（損失 "+money(summary.tiktokLoss)+"）",18));
        heading("Coupon　増やす");
        JSONArray couponRows=model.couponManual();
        boolean foundCoupon=false;
        for(int i=0;i<couponRows.length();i++){
            JSONObject row=couponRows.getJSONObject(i);
            if(!row.getString("date").startsWith(month))continue;
            foundCoupon=true;String id=row.getString("id");
            Button b=action(row.getString("date")+"   ＋"+money(row.getLong("amount"))+"  編集／削除",
                ()->showEditCouponManual(id,month));
            b.setGravity(Gravity.LEFT);
        }
        if(!foundCoupon)info("Couponの増やすはありません");
        heading("Coupon　減らす");
        if(!lossRows(month,"coupon"))info("Couponの減らすはありません");
        heading("TikTok　増やす");
        JSONArray rows=model.manual();
        boolean found=false;
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            if(!row.getString("date").startsWith(month))continue;
            found=true;String id=row.getString("id");
            Button b=action(row.getString("date")+"   ＋"+money(row.getLong("amount"))+"  編集／削除",
                ()->showEditManual(id,month));
            b.setGravity(Gravity.LEFT);
        }
        if(!found)info("TikTokの増やすはありません");
        heading("TikTok　減らす");
        if(!lossRows(month,"tiktok"))info("TikTokの減らすはありません");
    }
    private boolean lossRows(String month,String category) throws Exception {
        JSONArray losses=model.losses();
        boolean hasLoss=false;
        for(int i=0;i<losses.length();i++){
            JSONObject row=losses.getJSONObject(i);
            if(!category.equals(row.getString("category")))continue;
            if(!row.getString("date").startsWith(month))continue;
            hasLoss=true;String id=row.getString("id");
            Button b=action(row.getString("date")+"   −"+money(row.getLong("amount"))+"  編集／削除",
                ()->showEditLoss(id,month));
            b.setGravity(Gravity.LEFT);
        }
        return hasLoss;
    }
    private void showEditLoss(String id,String month) throws Exception {
        JSONObject entry=null;
        JSONArray rows=model.losses();
        for(int i=0;i<rows.length();i++)
            if(id.equals(rows.getJSONObject(i).optString("id")))entry=rows.getJSONObject(i);
        if(entry==null){showMonthDetails(month);return;}
        String category=entry.getString("category");
        EditText date=field(entry.getString("date"),false);
        EditText value=field(String.valueOf(entry.getLong("amount")),true);
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle(("coupon".equals(category)?"Coupon":"TikTok")+"の減らすを編集")
            .setView(form(new String[]{"日付（yyyy-MM-dd）","金額（円）"},new EditText[]{date,value}))
            .setNeutralButton("削除",(d,w)->{BundledFont.applyDialog(new AlertDialog.Builder(this)
                .setTitle("減らす記録を削除しますか？")
                .setMessage("この減らす記録だけを削除します。元の収益は変更しません。")
                .setNegativeButton("キャンセル",null)
                .setPositiveButton("削除",(x,y)->execute(()->{
                    model.deleteLoss(id);showMonthDetails(month);
                })).show());})
            .setNegativeButton("戻る",null)
            .setPositiveButton("変更を保存",(d,w)->execute(()->{
                model.updateLoss(id,date.getText().toString(),category,
                    RevenueManager.parseAmount(value.getText().toString(),true));
                showMonthDetails(month);
            })).show());
    }
    private void showEditCouponManual(String id,String month) throws Exception {
        JSONObject entry=null;
        JSONArray rows=model.couponManual();
        for(int i=0;i<rows.length();i++)
            if(id.equals(rows.getJSONObject(i).optString("id")))entry=rows.getJSONObject(i);
        if(entry==null){showMonthDetails(month);return;}
        EditText date=field(entry.getString("date"),false);
        EditText value=field(String.valueOf(entry.getLong("amount")),true);
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("Couponの増やすを編集")
            .setView(form(new String[]{"日付（yyyy-MM-dd）","金額（円）"},new EditText[]{date,value}))
            .setNeutralButton("削除",(d,w)->{BundledFont.applyDialog(new AlertDialog.Builder(this)
                .setTitle("Couponの増やすを削除しますか？")
                .setMessage("この増やす記録だけを削除します。台帳の取得分は変更しません。")
                .setNegativeButton("キャンセル",null)
                .setPositiveButton("削除",(x,y)->execute(()->{
                    model.deleteCouponManual(id);showMonthDetails(month);
                })).show());})
            .setNegativeButton("戻る",null)
            .setPositiveButton("変更を保存",(d,w)->execute(()->{
                model.updateCouponManual(id,date.getText().toString(),
                    RevenueManager.parseAmount(value.getText().toString(),true));
                showMonthDetails(month);
            })).show());
    }
    private void showEditManual(String id,String month) throws Exception {
        JSONObject entry=null;
        JSONArray rows=model.manual();
        for(int i=0;i<rows.length();i++)if(id.equals(rows.getJSONObject(i).optString("id")))entry=rows.getJSONObject(i);
        if(entry==null){showHistory();return;}
        EditText date=field(entry.getString("date"),false);
        EditText value=field(String.valueOf(entry.getLong("amount")),true);
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("TikTokの増やすを編集")
            .setView(form(new String[]{"日付（yyyy-MM-dd）","金額（円）"},new EditText[]{date,value}))
            .setNeutralButton("削除",(d,w)->{BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("増やす記録を削除しますか？")
                .setMessage("この増やす記録だけを削除します。")
                .setNegativeButton("キャンセル",null).setPositiveButton("削除",(x,y)->execute(()->{
                    model.deleteManual(id);showMonthDetails(month);
                })).show());})
            .setNegativeButton("戻る",null)
            .setPositiveButton("変更を保存",(d,w)->execute(()->{
                model.updateManual(id,date.getText().toString(),RevenueManager.parseAmount(value.getText().toString(),true));
                showMonthDetails(month);
            })).show());
    }

    // ---- Canonical store (code53 §3-4, §9) ----
    private void showCanonical() throws Exception {
        screen("正本（中央台帳）");
        action("← 収益管理へ戻る",this::showHome);
        info(ResultCache.statusText(this));
        info("収益の正本は中央台帳に置きます。表示は端末内の控えから描くため、オフラインでも見られます。変更は未送信として保持し、自動で再送します。");
        action(ResultToken.isSet(this)?"接続キーを変更する":"接続キーを入力する",this::showResultToken);
        action("正本を取得・未送信を再送する",()->{
            if(!ResultToken.isSet(this)){alert("接続キー未設定","先に接続キーを入力してください。");return;}
            if(status!=null)status.setText("同期中…");
            ResultCache.requestSync(this,(state,message)->runOnUiThread(()->execute(()->{
                showCanonical();
                alert("同期結果","ok".equals(state)?"正本と同期しました。"
                    :"unmigrated".equals(state)?"正本はまだ未移行です。「移行を確認する」から照合してください。"
                    :message.isEmpty()?"同期できませんでした。未送信の変更は保持しています。":message);
            })));
        });
        action("移行を確認する",this::checkMigration);
        heading("書き出し・読込");
        action("正本JSONをコピーする",()->{
            String json=CanonicalExport.encode(model.state(),System.currentTimeMillis());
            android.content.ClipboardManager clipboard=
                (android.content.ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("aruno-result-canonical",json));
            alert("コピー完了","正本JSONをコピーしました。鍵は含まれていません。");
        });
        action("正本JSONをファイルに保存する",()->{
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE,"aruno-result-canonical-"+today()+".json");
            startActivityForResult(intent,SAVE_CANONICAL);
        });
        action("正本JSONを読み込む",()->pick("application/json",OPEN_CANONICAL));
        info("旧バックアップ（aruno-result-backup v1）の復元は「バックアップ・復元」から行えます。復元内容は正本への置換として送信され、置換前の状態は世代履歴に残ります。");
    }
    private void showResultToken(){
        EditText key=new EditText(this);
        key.setSingleLine(true);
        key.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setTypeface(getResources().getFont(R.font.aru_widget_rounded));
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20),0,dp(20),0);form.addView(key);
        BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("正本の接続キー")
            .setMessage("中央台帳のresult専用キー（32文字以上）を入力します。鍵は端末内で暗号化して保存し、バックアップや書き出しには含めません。")
            .setView(form).setNegativeButton("戻る",null)
            .setNeutralButton("接続解除",(d,w)->execute(()->{
                ResultToken.set(this,"");showCanonical();
            }))
            .setPositiveButton("保存",(d,w)->execute(()->{
                String token=key.getText().toString().trim();
                if(token.isEmpty())throw new IllegalArgumentException("接続キーを入力してください");
                ResultToken.set(this,token);
                showCanonical();
            })).show());
    }
    /** Fetch server state without adopting it, then branch on migration. */
    private void checkMigration(){
        if(!ResultToken.isSet(this)){alert("接続キー未設定","先に接続キーを入力してください。");return;}
        new Thread(()->{
            try{
                ResultApi api=ResultApi.create(this);
                ResultSyncCore.Response response=api.getState();
                if(response.status!=200)throw new IllegalStateException(
                    response.status==401?"接続キーを確認してください":"正本を取得できませんでした（"+response.status+"）");
                JSONObject server=CanonicalState.normalize(
                    ResultSyncCore.stateBody(response.body));
                runOnUiThread(()->execute(()->{
                    JSONObject cache=ResultCache.ensure(this);
                    if(!CanonicalState.migrated(server)){
                        if(cache.optBoolean("localMigrated",false))
                            alert("移行状態が一致しません","端末は移行済みですが正本は未移行です。送信はしていません。");
                        else showReconciliation();
                    }else if(cache.optBoolean("localMigrated",false)){
                        ResultCache.requestSync(this,(state,message)->runOnUiThread(
                            ()->execute(this::showCanonical)));
                        alert("移行済み","正本は移行済みです。最新の正本を取得します。");
                    }else{
                        // Migrated elsewhere: warn before adopting over
                        // this device's unmigrated data (§4).
                        BundledFont.applyDialog(new AlertDialog.Builder(this)
                            .setTitle("正本は移行済みです")
                            .setMessage("この端末のデータは送信せず、正本を取り込みます。端末内の旧データは消えずに残りますが、表示は正本になります。必要な場合は先に「バックアップ・復元」から旧データを書き出してください。")
                            .setNegativeButton("やめる",null)
                            .setPositiveButton("正本を取り込む",(d,w)->execute(()->{
                                // Queued edits belong to the unmigrated
                                // copy; drop them so the promise above
                                // (nothing is sent) actually holds.
                                ResultCache.discardPending(this);
                                ResultCache.requestSync(this,(state,message)->runOnUiThread(
                                    ()->execute(()->{model=new RevenueManager(this);showHome();})));
                            })).show());
                    }
                }));
            }catch(Exception failure){
                runOnUiThread(()->alert("移行確認ができません",
                    failure.getMessage()==null?"通信を確認してください":failure.getMessage()));
            }
        }).start();
    }
    private void showReconciliation() throws Exception {
        screen("移行の照合");
        action("← 正本へ戻る",this::showCanonical);
        info("移行前（端末内）と移行後（正本）の月別収支です。全月一致した場合だけ確定できます。Coupon日別控えはそのまま残ります。");
        android.content.SharedPreferences p=RevenueStore.prefs(this);
        String nativeRaw=p.getString("nativeRevenueV1","");
        JSONObject nativeState=nativeRaw.isEmpty()?null:new JSONObject(nativeRaw);
        String archiveRaw=p.getString("couponRevenueMonthlyV1","");
        JSONObject archive=archiveRaw.isEmpty()?null:new JSONObject(archiveRaw);
        JSONObject cache=ResultCache.ensure(this);
        JSONObject current=ResultSyncCore.state(cache);
        // Reconciliation verifies the legacy conversion itself, so it
        // compares a fresh conversion. Edits made before migration live
        // only in the cache state; they ride along in the migrate
        // payload below and must not make every month "disagree".
        JSONObject converted=LegacyMigration.convert(nativeState,archive,
            p.getString("couponMonth",""),p.getLong("coupon",-1),
            p.getString("importMonth",""),p.getLong("tiktok",-1),
            p.getLong("goalCoupon",-1),p.getLong("goalTiktok",-1),model.month());
        int pending=ResultSyncCore.pending(cache).length();
        if(pending>0)info("未送信の変更が"+pending+"件あります。照合は移行前の旧データで行い、変更は移行と一緒に送信します。");
        String outOfRange=CanonicalState.firstOutOfRange(current);
        if(outOfRange!=null)info("2026-10より前のデータ（"+outOfRange+"）があるため移行できません。正本の対象は2026-10以降です。旧データはそのまま残ります。");
        // A canonical JSON imported before migration is not legacy data:
        // there is nothing to reconcile against, so show its summary and
        // let the user confirm migrating exactly that content.
        boolean imported=cache.optBoolean("canonicalImported",false);
        if(imported)info("読み込んだ正本JSONの内容を移行します。"+CanonicalExport.summary(current));
        List<LegacyMigration.Reconciliation> rows=imported
            ?new ArrayList<>()
            :LegacyMigration.reconcile(
                nativeState,archive,p.getString("couponMonth",""),p.getLong("coupon",-1),
                converted,model.month());
        boolean allAgree=true;
        for(LegacyMigration.Reconciliation row:rows){
            allAgree&=row.agree;
            info(row.month+(row.agree?"　一致":"　不一致")
                +"\n　移行前 Coupon "+netMoney(row.before.couponNet)
                +"／TikTok "+netMoney(row.before.tiktokNet)
                +"／合計 "+netMoney(row.before.totalNet)
                +"\n　移行後 Coupon "+netMoney(row.after.couponNet)
                +"／TikTok "+netMoney(row.after.tiktokNet)
                +"／合計 "+netMoney(row.after.totalNet));
        }
        if(!allAgree||outOfRange!=null){
            if(!allAgree)info("一致しない月があるため移行を確定できません。旧データはそのまま残ります。");
            return;
        }
        action(imported?"この内容で移行を確定する":"照合OK：移行を確定する",()->{
            JSONObject op=new JSONObject()
                .put("op_id",java.util.UUID.randomUUID().toString())
                .put("type","migrate").put("state",current);
            ResultCache.applyLocal(this,new JSONArray().put(op));
            ResultCache.requestSync(this,(state,message)->runOnUiThread(()->execute(()->{
                model=new RevenueManager(this);showHome();
                alert("移行結果","ok".equals(state)?"移行が完了しました。"
                    :message.isEmpty()?"送信できませんでした。未送信として保持し、自動で再送します。":message);
            })));
        });
    }
}
