package com.foobnix.stats;

/**
 * The phone's calendar arithmetic on epoch days ({@link StatsData#dayOf}) without java.util.Calendar, which would
 * bring the time zones of the world along. {@code stats.test.ts} compares it with the browser's own calendar.
 */
public final class Days {

    private Days() {
    }

    /** {year, month 1..12, day of the month}: the Gregorian calendar in years that begin in March, so the leap day is the last. */
    private static int[] date(int day) {
        final int z = day + 719468;
        final int era = Math.floorDiv(z, 146097);
        final int inEra = z - era * 146097;
        final int yearOfEra = (inEra - inEra / 1460 + inEra / 36524 - inEra / 146096) / 365;
        final int inYear = inEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100);
        final int fromMarch = (5 * inYear + 2) / 153;
        final int month = fromMarch < 10 ? fromMarch + 3 : fromMarch - 9;
        return new int[]{yearOfEra + era * 400 + (month <= 2 ? 1 : 0), month, inYear - (153 * fromMarch + 2) / 5 + 1};
    }

    public static int of(int year, int month1, int dayOfMonth) {
        final int y = month1 <= 2 ? year - 1 : year;
        final int era = Math.floorDiv(y, 400);
        final int yearOfEra = y - era * 400;
        final int inYear = (153 * (month1 > 2 ? month1 - 3 : month1 + 9) + 2) / 5 + dayOfMonth - 1;
        return era * 146097 + yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + inYear - 719468;
    }

    public static int year(int day) {
        return date(day)[0];
    }

    /** 1..12 */
    public static int month(int day) {
        return date(day)[1];
    }

    public static int dayOfMonth(int day) {
        return date(day)[2];
    }

    /** The Monday of the day's week. */
    public static int weekStart(int day) {
        return day - StatsData.weekdayOf(day);
    }

    public static int monthStart(int day) {
        return day - dayOfMonth(day) + 1;
    }

    public static int monthEnd(int day) {
        final int[] d = date(day);
        return (d[1] == 12 ? of(d[0] + 1, 1, 1) : of(d[0], d[1] + 1, 1)) - 1;
    }

    public static int yearStart(int day) {
        return of(year(day), 1, 1);
    }

    public static int yearEnd(int day) {
        return of(year(day), 12, 31);
    }

    /** "YYYY-MM" of the month the day is in. */
    public static String monthKey(int day) {
        final int month = month(day);
        return year(day) + (month < 10 ? "-0" : "-") + month;
    }
}
