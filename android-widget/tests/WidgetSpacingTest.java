import com.aruno.foolquest.widget.next.WidgetSpacing;
public class WidgetSpacingTest {
    static void ok(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] a){
        // Item 4-2: budgets are the real setting ranges, not the inflated
        // values this test used before (font 64, margins 128, gap 96).
        // Settings sliders: font 24-40, margins 0-24, gap 0-10,
        // textGap 0-8, gauge 8-20.
        WidgetSpacing normal=new WidgetSpacing(584,20,24,10,7,32,20,0);
        ok(normal.gap==10&&normal.textGap==7&&normal.top==20&&normal.gauge==20&&!normal.adjusted);
        WidgetSpacing max=new WidgetSpacing(84,24,24,10,8,40,20,13);
        ok(max.adjusted&&max.font>0&&max.gauge>0);
        for(int h:new int[]{49,84,110,180,284,584})for(int gap:new int[]{0,5,10}){
            WidgetSpacing s=new WidgetSpacing(h,24,24,gap,8,40,20,13);
            float used=s.top+s.bottom+2*s.gap+3*(s.textGap+1.3f*s.font+s.gauge+4)+13;
            ok(used<=h+1.6f);ok(s.gap>=0&&s.font>=1&&s.gauge<=48);
        }
        System.out.println("PASS expanded spacing, exact gaps and small-host fit");
    }
}
