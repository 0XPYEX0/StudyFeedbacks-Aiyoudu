package me.xpyex.software.feedback.util;

import java.text.SimpleDateFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.WeakHashMap;

public class TimeUtil {
    public static final String dateFormat = "yyyy-MM-dd";
    public static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final WeakHashMap<String, SimpleDateFormat> formats = new WeakHashMap<>();

    public static Exception sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return e;
        }
        return null;
    }

    public static String parseDate(Date date, String pattern) {
        SimpleDateFormat format = formats.get(pattern);
        if (format == null) {
            format = new SimpleDateFormat(pattern);
            formats.put(pattern, format);
        }
        return format.format(date);
    }

    /**
     * 上周一（yyyy-MM-dd）
     */
    public static String lastWeekStartIso() {
        return LocalDate.now().minusWeeks(1).with(DayOfWeek.MONDAY).format(ISO);
    }

    /**
     * 上周日（yyyy-MM-dd）
     */
    public static String lastWeekEndIso() {
        return LocalDate.now().minusWeeks(1).with(DayOfWeek.SUNDAY).format(ISO);
    }

    /**
     * 解析 yyyy-MM-dd 日期；为空或格式非法返回 null
     */
    public static LocalDate parseIso(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return LocalDate.parse(text.trim(), ISO);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    public static String toIso(LocalDate date) {
        return ISO.format(date);
    }
}
