package com.aruno.foolquest.widget.next;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.Map;

public final class SettingsActivity extends Activity {
    private DisplaySettings settings;
    private LinearLayout body;
    private android.widget.FrameLayout preview;
    private TextView warning,description,communication;
    private final Map<String,EditText> colors=new LinkedHashMap<>();
    private int widgetId=AppWidgetManager.INVALID_APPWIDGET_ID;
    private boolean colorValid=true;
    private boolean resumed=false;
    private int previewWidgetId=AppWidgetManager.INVALID_APPWIDGET_ID;
    private TextView saveState;
    private TextView midnightStatus;
    private final DayChangeObserver dayChanges=new DayChangeObserver(this,this::updatePreview);
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    @Override public void onCreate(Bundle b){
        super.onCreate(b); setResult(RESULT_CANCELED);
        widgetId=getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,AppWidgetManager.INVALID_APPWIDGET_ID);
        settings=DisplaySettings.load(RevenueStore.prefs(this)); build(); handleImport(getIntent());
        RevenueUpdate.start(this,()->runOnUiThread(this::updatePreview));
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handleImport(i);}
    @Override protected void onResume(){super.onResume();resumed=true;dayChanges.start();DailyTargetReceiver.schedule(this);updatePreview();}
    @Override protected void onPause(){dayChanges.stop();super.onPause();resumed=false;}
    private TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextColor(0xff171717);v.setTextSize(size);v.setPadding(0,dp(7),0,dp(7));BundledFont.apply(v);return v;}
    private Button button(String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);BundledFont.apply(b);b.setOnClickListener(v->action.run());body.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
    private android.widget.ArrayAdapter<String> spinnerAdapter(String[] items){
        return new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,items){
            @Override public View getView(int position,View convert,android.view.ViewGroup parent){View v=super.getView(position,convert,parent);BundledFont.apply((TextView)v);return v;}
            @Override public View getDropDownView(int position,View convert,android.view.ViewGroup parent){View v=super.getDropDownView(position,convert,parent);BundledFont.apply((TextView)v);return v;}
        };
    }
    private void build(){
        colors.clear();
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setFitsSystemWindows(true);
        root.setPadding(dp(18),dp(8),dp(18),dp(8));root.setBackgroundColor(0xfff6f5f2);setContentView(root);
        LinearLayout pinned=new LinearLayout(this);pinned.setOrientation(LinearLayout.VERTICAL);root.addView(pinned,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout header=new LinearLayout(this);header.setOrientation(LinearLayout.HORIZONTAL);pinned.addView(header);
        Button back=new Button(this);back.setText("←");back.setContentDescription("収益管理へ戻る");BundledFont.apply(back);back.setOnClickListener(v->finish());header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(44)));
        String version="";try{version=" / code "+getPackageManager().getPackageInfo(getPackageName(),0).versionCode;}catch(Exception ignored){}
        header.addView(text("表示設定"+version,16),new LinearLayout.LayoutParams(0,dp(44),1));
        Button saveButton=new Button(this);saveButton.setText("保存");BundledFont.apply(saveButton);saveButton.setOnClickListener(v->save());header.addView(saveButton,new LinearLayout.LayoutParams(dp(76),dp(44)));
        body=pinned;
        saveState=text("「保存」でホーム画面へ反映",10);saveState.setPadding(0,0,0,0);saveState.setSingleLine(true);body.addView(saveState);
        description=text("",10);description.setPadding(0,0,0,0);description.setSingleLine(true);body.addView(description);
        int[] ids=RevenueWidget.ids(this);
        if(previewWidgetId==AppWidgetManager.INVALID_APPWIDGET_ID)previewWidgetId=widgetId!=AppWidgetManager.INVALID_APPWIDGET_ID?widgetId:ids.length>0?ids[0]:AppWidgetManager.INVALID_APPWIDGET_ID;
        if(ids.length>1){
            android.widget.Spinner target=new android.widget.Spinner(this);
            String[] names=new String[ids.length];int selected=0;
            for(int i=0;i<ids.length;i++){names[i]="ホームのウィジェット "+(i+1);if(ids[i]==previewWidgetId)selected=i;}
            target.setAdapter(spinnerAdapter(names));
            target.setSelection(selected);body.addView(target);
            target.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
                public void onItemSelected(android.widget.AdapterView<?> parent,View v,int pos,long id){previewWidgetId=ids[pos];updatePreview();}
                public void onNothingSelected(android.widget.AdapterView<?> parent){}
            });
        }
        preview=new android.widget.FrameLayout(this);preview.setTag("settings-preview");
        body.addView(preview,new LinearLayout.LayoutParams(-1,dp(126)));
        // Replace preview children after layout; synchronous replacement can leave them unmeasured.
        preview.addOnLayoutChangeListener((v,a,b,c,d,e,f,g,h)->{if(c-a!=g-e)preview.post(this::updatePreview);});
        warning=text("",10);warning.setPadding(0,dp(2),0,dp(2));warning.setMaxLines(2);warning.setTextColor(0xff9b4100);body.addView(warning);
        ScrollView scroll=new ScrollView(this);scroll.setTag("settings-controls");scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(0,dp(8),0,dp(24));scroll.addView(body);
        // 5-2: name the two resets by what they keep. referenceLayout()
        // restores dimensions only; colors stay as the user set them.
        button("寸法だけ標準に戻す（色はそのまま）",()->{settings.referenceLayout();build();markDirty();});
        body.addView(text("標準値から、小さく／大きく調整できます。",12));
        if(widgetId==AppWidgetManager.INVALID_APPWIDGET_ID)button("ホーム画面に追加",()->{
            if(!validateColors())return;settings.save(RevenueStore.prefs(this));RevenueWidget.renderAll(this);CalendarWidget.renderAll(this);
            AppWidgetManager m=AppWidgetManager.getInstance(this);
            if(m.isRequestPinAppWidgetSupported())m.requestPinAppWidget(new ComponentName(this,RevenueWidget.class),null,null);
            else message("ホーム画面を長押しして「ウィジェット」から追加してください。");
        });
        body.addView(text("カレンダー上段の縦位置",18));
        body.addView(text("文字の見える上端・下端・中央を、枠の同じ位置に揃えます。初期値は中央です。",13));
        headerAlignment("年月", "calendar-header-month",settings.calendarHeaderMonthAlign,v->settings.calendarHeaderMonthAlign=v);
        headerAlignment("カテゴリー", "calendar-header-category",settings.calendarHeaderCategoryAlign,v->settings.calendarHeaderCategoryAlign=v);
        headerAlignment("金額", "calendar-header-amount",settings.calendarHeaderAmountAlign,v->settings.calendarHeaderAmountAlign=v);
        body.addView(text("カレンダーの日の合計額",18));
        body.addView(text("日ごとの合計額と月末予想の合計の文字の大きさです。セルの幅・高さに収まる上限は自動で効きます。",13));
        slider("日の合計額の大きさ（基準100%）",60,140,settings.dailyTotalScalePct,v->settings.dailyTotalScalePct=v);
        body.addView(text("日の合計額の太さ",13));
        android.widget.Spinner weight=new android.widget.Spinner(this);weight.setTag("daily-total-weight");
        weight.setAdapter(spinnerAdapter(new String[]{"太字","普通"}));
        weight.setSelection(settings.dailyTotalBold?0:1);body.addView(weight,new LinearLayout.LayoutParams(-1,-2));
        weight.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            private boolean selected=settings.dailyTotalBold;
            public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                boolean bold=position==0;
                if(bold!=selected){selected=bold;settings.dailyTotalBold=bold;markDirty();}
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });
        body.addView(text("色とレイアウト",18));
        button("黒背景／白背景を反転",()->{
            boolean dark=Color.red(settings.background)+Color.green(settings.background)+Color.blue(settings.background)<384;
            settings.background=dark?Color.WHITE:Color.BLACK;settings.text=dark?Color.BLACK:Color.WHITE;
            colors.get("text").setText(hex(settings.text));colors.get("background").setText(hex(settings.background));updatePreview();
        });
        colorPalette("text","文字色",settings.text);colorPalette("background","背景色",settings.background);
        slider("背景の濃さ（100%＝不透明）",0,100,settings.opacity,v->settings.opacity=v);
        slider("文字サイズ（基準32）",24,40,settings.font,v->settings.font=v);
        slider("左余白（基準17）",1,33,settings.left,v->settings.left=v);slider("右余白（標準6）",0,32,settings.right,v->settings.right=v);
        slider("上余白",0,24,settings.top,v->settings.top=v);slider("下余白",0,24,settings.bottom,v->settings.bottom=v);
        slider("ステータス行間（標準0）",0,10,settings.gap,v->settings.gap=v);slider("ゲージ太さ（標準20dp）",8,20,settings.gauge,v->settings.gauge=v);
        slider("文字とゲージの間隔（標準7）",0,8,settings.textGap,v->settings.textGap=v);
        body.addView(text("Total：今日までの目標位置 ▼",18));
        body.addView(text("月間目標を日割りした、今日までの累計目標の位置です。日本時間の0時に切り替わります。",13));
        colorPalette("targetMarker","▼の色",settings.targetMarkerColor);
        body.addView(text("10%ごとの縦線（幅2px・下端からの高さ）",13));
        android.widget.Spinner ticks=new android.widget.Spinner(this);ticks.setTag("gauge-tick-height");
        ticks.setAdapter(spinnerAdapter(
            new String[]{"1/5（初期値）","1/4","1/3"}));
        final int[] divisors={5,4,3};ticks.setSelection(settings.tickDivisor==4?1:settings.tickDivisor==3?2:0);
        body.addView(ticks,new LinearLayout.LayoutParams(-1,-2));
        ticks.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
                if(settings.tickDivisor!=divisors[position]){settings.tickDivisor=divisors[position];markDirty();updatePreview();}
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent){}
        });
        midnightStatus=text("",12);body.addView(midnightStatus);
        if(android.os.Build.VERSION.SDK_INT>=31)button("0時の更新を許可する",()->{
            try{startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));}
            catch(android.content.ActivityNotFoundException unavailable){message("端末の設定から、このアプリの「アラームとリマインダー」を許可してください。");}
        });
        button("設定を保存",this::save);
        android.widget.CheckBox pace=new android.widget.CheckBox(this);pace.setText("進歩カラー（THE FOOL QUESTと同じ）");BundledFont.apply(pace);pace.setChecked(settings.paceColors);body.addView(pace);
        pace.setOnCheckedChangeListener((v,checked)->{settings.paceColors=checked;markDirty();for(String key:new String[]{"total","tiktok","coupon"})colors.get(key).setEnabled(!checked);updatePreview();});
        colorPalette("total","Total 固定色（進歩カラーOFF時）",settings.total);colorPalette("tiktok","TikTok 固定色（進歩カラーOFF時）",settings.tiktok);colorPalette("coupon","Coupon 固定色（進歩カラーOFF時）",settings.coupon);
        for(String key:new String[]{"total","tiktok","coupon"})colors.get(key).setEnabled(!settings.paceColors);
        body.addView(text("日別進歩カラー・2周目カラー",18));
        body.addView(text("3周目（×3）以降はレインボーで表示します。",13));
        colorPalette("paceAchieved","今日までの目標達成：100%以上",settings.paceAchieved);
        colorPalette("paceBehind","今日までの目標未達：50%以上100%未満",settings.paceBehind);
        colorPalette("paceLow","今日までの目標不足：50%未満",settings.paceLow);
        colorPalette("secondLap","2周目：月間目標100%超",settings.secondLap);
        button("表示設定を初期化（色も含めて全て初期値に戻す）",()->BundledFont.applyDialog(new AlertDialog.Builder(this).setMessage("表示設定を初期値に戻します。収益データは保持します。保存でホーム画面へ反映します。")
            .setNegativeButton("キャンセル",null).setPositiveButton("初期化",(d,w)->{settings=new DisplaySettings();build();markDirty();}).show()));
        updatePreview();
    }
    private void headerAlignment(String label,String tag,int current,Change change){
        body.addView(text(label,13));
        android.widget.Spinner select=new android.widget.Spinner(this);select.setTag(tag);
        select.setAdapter(spinnerAdapter(new String[]{"上","下","中央"}));
        select.setSelection(current);body.addView(select,new LinearLayout.LayoutParams(-1,-2));
        select.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            private int selected=current;
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int position,long id){
                if(position!=selected){selected=position;change.set(position);markDirty();}
            }
            public void onNothingSelected(android.widget.AdapterView<?> p){}
        });
    }
    private void markDirty(){if(saveState!=null)saveState.setText("未保存の変更があります。上の「保存」で反映");}
    private interface Change{void set(int value);}
    private void slider(String label,int min,int max,int current,Change change){
        TextView title=text(label+"："+current,13);body.addView(title);
        // Keep an existing out-of-range preference until the user explicitly adjusts it.
        int actualMin=Math.min(min,current),actualMax=Math.max(max,current);
        SeekBar bar=new SeekBar(this);bar.setMax(actualMax-actualMin);bar.setProgress(current-actualMin);body.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean user){int n=v+actualMin;title.setText(label+"："+n);change.set(n);if(user)markDirty();updatePreview();}
            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });
    }
    private static String hex(int c){return String.format(java.util.Locale.US,"#%06X",c&0xffffff);}
    private void color(String key,String title,int value){
        body.addView(text(title+"（#RRGGBB）",13));EditText input=new EditText(this);input.setSingleLine(true);input.setText(hex(value));BundledFont.apply(input);colors.put(key,input);body.addView(input);
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){markDirty();validateColors();updatePreview();}public void afterTextChanged(Editable e){}
        });
    }
    private void colorPalette(String key,String title,int value) {
        color(key,title,value);
        button("● "+title+"：色見本から選ぶ",()->openColorPalette(key,title));
    }
    private void openColorPalette(String key,String title) {
        final int[] samples={GaugePalette.FIRST_GREEN,0xff31d158,GaugePalette.SECOND_LIME,0xffbaff00,
            0xff39ff6a,0xff87ff17,0xffffd43b,0xffff9c24,
            0xffff4545,0xffff78ad,0xff3dbdff,0xff9570ff,
            0xffffffff,0xff147a39,0xff75ffcc,0xffa0a0a0};
        LinearLayout grid=new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(10),dp(12),dp(10),dp(12));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(grid)
            .setNegativeButton("キャンセル",null).create();
        for(int row=0;row<samples.length/4;row++){
            LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.HORIZONTAL);
            for(int col=0;col<4;col++){
                final int sample=samples[row*4+col];
                Button swatch=new Button(this);
                swatch.setAllCaps(false);
                swatch.setText(hex(sample).equalsIgnoreCase(colors.get(key).getText().toString())?"✓":"");
                swatch.setTextColor(Color.BLACK);
                swatch.setContentDescription("色 "+hex(sample)+" を選択");
                swatch.setBackgroundColor(sample);
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,dp(52),1f);
                params.setMargins(dp(3),dp(3),dp(3),dp(3));
                line.addView(swatch,params);
                swatch.setOnClickListener(v->{colors.get(key).setText(hex(sample));dialog.dismiss();});
            }
            grid.addView(line,new LinearLayout.LayoutParams(-1,-2));
        }
        dialog.show();BundledFont.applyDialog(dialog);
    }
    private boolean validateColors(){
        colorValid=true;
        for(Map.Entry<String,EditText> entry:colors.entrySet()){
            String raw=entry.getValue().getText().toString().trim();
            if(!raw.matches("#[a-fA-F0-9]{6}")){entry.getValue().setError("#と6桁の色コード");colorValid=false;continue;}
            int v=Color.parseColor(raw);switch(entry.getKey()){
                case "text":settings.text=v;break;case "background":settings.background=v;break;
                case "total":settings.total=v;break;case "tiktok":settings.tiktok=v;break;case "coupon":settings.coupon=v;break;
                case "paceAchieved":settings.paceAchieved=v;break;
                case "paceBehind":settings.paceBehind=v;break;
                case "paceLow":settings.paceLow=v;break;
                case "secondLap":settings.secondLap=v;break;
                case "targetMarker":settings.targetMarkerColor=v;break;
            }
        }
        return colorValid;
    }
    private void updatePreview(){
        if(preview==null||isFinishing()||isDestroyed())return;
        if(midnightStatus!=null)midnightStatus.setText(DailyTargetReceiver.exactAllowed(this)?
            "0時の更新：許可済み（端末の省電力制御で遅れる場合があります）":
            "0時の更新：許可すると日付の切り替えに合わせて更新します。未許可では更新が遅れる場合があります。");
        float density=getResources().getDisplayMetrics().density;
        int available=preview.getWidth()>0?Math.round(preview.getWidth()/density):340;
        int w=available,h=196;
        boolean actual=previewWidgetId!=AppWidgetManager.INVALID_APPWIDGET_ID;
        if(actual){
            Bundle options=AppWidgetManager.getInstance(this).getAppWidgetOptions(previewWidgetId);
            int[] size=RevenueWidget.previewSize(this,options);w=size[0];h=size[1];
        }
        int maxPreview=Math.max(72,Math.min(180,Math.round(getResources().getDisplayMetrics().heightPixels/density*.25f)));
        float scale=Math.min(1f,Math.min((float)available/w,(float)maxPreview/h));
        android.view.ViewGroup.LayoutParams params=preview.getLayoutParams();
        int previewHeight=Math.round(dp(h)*scale);
        if(params.height!=previewHeight){params.height=previewHeight;preview.setLayoutParams(params);}
        RevenueStore.Data d=RevenueStore.read(this);
        NativeWidgetViews.Result r=NativeWidgetViews.create(this,d,settings,w,h);
        View child=r.views.apply(this,preview);
        child.setPivotX(0);child.setPivotY(0);child.setScaleX(scale);child.setScaleY(scale);child.setTranslationX(dp((available-w*scale)/2f));
        preview.removeAllViews();preview.addView(child,new android.widget.FrameLayout.LayoutParams(dp(w),dp(h)));
        preview.setContentDescription(WidgetRenderer.description(d));
        description.setText((actual?"ホームの枠 ":"見本の枠 ")+w+" × "+h+"dp・全ウィジェット共通");
        String status=!colorValid?"色コードを確認してください。":String.format(java.util.Locale.JAPAN,
            "実際の表示：文字 %.1fdp／行間 %.1fdp／ゲージ %ddp／文字とゲージ %.1fdp。",r.font,r.gap,r.gauge,r.textGap);
        if(r.adjusted)status+=" 枠に収まるよう縮小しています。さらに大きくする場合はホームでウィジェットの幅・高さを広げてください。";
        if(settings.text==settings.background&&settings.opacity==100)status+=" 文字と背景が同じ色です。";
        warning.setText(status);
        if(communication!=null){
            android.content.SharedPreferences p=RevenueStore.prefs(this);
            String last=p.getString("lastFailureCode","");
            communication.setText("通信状態："+(d.loading?"更新中":!d.error.isEmpty()?RevenueFailure.label(d.errorCode):d.couponAt>0?"正常取得":"初回取得待ち")
                +(last.isEmpty()?"":"\n直近の失敗："+RevenueFailure.label(last)+"（"+RevenueMath.date("MM/dd HH:mm",p.getLong("lastFailureAt",0))+"）"));
        }
    }
    private void save(){
        if(!validateColors()){updatePreview();return;}
        settings.save(RevenueStore.prefs(this));RevenueWidget.renderAll(this);CalendarWidget.renderAll(this);
        if(widgetId!=AppWidgetManager.INVALID_APPWIDGET_ID){setResult(RESULT_OK,new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,widgetId));finish();}
        else {saveState.setText("保存済み・ホームの "+RevenueWidget.ids(this).length+" 個へ再描画を送信しました。");message("設定を保存し、ホーム画面へ再描画を送信しました。");}
    }
    private void message(String s){BundledFont.applyDialog(new AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK",null).show());}
    private void handleImport(Intent i){
        if(Intent.ACTION_VIEW.equals(i.getAction())&&i.getData()!=null)receive(i.getData().toString());
        else if(Intent.ACTION_SEND.equals(i.getAction()))receive(i.getStringExtra(Intent.EXTRA_TEXT));
    }
    private void receive(String raw){
        try{
            if(raw==null||raw.length()>4096)throw new IllegalArgumentException("連携データの長さが不正です");
            RevenueStore.Import data=RevenueStore.Import.parse(Uri.parse(raw));
            RevenueStore.Import.checkAvailable(this);
            BundledFont.applyDialog(new AlertDialog.Builder(this).setTitle("サイトの表示値を受け取る")
                .setMessage(data.month+"\nTikTok "+RevenueMath.money(data.tiktok)+"\n目標 Total "+RevenueMath.money(data.goalTotal)+"\nTikTok "+RevenueMath.money(data.goalTiktok)+"\nCoupon "+RevenueMath.money(data.goalCoupon)+"\n\nサイトの表示と一致していることを確認してください。")
                .setNegativeButton("キャンセル",null).setPositiveButton("受け取る",(dialog,which)->{
                    try{data.save(this);RevenueWidget.renderAll(this);updatePreview();RevenueUpdate.start(this,()->runOnUiThread(this::updatePreview));}
                    catch(Exception e){message(e.getMessage());}
                }).show());
        }catch(Exception e){message(e.getMessage()==null?"連携データを確認してください。":e.getMessage());}
    }
}

