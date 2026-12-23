package web;

import com.foobnix.ai.AiClears;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.BookChapters;
import com.foobnix.ai.QuoteMatcher;
import com.foobnix.annotation.Mark;
import com.foobnix.annotation.StylusRules;
import com.foobnix.annotation.TextAnchor;
import com.foobnix.crop.CropFinder;
import com.foobnix.crop.CropPlan;
import com.foobnix.tts.TtsTextLocator;
import com.foobnix.webdav.ProfileMerge;

import org.json.JSONArray;
import org.json.JSONObject;
import org.teavm.jso.JSExport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the web app asks of the phone app's own rules. Text and JSON go in and out as strings,
 * so the TypeScript side ({@code src/core/index.ts}) stays free of Java types.
 */
public final class Core {

    /** Pages with their words prepared, by the number {@link #page} gave them. */
    private static final Map<Integer, QuoteMatcher.Words> PAGES = new HashMap<>();
    private static int lastPage;

    private Core() {
    }

    /** The file name of a book's marks and AI data: {@code marks/<name>}, {@code ai/<name>}. */
    @JSExport
    public static String fileName(String book) {
        return AiStore.fileName(book);
    }

    /** The letters and digits texts are compared by. */
    @JSExport
    public static String letters(String text) {
        return TtsTextLocator.normalize(text);
    }

    /**
     * @param toc [[title, level, page], ...], pages 0-based, -1 = nowhere
     * @return [[from, to, title, key], ...] in page order; page blocks for a book without a contents list
     */
    @JSExport
    public static String chapters(String toc, int pageCount) {
        final List<BookChapters.Entry> entries = new ArrayList<>();
        final JSONArray list = new JSONArray(toc);
        for (int i = 0; i < list.length(); i++) {
            final JSONArray e = list.getJSONArray(i);
            entries.add(new BookChapters.Entry(e.isNull(0) ? null : e.getString(0), e.getInt(1), e.getInt(2)));
        }
        final JSONArray out = new JSONArray();
        for (BookChapters.Range r : BookChapters.chaptersOrBlocks(entries, pageCount, BookChapters.BLOCK_PAGES)) {
            out.put(new JSONArray().put(r.from).put(r.to).put(r.title).put(r.key));
        }
        return out.toString();
    }

    /** Prepares the words of a page (one per line) and gives the number to ask with; {@link #drop} it after. */
    @JSExport
    public static int page(String words) {
        PAGES.put(++lastPage, new QuoteMatcher.Words(lines(words)));
        return lastPage;
    }

    @JSExport
    public static void drop(int page) {
        PAGES.remove(page);
    }

    /**
     * The words of a prepared page that a mark of a reflowing book covers.
     *
     * @param mark the mark's JSON, as {@code marks/<book>.json} holds it
     * @return {first, last} inclusive, or empty when it is not on this page
     */
    @JSExport
    public static int[] findMark(int page, String mark, int pageIndex, int pageCount) {
        final Mark m = Mark.fromJson("m", new JSONObject(mark));
        if (m == null || m.anchor == null || !TextAnchor.near(m.anchor, pageIndex, pageCount)) {
            return new int[0];
        }
        final int[] found = TextAnchor.find(PAGES.get(page), TextAnchor.key(m.quote), m.anchor);
        return found == null ? new int[0] : found;
    }

    /**
     * What finds marked words again in another layout.
     *
     * @param before words right before them, one per line, and {@code after} right after; 32 letters of each are kept
     * @param page   the 0-based page they start on, of {@code of} pages
     * @return {pre, suf, pg, pc}, as {@code txt} of a mark
     */
    @JSExport
    public static String anchor(String before, String after, int page, int of) {
        final Mark.Anchor a = TextAnchor.of(lines(before), lines(after), page, of);
        return new JSONObject().put("pre", a.prefix).put("suf", a.suffix).put("pg", a.page).put("pc", a.pageCount).toString();
    }

    /** Words, one per line, as the running text a mark keeps: a word cut at a line's end is whole again. */
    @JSExport
    public static String join(String words) {
        return QuoteMatcher.join(lines(words));
    }

    private static List<String> lines(String words) {
        return words.isEmpty() ? new ArrayList<>() : Arrays.asList(words.split("\n", -1));
    }

    /** Whether a finger is the palm of the hand that writes. {@code lastSeen}: when the pen was last near, 0 for never. */
    @JSExport
    public static boolean isPalm(boolean penNear, double lastSeen, double now) {
        return StylusRules.isPalm(penNear, (long) lastSeen, (long) now);
    }

    /** The width of a pen line at each of its points, as a share of the pen's own, by how hard it pressed (0..1). */
    @JSExport
    public static float[] penWidths(float[] pressure) {
        final int[] steps = new int[pressure.length];
        for (int i = 0; i < steps.length; i++) {
            steps[i] = StylusRules.step(pressure[i]);
        }
        final int[] steady = StylusRules.steady(steps, 4); // AnnotationSession.STEADY_POINTS
        final float[] widths = new float[steady.length];
        for (int i = 0; i < widths.length; i++) {
            widths[i] = StylusRules.stepWidth(steady[i]);
        }
        return widths;
    }

    /** The page a mark should be on in a layout of {@code pageCount} pages (0-based). */
    @JSExport
    public static int expectedPage(int page, int of, int pageCount) {
        return TextAnchor.expectedPage(new Mark.Anchor("", "", page, of), pageCount);
    }

    /**
     * AI quotes on a prepared page.
     *
     * @param quotes one per line
     * @return three numbers a hit: the quote's line, first word, last word
     */
    @JSExport
    public static int[] findQuotes(int page, String quotes) {
        final QuoteMatcher.Words words = PAGES.get(page);
        if (words == null || quotes.isEmpty()) {
            return new int[0];
        }
        final List<Integer> out = new ArrayList<>();
        final String[] all = quotes.split("\n", -1);
        for (int i = 0; i < all.length; i++) { // one by one, as the app does: the answer does not say whose it is
            for (int[] range : QuoteMatcher.onPage(words, Collections.singletonList(QuoteMatcher.key(all[i])))) {
                out.add(i);
                out.add(range[0]);
                out.add(range[1]);
            }
        }
        final int[] res = new int[out.size()];
        for (int i = 0; i < res.length; i++) {
            res[i] = out.get(i);
        }
        return res;
    }

    /**
     * An AI file without the results that were cleared on some device since.
     *
     * @param path    of the file in the profile, such as {@code ai/study/Book.epub.json}
     * @param cleared the text of {@code ai-cleared.json}, or empty
     * @return what stays, or empty when nothing does
     */
    @JSExport
    public static String afterClears(String path, String text, String cleared) {
        if (cleared.isEmpty()) {
            return text;
        }
        final long at = AiClears.clearedAt(AiClears.parse(cleared), path);
        if (at <= 0) {
            return text;
        }
        final String kept = AiClears.keep(path, text, at);
        return kept == null ? "" : kept;
    }

    /**
     * The three-way merge of a profile file, item by item, as on the phone.
     *
     * @param base   the file as both sides had it last, or empty for none
     * @param mine   this browser's file
     * @param theirs the server's file
     * @return the merged file, or empty for a file that is not merged by item
     */
    @JSExport
    public static String merge(String path, String base, String mine, String theirs) {
        final String merged = ProfileMerge.merge(path, base.isEmpty() ? null : base, mine, theirs);
        return merged == null ? "" : merged;
    }

    /** Whether a text is a whole file of its kind; an empty or cut-off one must never be merged. */
    @JSExport
    public static boolean valid(String path, String text) {
        return ProfileMerge.valid(path, text);
    }

    /** The pages to measure for the crop of a book with fixed pages. */
    @JSExport
    public static int[] cropSamples(int pageCount) {
        return CropPlan.samplePages(pageCount);
    }

    /**
     * What a page drawn small holds.
     *
     * @param argb its pixels, one int each
     * @return the measure to hand to {@link #cropPlan} and {@link #cropBox}, 0 for a blank page
     */
    @JSExport
    public static int cropMeasure(int[] argb, int w, int h) {
        final CropFinder.Measure m = CropFinder.measure(argb, w, h, null);
        if (m == null) {
            return 0;
        }
        MEASURES.add(m);
        return MEASURES.size();
    }

    private static final List<CropFinder.Measure> MEASURES = new ArrayList<>();
    private static final Map<Integer, CropPlan> PLANS = new HashMap<>();

    /** Forgets all measures and plans: a book was closed. */
    @JSExport
    public static void cropForget() {
        MEASURES.clear();
        PLANS.clear();
    }

    private static CropFinder.Measure measure(int n) {
        return n <= 0 || n > MEASURES.size() ? null : MEASURES.get(n - 1);
    }

    /** @param samples two numbers a page: 0-based page, measure. @return a plan, or 0 when too little was found */
    @JSExport
    public static int cropPlan(int[] samples, boolean dropHeaders) {
        final List<CropPlan.Sample> list = new ArrayList<>();
        for (int i = 0; i + 1 < samples.length; i += 2) {
            list.add(new CropPlan.Sample(samples[i] % 2 == 0 ? CropPlan.EVEN : CropPlan.ODD, measure(samples[i + 1])));
        }
        final CropPlan plan = CropPlan.build(list, dropHeaders);
        if (plan == null) {
            return 0;
        }
        PLANS.put(PLANS.size() + 1, plan);
        return PLANS.size();
    }

    /** What to show of a page: left, top, right, bottom as shares of it; empty for all of it. */
    @JSExport
    public static float[] cropBox(int plan, int page, int measure, boolean dropHeaders) {
        final CropPlan p = PLANS.get(plan);
        if (p == null) {
            return new float[0];
        }
        final float[] box = p.box(page % 2 == 0 ? CropPlan.EVEN : CropPlan.ODD, measure(measure), dropHeaders);
        return box == null ? new float[0] : box;
    }
}
