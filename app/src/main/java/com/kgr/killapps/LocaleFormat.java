package com.kgr.killapps;

import android.content.Context;

import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Locale-aware number, byte, duration, and date formatting.
 * Ensures Bengali UI displays Bengali digits (০-৯) consistently everywhere.
 */
public final class LocaleFormat {
    private static final char[] BN_DIGITS = {'০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯'};

    private LocaleFormat() {}

    public static Locale currentLocale(Context ctx) {
        try {
            if (ctx != null) {
                Locale l = ctx.getResources().getConfiguration().getLocales().get(0);
                if (l != null) return l;
            }
        } catch (Exception ignored) {}
        return Locale.getDefault();
    }

    public static boolean isBengali(Context ctx) {
        return "bn".equalsIgnoreCase(currentLocale(ctx).getLanguage());
    }

    public static String localizeDigits(String s, Locale locale) {
        if (s == null || locale == null || !"bn".equalsIgnoreCase(locale.getLanguage())) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') sb.append(BN_DIGITS[c - '0']);
            else sb.append(c);
        }
        return sb.toString();
    }

    public static String integer(Context ctx, long value) {
        Locale loc = currentLocale(ctx);
        NumberFormat nf = NumberFormat.getIntegerInstance(loc);
        nf.setGroupingUsed(false);
        return localizeDigits(nf.format(value), loc);
    }

    public static String decimal1(Context ctx, double value) {
        Locale loc = currentLocale(ctx);
        String raw = String.format(Locale.US, "%.1f", value);
        return localizeDigits(raw, loc);
    }

    public static String bytes(Context ctx, long bytes) {
        Locale loc = currentLocale(ctx);
        int[] unitRes = {R.string.unit_b, R.string.unit_kb, R.string.unit_mb, R.string.unit_gb, R.string.unit_tb};
        if (bytes <= 0) {
            return localizeDigits("0", loc) + " " + ctx.getString(unitRes[0]);
        }
        double v = bytes;
        int i = 0;
        while (v >= 1000.0 && i < unitRes.length - 1) {
            v /= 1000.0;
            i++;
        }
        String num = v >= 100.0
                ? String.valueOf(Math.round(v))
                : String.format(Locale.US, "%.1f", Math.round(v * 10.0) / 10.0);
        return localizeDigits(num, loc) + " " + ctx.getString(unitRes[i]);
    }

    public static String dayHeader(Context ctx, long timestampMs, long nowMs) {
        Locale loc = currentLocale(ctx);
        Calendar target = Calendar.getInstance();
        target.setTimeInMillis(timestampMs);
        Calendar today = Calendar.getInstance();
        today.setTimeInMillis(nowMs);

        if (sameDay(target, today)) return ctx.getString(R.string.day_today);
        Calendar yesterday = Calendar.getInstance();
        yesterday.setTimeInMillis(nowMs);
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(target, yesterday)) return ctx.getString(R.string.day_yesterday);

        DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM, loc);
        return localizeDigits(df.format(new Date(timestampMs)), loc);
    }

    public static String timeShort(Context ctx, long timestampMs) {
        Locale loc = currentLocale(ctx);
        DateFormat tf = DateFormat.getTimeInstance(DateFormat.SHORT, loc);
        String out = localizeDigits(tf.format(new Date(timestampMs)), loc);
        if ("bn".equalsIgnoreCase(loc.getLanguage())) {
            out = out.replace("AM", "সকাল").replace("PM", "বিকাল/রাত");
            // Keep accurate Bengali period: morning/afternoon/evening/night
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(timestampMs);
            int h = cal.get(Calendar.HOUR_OF_DAY);
            String period = h < 5 ? "রাত" : h < 12 ? "সকাল" : h < 16 ? "দুপুর" : h < 19 ? "বিকাল" : "রাত";
            int h12 = h % 12;
            if (h12 == 0) h12 = 12;
            int min = cal.get(Calendar.MINUTE);
            String raw = String.format(Locale.US, "%s %d:%02d", period, h12, min);
            return localizeDigits(raw, loc);
        }
        return out;
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
