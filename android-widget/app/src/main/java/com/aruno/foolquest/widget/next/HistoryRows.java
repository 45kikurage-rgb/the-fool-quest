package com.aruno.foolquest.widget.next;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * History table rows (code53 §7). Every row — all-period, year, month —
 * is built by the one row() function below, and the column order
 * (label, total, Coupon, TikTok) exists only there. Aggregation is over
 * named MonthSummary fields; there is no index convention to invert.
 * Year/all-period totals sum the known months and count the unknown
 * ones for the note (§12-3 A案); a category with no known month is
 * UNKNOWN, never a fabricated zero.
 */
final class HistoryRows {
    static final String[] HEADER = {"", "合計", "Coupon", "TikTok"};

    static final class Row {
        final String label;
        final long total, coupon, tiktok;      // UNKNOWN when not known
        final int unknownMonths;               // months with either side unknown
        final String month;                    // non-null for month rows
        final boolean strong;
        Row(String label, long total, long coupon, long tiktok,
            int unknownMonths, String month, boolean strong) {
            this.label = label; this.total = total; this.coupon = coupon;
            this.tiktok = tiktok; this.unknownMonths = unknownMonths;
            this.month = month; this.strong = strong;
        }
        /** The four display cells, in the one column order. */
        String[] cells() {
            return new String[]{label, amount(total), amount(coupon), amount(tiktok)};
        }
        String unknownNote() {
            return unknownMonths > 0 ? "（未知" + unknownMonths + "ヶ月）" : "";
        }
    }

    private HistoryRows() {}

    static String amount(long yen) {
        return yen == RevenueMath.UNKNOWN ? "—"
            : (yen < 0 ? "−" : "") + String.format(Locale.JAPAN, "%,d", Math.abs(yen));
    }

    /** The single row constructor: column order lives here and nowhere else. */
    static Row row(String label, long totalNet, long couponNet, long tiktokNet,
                   int unknownMonths, String month, boolean strong) {
        return new Row(label, totalNet, couponNet, tiktokNet, unknownMonths, month, strong);
    }

    private static final class Aggregate {
        long couponSum, tiktokSum;
        boolean couponAny, tiktokAny;
        int unknownMonths;
        void add(MonthSummary s) {
            if (s.couponNet != RevenueMath.UNKNOWN) {
                couponSum = addNet(couponSum, s.couponNet); couponAny = true;
            }
            if (s.tiktokNet != RevenueMath.UNKNOWN) {
                tiktokSum = addNet(tiktokSum, s.tiktokNet); tiktokAny = true;
            }
            if (!s.totalKnown()) unknownMonths++;
        }
        Row toRow(String label, boolean strong) {
            long coupon = couponAny ? couponSum : RevenueMath.UNKNOWN;
            long tiktok = tiktokAny ? tiktokSum : RevenueMath.UNKNOWN;
            long total = couponAny || tiktokAny
                ? addNet(couponAny ? couponSum : 0, tiktokAny ? tiktokSum : 0)
                : RevenueMath.UNKNOWN;
            return row(label, total, coupon, tiktok, unknownMonths, null, strong);
        }
    }

    private static long addNet(long a, long b) {
        long combined = a + b;
        return combined > RevenueMath.MAX_YEN || combined < -RevenueMath.MAX_YEN
            ? RevenueMath.UNKNOWN : combined;
    }

    /**
     * Rows for the whole table: all-period first, then each year followed
     * by its months. Input summaries are newest month first.
     */
    static List<Row> build(List<MonthSummary> summaries) {
        List<Row> rows = new ArrayList<>();
        Aggregate all = new Aggregate();
        Map<String, Aggregate> years = new LinkedHashMap<>();
        Map<String, List<MonthSummary>> byYear = new LinkedHashMap<>();
        for (MonthSummary s : summaries) {
            all.add(s);
            String year = s.month.substring(0, 4);
            Aggregate aggregate = years.get(year);
            if (aggregate == null) { aggregate = new Aggregate(); years.put(year, aggregate); }
            aggregate.add(s);
            List<MonthSummary> list = byYear.get(year);
            if (list == null) { list = new ArrayList<>(); byYear.put(year, list); }
            list.add(s);
        }
        rows.add(all.toRow("全期間", true));
        for (Map.Entry<String, Aggregate> year : years.entrySet()) {
            rows.add(year.getValue().toRow(year.getKey() + "年", true));
            for (MonthSummary s : byYear.get(year.getKey())) {
                String label = Integer.parseInt(s.month.substring(5)) + "月";
                rows.add(row(label, s.totalNet, s.couponNet, s.tiktokNet,
                    s.totalKnown() ? 0 : 1, s.month, false));
            }
        }
        return rows;
    }
}
