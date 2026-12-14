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
    private static final int OPEN_CSV=1, OPEN_MIGRATION=2, SAVE_BACKUP=3;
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
        long tiktok=model.tiktok(month),coupon=model.coupon(month);
        long tLoss=model.lossTotal(month,"tiktok"),cLoss=model.lossTotal(month,"coupon");
        long tNet=model.netTikTok(month),cNet=model.netCoupon(month);
        long total=RevenueMath.netTotal(tNet,cNet);
        long tg=model.goal("tiktok"),cg=model.goal("coupon");
        long now=System.currentTimeMillis();
        long cTarget=RevenueMath.targetThroughToday(month,cg,now);
        long tTarget=RevenueMath.targetThroughToday(month,tg,now);
        heading(month+" 収益");
        content.addView(text("Total   "+netMoney(total)+" / "+money(tg+cg),19));
        long gross=(tiktok<0||coupon<0)?-1:tiktok+coupon;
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
        int excludedLosses=RevenueManager.lossExcludedCount(model.losses());
        if(excludedLosses>0)info("読み取れなかった損失データが"+excludedLosses+"件あります。表示から除外しています。");
        int excludedCouponManual=RevenueManager.couponManualExcludedCount(model.couponManual());
        if(excludedCouponManual>0)info("読み取れなかったクーポン収益の手動追加データが"+excludedCouponManual+"件あります。表示から除外しています。");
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
            if(request==SAVE_BACKUP) {
                try(OutputStream stream=getContentResolver().openOutputStream(uri)) {
                    if(stream==null)throw new IllegalArgumentException("出力先が開けません");
                    stream.write(model.backup().getBytes(StandardCharsets.UTF_8));
                }
                alert("バックアップ完了","ファイルを保存しました。既存サイトの記録は変更していません。");
            }else {
                byte[] input=readLimited(uri,request==OPEN_CSV?4_000_000:2_000_000);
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
        cell.setSingleLine(true);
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
        // Present all known source months, including Coupon-only archived months.
        List<String> months=new ArrayList<>();
        for(Iterator<String> it=model.months().keys();it.hasNext();)months.add(it.next());
        for(String m:model.archivedCouponMonths())if(!months.contains(m))months.add(m);
        JSONArray lossRows=model.losses();
        for(int i=0;i<lossRows.length();i++){
            String m=lossRows.getJSONObject(i).getString("date").substring(0,7);
            if(!months.contains(m))months.add(m);
        }
        JSONArray couponManualRows=model.couponManual();
        for(int i=0;i<couponManualRows.length();i++){
            String m=couponManualRows.getJSONObject(i).getString("date").substring(0,7);
            if(!months.contains(m))months.add(m);
        }
        if(!months.contains(model.month()))months.add(model.month());
        Collections.sort(months,Collections.reverseOrder());
        long allTikTok=0,allCoupon=0;
        java.util.Map<String,long[]> years=new java.util.LinkedHashMap<>();
        java.util.Map<String,long[]> monthValues=new java.util.LinkedHashMap<>();
        // Aggregate the manual and loss rows once, not once per month (2-3).
        java.util.Map<String,Long> manualTotals=model.manualTotals();
        java.util.Map<String,long[]> lossTotals=model.lossTotalsByMonth();
        for(String month:months){
            long csv=model.csvBase(month);
            long gross=csv<0?-1:RevenueManager.plus(csv,manualTotals.getOrDefault(month,0L));
            long[] monthLosses=lossTotals.get(month);
            long t=RevenueMath.net(gross,monthLosses==null?0:monthLosses[0]);
            long c=RevenueMath.net(model.coupon(month),monthLosses==null?0:monthLosses[1]);
            monthValues.put(month,new long[]{t,c});
            String year=month.substring(0,4);
            long[] totals=years.get(year);
            if(totals==null){totals=new long[2];years.put(year,totals);}
            if(t!=RevenueMath.UNKNOWN){totals[0]=RevenueMath.netTotal(totals[0],t);allTikTok=RevenueMath.netTotal(allTikTok,t);}
            if(c!=RevenueMath.UNKNOWN){totals[1]=RevenueMath.netTotal(totals[1],c);allCoupon=RevenueMath.netTotal(allCoupon,c);}
        }
        // The entire table uses the same four columns and narrow borders as the former site.
        LinearLayout table=new LinearLayout(this);
        table.setOrientation(LinearLayout.VERTICAL);
        table.setBackgroundColor(0xff090909);
        content.addView(table,new LinearLayout.LayoutParams(-1,-2));
        historyRow(table,new String[]{"","合計","Coupon","TikTok"},true,true,"収益履歴の項目",null);
        historyRow(table,new String[]{"全期間",tableAmount(RevenueMath.netTotal(allTikTok,allCoupon)),tableAmount(allCoupon),tableAmount(allTikTok)},
            false,true,"全期間収益",null);
        for(java.util.Map.Entry<String,long[]> year:years.entrySet()) {
            String y=year.getKey();long[] values=year.getValue();
            historyRow(table,new String[]{y+"年",tableAmount(RevenueMath.netTotal(values[0],values[1])),
                tableAmount(values[0]),tableAmount(values[1])},false,true,y+"年収益",null);
            for(String m:months){
                if(!m.startsWith(y+"-"))continue;
                long[] numbers=monthValues.get(m);
                long total=RevenueMath.netTotal(numbers[0],numbers[1]);
                if(total==RevenueMath.UNKNOWN)
                    total=numbers[0]!=RevenueMath.UNKNOWN?numbers[0]:numbers[1];
                String label=String.valueOf(Integer.parseInt(m.substring(5)))+"月";
                historyRow(table,new String[]{label,tableAmount(total),tableAmount(numbers[1]),tableAmount(numbers[0])},
                    false,false,m+"収益",()->showMonthDetails(m));
            }
        }
    }
    private void showMonthDetails(String month) throws Exception {
        screen(month+" 収益");
        action("← 収支修正の履歴へ",this::showHistory);
        content.addView(text("Coupon："+netMoney(model.netCoupon(month))+
            "（損失 "+money(model.lossTotal(month,"coupon"))+"）",18));
        content.addView(text("TikTok："+netMoney(model.netTikTok(month))+
            "（損失 "+money(model.lossTotal(month,"tiktok"))+"）",18));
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
}
