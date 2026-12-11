package com.sobep.util;

import java.util.Calendar;
import java.util.Locale;

/** Các hàm xử lý ngày tháng dùng chung. */
public final class DateUtils {

    private DateUtils() {
    }

    /** Thứ Hai của tuần cách tuần này weekOffset tuần (0 = tuần này), giờ 00:00. */
    public static Calendar getMondayOfWeek(int weekOffset) {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        int daysSinceMonday = (calendar.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7;
        calendar.add(Calendar.DAY_OF_MONTH, -daysSinceMonday + weekOffset * 7);
        return calendar;
    }

    /** Khoảng ngày của tuần, vd "6/10 – 12/10/2026". */
    public static String formatWeekRange(Calendar monday) {
        Calendar sunday = (Calendar) monday.clone();
        sunday.add(Calendar.DAY_OF_MONTH, 6);
        return formatDayMonth(monday) + " – " + formatDayMonth(sunday) + "/" + sunday.get(Calendar.YEAR);
    }

    public static int getWeekNumber(Calendar monday) {
        Calendar calendar = (Calendar) monday.clone();
        calendar.setFirstDayOfWeek(Calendar.MONDAY);
        calendar.setMinimalDaysInFirstWeek(4);
        return calendar.get(Calendar.WEEK_OF_YEAR);
    }

    /** Ngày dạng "yyyy-MM-dd" để lưu vào meal_plans.date (so sánh chuỗi cũng đúng thứ tự). */
    public static String toDateKey(Calendar calendar) {
        return String.format(Locale.US, "%04d-%02d-%02d",
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.MONTH) + 1,
                calendar.get(Calendar.DAY_OF_MONTH));
    }

    /** Ngược lại với toDateKey: "2026-10-21" → Calendar (00:00 ngày đó). */
    public static Calendar fromDateKey(String dateKey) {
        String[] parts = dateKey.split("-");
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) - 1, Integer.parseInt(parts[2]));
        return calendar;
    }

    /** Cộng thêm số ngày vào ngày dạng "yyyy-MM-dd", vd ("2026-10-26", 6) → "2026-11-01". */
    public static String addDays(String dateKey, int days) {
        Calendar calendar = fromDateKey(dateKey);
        calendar.add(Calendar.DAY_OF_MONTH, days);
        return toDateKey(calendar);
    }

    public static int dayIndex(Calendar calendar) {
        return (calendar.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7;
    }

    public static String todayKey() {
        return toDateKey(Calendar.getInstance());
    }

    public static String formatDayMonth(Calendar calendar) {
        return calendar.get(Calendar.DAY_OF_MONTH) + "/" + (calendar.get(Calendar.MONTH) + 1);
    }
}
