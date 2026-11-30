package com.aruno.foolquest.widget.next;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;

public class VatonRevenueCsvTest {
    private static final String HEADER="日付,種別,ブランド名,商品名,交換ポイント,円換算額,チャージポイント\n";
    private static int checks;

    private static void check(boolean condition,String description){
        checks++;
        if(!condition)throw new AssertionError(description);
    }

    private static void reject(String text){
        reject(text.getBytes(StandardCharsets.UTF_8));
    }

    private static void reject(byte[] bytes){
        boolean rejected=false;
        try{VatonRevenueCsv.parseCsv(bytes);}
        catch(IllegalArgumentException expected){rejected=true;}
        check(rejected,"invalid import was accepted");
    }

    public static void main(String[] args) throws Exception {
        String fixture=HEADER+"2026/11/01,チャージ,,,0,0,100\n"
            +"2026/11/01,チャージ,,,0,0,200\n"
            +"2026/11/02,交換,例,\"商品, サンプル\",-5000,5000,0\n";
        VatonRevenueCsv.CsvResult utf=VatonRevenueCsv.parseCsv(
            ("\uFEFF注意書き\r\n"+fixture.replace("\n","\r\n")).getBytes(StandardCharsets.UTF_8));
        check(utf.datesComplete&&utf.datesMonth.equals("2026-11")&&utf.count==3,"dated BOM CSV");
        check(utf.total==300&&utf.days.get("2026-11-01")==300&&utf.days.get("2026-11-02")==0
            &&!utf.days.containsKey("2026-11-03"),"charge rows, exchange-only zero, missing day");
        long now=Instant.parse("2026-11-04T12:30:00Z").toEpochMilli();
        long downloaded=Instant.parse("2026-11-02T14:00:00Z").toEpochMilli();
        check("2026-11-02".equals(VatonRevenueCsv.suggestAcquiredDate(utf,downloaded,now)),
            "local download timestamp can supply the JST acquisition date");
        long previous=Instant.parse("2026-11-01T14:59:59Z").toEpochMilli();
        check(VatonRevenueCsv.suggestAcquiredDate(utf,previous,now).isEmpty(),
            "timestamp before the last transaction is ignored");
        check(VatonRevenueCsv.suggestAcquiredDate(utf,0,now).isEmpty()
            &&VatonRevenueCsv.suggestAcquiredDate(utf,now+1,now).isEmpty(),
            "missing and future timestamps are ignored");
        VatonRevenueCsv.CsvResult sjis=VatonRevenueCsv.parseCsv(fixture.getBytes(Charset.forName("MS932")));
        check(sjis.days.equals(utf.days)&&sjis.total==utf.total,"MS932 equivalence");
        VatonRevenueCsv.CsvResult legacy=VatonRevenueCsv.parseCsv("ID,チャージポイント\nA,\"1,000\"\nB,-200\n");
        check(!legacy.datesComplete&&legacy.total==1200,"legacy undated month-only behavior");
        // Item 2-7 premise, stated as a test: charge points are never
        // negative in the vaton export, so a dated CSV rejects a negative
        // charge point outright, while the legacy undated format above sums
        // the same -200 by absolute value.
        reject(HEADER+"2026/11/01,チャージ,,,0,0,-200\n");
        for(String amount:new String[]{"broken","","-1","1.5","1\"0\"","\"1,23\"","9007199254740992"}){
            reject(HEADER+"2026/11/01,チャージ,,,0,0,"+amount+"\n");
        }
        reject(fixture+"2026/11/03,チャージ,,,0,0\n");
        reject(fixture+"2026/11/03,交換,,,0,0,100\n");
        reject(fixture+"2026/11/32,チャージ,,,0,0,100\n");
        reject(fixture+"2026/11/03 bad,チャージ,,,0,0,100\n");
        reject(fixture+"2026/12/01,チャージ,,,0,0,100\n");
        reject(HEADER);
        reject("種別,チャージポイント\nチャージ,200\n");
        reject(new byte[]{(byte)0xef,(byte)0xbb,(byte)0xbf,(byte)0xff});
        if(args.length==1){
            VatonRevenueCsv.CsvResult original=VatonRevenueCsv.parseCsv(Files.readAllBytes(Paths.get(args[0])));
            check(original.datesComplete&&original.count==26&&original.total==2200,"original file aggregate");
            check(original.days.size()==4&&original.days.get("2026-11-01")==200
                &&original.days.get("2026-11-02")==300&&original.days.get("2026-11-03")==1700
                &&original.days.get("2026-11-04")==0,"original file daily amounts");
        }
        System.out.println("PASS "+checks+" Vaton CSV checks");
    }
}
