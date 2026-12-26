package web;

import com.foobnix.stats.Days;
import com.foobnix.stats.StatsData;
import com.foobnix.stats.StatsEngine;
import com.foobnix.stats.StatsEvent;
import com.foobnix.stats.StatsReport;

import org.json.JSONArray;
import org.json.JSONObject;
import org.teavm.jso.JSExport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The phone's reading statistics: takes the reading logs of all devices and gives what the four pages of its
 * Statistics screen, and the Reading part of a book, say. Days are epoch days of the reader's local time, times are ms.
 * The words around the numbers, and the reading of the files, are the web app's ({@code src/core/stats.ts}).
 */
public final class Stats {

    /** As the phone's trend line: half a year. */
    private static final int WEEKS = 26;
    /** Speeds from less timed reading than this are chance (StatsFragment2). */
    private static final long LANGUAGE_MIN_MS = 5 * 60_000L;
    /** A chapter read slower than this share of the book's speed is marked, as in BookStatsView. */
    private static final float SLOW = 0.85f;
    private static final long MINUTE = 60_000L;

    private static StatsEngine engine = new StatsEngine();
    private static long cleared;
    /** What the last question was about, by the device ("" for all), as joining them takes the longest. */
    private static final Map<String, StatsData> MERGED = new TreeMap<>();

    private Stats() {
    }

    /** Forgets everything. @param at the time of the last "Clear stats": what was logged before it does not count */
    @JSExport
    public static void start(double at) {
        engine = new StatsEngine();
        cleared = (long) at;
        MERGED.clear();
    }

    /**
     * Whole lines of a device's log, in the order it wrote them; more lines go on where the last ones stopped.
     *
     * @return how many lines were damaged; they are left out
     */
    @JSExport
    public static int feed(String device, String text) {
        int damaged = 0;
        MERGED.clear();
        for (int from = 0; from < text.length(); ) {
            int end = text.indexOf('\n', from);
            if (end < 0) {
                end = text.length();
            }
            final String line = text.substring(from, end);
            from = end + 1;
            if (line.trim().isEmpty()) {
                continue;
            }
            final StatsEvent e = StatsEvent.fromJson(line);
            if (e == null) {
                damaged++;
            } else if (e.ts >= cleared || StatsEvent.DEV.equals(e.type)) {
                engine.feed(device, e);
            }
        }
        return damaged;
    }

    private static StatsData data(String device) {
        StatsData d = MERGED.get(device);
        if (d == null) {
            d = engine.merged(device.isEmpty() ? null : Collections.singleton(device));
            MERGED.put(device, d);
        }
        return d;
    }

    /**
     * Everything the four pages show of a period.
     *
     * @param period DAY, WEEK, MONTH, YEAR or ALL, the one that holds {@code today}
     * @param device its id, "" for all of them
     * @param goal minutes a day, 0 for none
     * @param library [[file name, author, genre, language, pages, added ms, progress 0..1], ...]
     */
    @JSExport
    public static String report(String period, String device, int today, double now, int tz, int goal, String library) {
        final StatsReport.Period p = StatsReport.Period.valueOf(period);
        final StatsData d = data(device);
        final int[] range = p.range(today, d);
        final int[] before = p.previous(today, d);
        final StatsReport.Summary s = StatsReport.summary(d, range[0], range[1]);
        final JSONObject out = new JSONObject();
        out.put("empty", d.days.isEmpty()).put("from", range[0]).put("to", range[1]).put("first", d.days.isEmpty() ? today : d.days.firstKey());
        out.put("devices", devices(range));
        overview(out, d, s, p, today, goal, before == null ? 0 : StatsReport.summary(d, before[0], before[1]).wpm);
        habits(out, d, s, today);
        books(out, d, s, today, (long) now, tz);
        out.put("library", library(d, new JSONArray(library), range, (long) now, tz));
        return out.toString();
    }

    private static JSONArray devices(int[] range) {
        final JSONArray out = new JSONArray();
        for (Map.Entry<String, StatsData> e : new TreeMap<>(engine.perDevice()).entrySet()) {
            final String name = e.getValue().devices.get(e.getKey());
            out.put(new JSONObject().put("id", e.getKey()).put("name", name)
                    .put("ms", StatsReport.summary(data(e.getKey()), range[0], range[1]).totalMs()));
        }
        return out;
    }

    private static void overview(JSONObject out, StatsData d, StatsReport.Summary s, StatsReport.Period period, int today, int goal, int wpmBefore) {
        out.put("read", s.readMs).put("listened", s.listenMs).put("words", s.words).put("pages", s.pages);
        out.put("wpm", s.wpm).put("cpm", s.cpm).put("wpmBefore", wpmBefore).put("sessions", s.sessions);
        out.put("looking", s.eyeMs > 0 ? s.lookMs / (double) s.eyeMs : -1);
        out.put("today", StatsReport.minutes(StatsReport.summary(d, today, today).totalMs()));
        final StatsReport.Goal g = StatsReport.goal(d, today, goal);
        out.put("ahead", g == null ? 0 : g.weekBalance);

        final StatsReport.Series series = StatsReport.series(d, period, today);
        final boolean months = period == StatsReport.Period.YEAR || period == StatsReport.Period.ALL;
        final int first = period == StatsReport.Period.DAY ? today - 6 : months ? Days.monthStart(s.from) : s.from;
        out.put("bars", new JSONObject().put("first", first).put("months", months)
                .put("ms", new JSONArray(series.ms)).put("words", new JSONArray(series.words)).put("pages", new JSONArray(series.pages)));
        out.put("weeks", new JSONObject().put("first", Days.weekStart(today) - 7 * (WEEKS - 1)).put("wpm", new JSONArray(StatsReport.weeklyWpm(d, today, WEEKS))));
        out.put("finishedThisYear", StatsReport.summary(d, Days.yearStart(today), today).finishes);
        out.put("projected", StatsReport.projectedBooksThisYear(d, today));
    }

    private static void habits(JSONObject out, StatsData d, StatsReport.Summary s, int today) {
        final StatsReport.Streak streak = StatsReport.streak(d, today);
        final JSONArray days = new JSONArray();
        for (int i = 1; i < streak.monthDays.length; i++) {
            if (streak.monthDays[i]) {
                days.put(i);
            }
        }
        out.put("streak", new JSONObject().put("now", streak.current).put("longest", streak.longest)
                .put("first", Days.monthStart(today)).put("last", Days.monthEnd(today)).put("days", days));
        out.put("heat", new JSONArray(s.heatMs));
        final int best = StatsReport.bestHour(s);
        out.put("best", best).put("bestWpm", best < 0 ? 0 : s.hourSpeed[best].wpm());
        out.put("perDay", s.sessionsPerDay()).put("average", s.averageSessionMs()).put("longest", s.longestSessionMs).put("bounces", s.bounces);
        out.put("through", new JSONArray(StatsReport.fatigue(s))).put("parts", new JSONArray(StatsReport.partsOfDay(s)));
        final JSONArray languages = new JSONArray();
        for (Map.Entry<String, StatsData.Speed> e : new TreeMap<>(s.langSpeed).entrySet()) {
            if (e.getValue().ms >= LANGUAGE_MIN_MS) {
                languages.put(new JSONArray().put(e.getKey()).put(e.getValue().wpm()));
            }
        }
        out.put("languages", languages);
    }

    private static void books(JSONObject out, StatsData d, StatsReport.Summary s, int today, long now, int tz) {
        out.put("starts", s.starts).put("finishes", s.finishes).put("switches", s.switches);
        out.put("reading", books(StatsReport.books(d, b -> StatsReport.isInProgress(b, now)), d, today, now));
        out.put("stopped", books(StatsReport.books(d, b -> StatsReport.isStopped(b, now)), d, today, now));
        final JSONArray finished = new JSONArray();
        for (StatsReport.Finish f : StatsReport.finishes(d, s.from, s.to, tz)) {
            finished.put(new JSONObject().put("key", f.book.key).put("title", f.book.displayTitle()).put("days", f.days).put("ms", f.ms));
        }
        out.put("finished", finished);
        out.put("highlights", s.highlights).put("notes", s.notes).put("bookmarks", s.bookmarks).put("searches", s.searches).put("lookups", s.lookups).put("skims", s.skims);
        out.put("marksPer", s.per1000(s.highlights + s.notes)).put("lookupsPer", s.per1000(s.lookups)).put("backPer", s.per1000(s.backtracks + s.rereads));
    }

    private static JSONArray books(List<StatsData.Book> books, StatsData d, int today, long now) {
        final JSONArray out = new JSONArray();
        for (StatsData.Book b : books) {
            out.put(new JSONObject().put("key", b.key).put("title", b.displayTitle()).put("progress", Math.min(1f, b.progress)).put("ms", b.totalMs())
                    .put("left", minutesLeft(d, b)).put("ago", (now - b.lastOpen) / 86_400_000L));
        }
        return out;
    }

    /** Minutes to the end of the book at the reader's speed, -1 when it is not known yet. */
    private static int minutesLeft(StatsData d, StatsData.Book b) {
        return StatsReport.minutesFor(StatsReport.wordsLeftEstimate(b), StatsReport.speedFor(d, b.key));
    }

    private static JSONObject library(StatsData d, JSONArray library, int[] range, long now, int tz) {
        final List<StatsReport.LibBook> books = new ArrayList<>();
        for (int i = 0; i < library.length(); i++) {
            final JSONArray b = library.getJSONArray(i);
            books.add(new StatsReport.LibBook(b.getString(0), b.getString(1), b.getString(2), b.getString(3), b.getInt(4), b.getLong(5), (float) b.getDouble(6)));
        }
        final StatsReport.Library l = StatsReport.library(d, books, range[0], range[1], now, tz);
        return new JSONObject().put("unread", l.backlog).put("added", l.acquired).put("finishedPages", l.finishedPages).put("stoppedPages", l.stoppedPages)
                .put("genre", pairs(l.byGenre)).put("author", pairs(l.byAuthor)).put("language", pairs(l.byLanguage)).put("length", pairs(l.byLength));
    }

    private static JSONArray pairs(Map<String, Long> values) {
        final JSONArray out = new JSONArray();
        for (Map.Entry<String, Long> e : values.entrySet()) {
            out.put(new JSONArray().put(e.getKey()).put(e.getValue()));
        }
        return out;
    }

    /** What the phone shows of one book in its information, over all devices; "" with less than a minute of reading. */
    @JSExport
    public static String book(String key, int today) {
        final StatsData d = data("");
        final StatsData.Book b = d.books.get(key);
        if (b == null || b.totalMs() < MINUTE) {
            return "";
        }
        final int wpm = b.wpm.median();
        final int left = b.finished ? -1 : minutesLeft(d, b);
        final StatsReport.Summary all = StatsReport.summary(d, d.days.firstKey(), d.days.lastKey());
        final JSONArray chapters = new JSONArray();
        final List<StatsData.Chapter> seen = StatsReport.chapters(b);
        for (StatsData.Chapter c : seen) {
            final int speed = c.speed.wpm();
            if (seen.size() > 1 && c.ms >= MINUTE) {
                chapters.put(new JSONObject().put("title", c.title).put("ms", c.ms).put("wpm", speed).put("slow", speed > 0 && wpm > 0 && speed < wpm * SLOW));
            }
        }
        return new JSONObject().put("ms", b.totalMs()).put("days", b.readDays.size()).put("opens", b.opens).put("sessions", b.sessions)
                .put("wpm", wpm).put("usual", b.isCjk() ? all.cpm : all.wpm).put("cjk", b.isCjk())
                .put("skimmed", b.skims / (double) Math.max(1, b.skims + b.pageViews)).put("finishes", b.finishes())
                .put("highlights", b.highlights).put("notes", b.notes).put("lookups", b.lookups).put("listened", b.listenMs)
                .put("looking", b.eyeMs > 0 ? b.lookMs / (double) b.eyeMs : -1)
                .put("left", left).put("until", left < 0 ? -1 : StatsReport.finishDay(b, StatsReport.wordsLeftEstimate(b), today))
                .put("chapters", chapters).toString();
    }

    /** Words a minute to say with how long a book still takes: its own speed, else the usual one; 0 when it is not known yet. */
    @JSExport
    public static int speed(String key) {
        return StatsReport.speedFor(data(""), key);
    }

    /** Year, month, day of the month, the day they make, and the ends of its week, month and year: for the test of the calendar. */
    @JSExport
    public static int[] calendar(int day) {
        return new int[]{Days.year(day), Days.month(day), Days.dayOfMonth(day), Days.of(Days.year(day), Days.month(day), Days.dayOfMonth(day)),
                Days.weekStart(day), Days.monthStart(day), Days.monthEnd(day), Days.yearStart(day), Days.yearEnd(day)};
    }
}
