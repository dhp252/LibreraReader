package web;

import com.foobnix.ai.AiDoor;
import com.foobnix.ai.AiMenuRows;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.AiStored;
import com.foobnix.ai.BookChapters;
import com.foobnix.ai.PageText;
import com.foobnix.annotation.AiMarkdown;
import com.foobnix.annotation.MarkdownExport;
import com.foobnix.assist.fiction.FictionCast;
import com.foobnix.assist.fiction.FictionChapters;
import com.foobnix.assist.fiction.FictionShield;
import com.foobnix.assist.fiction.FictionStoryView;
import com.foobnix.assist.fiction.FictionTimeline;
import com.foobnix.assist.fiction.FictionView;
import com.foobnix.assist.fiction.FictionWhere;
import com.foobnix.assist.lens.LensBridge;
import com.foobnix.assist.pictures.PictureSet;
import com.foobnix.assist.pictures.SimModel;
import com.foobnix.assist.recall.Recall;
import com.foobnix.assist.skeleton.SkeletonData;
import com.foobnix.assist.skeleton.SkeletonModel;
import com.foobnix.assist.skeleton.SkeletonParts;
import com.foobnix.assist.updated.UpdatedChapter;
import com.foobnix.assist.xray.XrayChapter;
import com.foobnix.assist.xray.XrayRatings;
import com.foobnix.assist.xray.XrayTree;
import com.foobnix.assist.zoom.ZoomData;
import com.foobnix.bookmap.MapBook;
import com.foobnix.bookmap.MapData;
import com.foobnix.study.Outline;
import com.foobnix.study.StudyAsk;
import com.foobnix.study.StudyBook;
import com.foobnix.study.StudyDoor;
import com.foobnix.study.StudyPrompts;

import org.json.JSONArray;
import org.json.JSONObject;
import org.teavm.jso.JSExport;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the ✦ menu of the web app asks of the phone app: its rows and what is ready, and each stored
 * result as the phone reads and shows it. JSON goes in and out as text; an empty text is "nothing".
 * {@link #ask} says what to ask an AI and reads its answers; the asking itself, and the key for it, are the web app's.
 * The TypeScript side is {@code src/core/tools.ts}.
 */
public final class Ai {

    private Ai() {
    }

    // ------------------------------------------------------------------ the menu

    /**
     * The rows of the phone's ✦ menu, top to bottom, each with whether its result is stored: null for a
     * heading, for a row that never says so, and for a chapter's row while the chapter is not known.
     *
     * @param ai      {@code ai/<book>.json}, or empty
     * @param assist  the keys of the results in {@code ai/assist/<book>.json}, as a JSON list
     * @param study   {@code ai/study/<book>.json}, or empty
     * @param chapter the key of the reader's chapter, or empty
     */
    @JSExport
    public static String menu(String ai, String assist, String study, boolean map, String chapter) {
        final AiStore.Book data = AiDoor.book(ai);
        final Set<String> keys = set(assist);
        final String key = chapter.isEmpty() ? null : chapter;
        final JSONArray out = new JSONArray();
        for (AiMenuRows.Row row : AiMenuRows.main()) {
            Boolean ready = null;
            switch (row) {
                case SKELETON:
                    ready = keys.contains(SkeletonData.KEY);
                    break;
                case BOOK_MAP:
                    ready = map;
                    break;
                case STUDY:
                    ready = StudyDoor.book(study).hasPreview();
                    break;
                case WHOS_WHO:
                    ready = keys.contains(FictionCast.KEY);
                    break;
                case MARK_BOOK:
                    ready = data.allMarked();
                    break;
                default:
                    ready = ofChapter(row, data, keys, key);
            }
            out.put(new JSONArray().put(row.name()).put(ready == null ? JSONObject.NULL : ready));
        }
        return out.toString();
    }

    /** Whether a chapter's result is stored; null for a row that is not about a chapter. */
    private static Boolean ofChapter(AiMenuRows.Row row, AiStore.Book data, Set<String> keys, String key) {
        switch (row) {
            case IN_SHORT:
                return AiStored.either(AiStored.chapterItem(keys, ZoomData.PREFIX, key), AiStored.chapterSummary(data, key));
            case MARK_CHAPTER:
                return AiStored.keyPassages(data, key);
            case XRAY:
                return AiStored.chapterItem(keys, "xray:", key);
            case LENS:
                return AiStored.chapterItem(keys, LensBridge.PREFIX, key);
            case PICTURE:
                return AiStored.chapterItem(keys, PictureSet.PREFIX, key);
            case UPDATED:
                return AiStored.chapterItem(keys, UpdatedChapter.PREFIX, key);
            default:
                return null;
        }
    }

    /** For each tool of a chapter, whether each of these chapters has its result: {row: [true, false, …]}. */
    @JSExport
    public static String stored(String ai, String assist, String chapters) {
        final AiStore.Book data = AiDoor.book(ai);
        final Set<String> keys = set(assist);
        final JSONArray all = new JSONArray(chapters);
        final JSONObject out = new JSONObject();
        for (AiMenuRows.Row row : AiMenuRows.main()) {
            final JSONArray list = new JSONArray();
            for (int i = 0; i < all.length(); i++) {
                final String key = all.getString(i);
                final Boolean is = row == AiMenuRows.Row.RECALL ? Boolean.valueOf(keys.contains(Recall.PREFIX + key))
                        : ofChapter(row, data, keys, key);
                if (is != null) {
                    list.put(is.booleanValue());
                }
            }
            if (list.length() > 0) {
                out.put(row.name(), list);
            }
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ the book

    /**
     * The skeleton on the parts of the book as it is laid out here: from its own result, else from a study preview.
     *
     * @param toc  [[title, level, page], …] as {@link Core#chapters} takes it
     * @param page the 0-based page the reader shows
     */
    @JSExport
    public static String skeleton(String toc, int pages, String item, String study, int page, int wpm) {
        final SkeletonData data = skeletonData(item, study);
        if (data.isEmpty()) {
            return "";
        }
        final SkeletonModel m = SkeletonModel.build(SkeletonParts.group(Toc.entries(toc), pages), data, page, wpm);
        final JSONArray parts = new JSONArray();
        for (SkeletonModel.PartView p : m.parts) {
            final JSONArray chapters = new JSONArray();
            for (SkeletonModel.ChapterView c : p.chapters) {
                chapters.put(new JSONObject().put("key", c.key).put("title", c.title).put("line", c.line).put("from", c.from).put("to", c.to).put("here", c.here));
            }
            parts.put(new JSONObject().put("key", p.key).put("title", p.title).put("label", p.label).put("line", p.line).put("count", p.chapterCount)
                    .put("here", p.here).put("conclusion", p.conclusion).put("optional", p.optional).put("from", p.from).put("to", p.to).put("chapters", chapters));
        }
        return new JSONObject().put("line", m.line).put("paragraph", m.paragraph).put("note", m.note).put("conclusion", m.conclusion)
                .put("totals", new JSONArray(m.totals)).put("grouped", m.grouped).put("fromStudy", data.fromStudy)
                .put("model", data.model).put("time", data.made).put("parts", parts).toString();
    }

    private static SkeletonData skeletonData(String item, String study) {
        final SkeletonData own = SkeletonData.fromJson(object(item));
        return own.isEmpty() ? SkeletonData.fromStudy(StudyDoor.book(study)) : own;
    }

    /** The preview of a studied book and what the reader did with it, or empty when it has none. */
    @JSExport
    public static String study(String study, int wpm) {
        final StudyBook book = StudyDoor.book(study);
        return book.hasPreview() ? StudyDoor.shown(book, wpm).toString() : "";
    }

    /**
     * What the page of the book map draws.
     *
     * @param chapter the key of the reader's chapter, or empty
     * @param page    the reader's 0-based page in a book whose pages are the same everywhere, else -1
     * @param whole   "true", "false", or empty for how the reader left it
     */
    @JSExport
    public static String map(String map, String study, String title, String chapter, int page, String whole) {
        if (map.isEmpty()) {
            return "";
        }
        final MapBook book = MapBook.fromJson(map);
        if (book.isEmpty()) {
            return "";
        }
        final boolean all = whole.isEmpty() ? MapData.startWhole(book, StudyDoor.book(study).hasPreview()) : Boolean.parseBoolean(whole);
        final JSONObject out = MapData.join(title, book, MapData.chapterAt(book, chapter.isEmpty() ? null : chapter, page), all)
                .put("model", book.model).put("time", book.t);
        final Map<Integer, String> keys = new HashMap<>();
        for (MapBook.Chapter c : book.ordered()) {
            keys.put(c.n, c.key);
        }
        final JSONArray chapters = out.getJSONArray("chapters");
        for (int i = 0; i < chapters.length(); i++) {
            chapters.getJSONObject(i).put("key", keys.get(chapters.getJSONObject(i).getInt("n")));
        }
        return out.toString();
    }

    /** Who's who as far as the reader has read: nothing of a later page, also when the reader went back. */
    @JSExport
    public static String cast(String toc, int pages, int page, String item) {
        final FictionCast cast = FictionCast.fromJson(object(item));
        if (cast.isEmpty()) {
            return "";
        }
        final FictionChapters chapters = FictionChapters.of(Toc.entries(toc), pages);
        final int end = FictionShield.end(page, pages, chapters.pages());
        final FictionWhere where = FictionWhere.of(chapters, end, cast.mark);
        final FictionView view = FictionView.build(cast, chapters, where);
        final JSONArray groups = new JSONArray();
        for (FictionView.Group g : view.groups) {
            final JSONArray people = new JSONArray();
            for (FictionView.Card c : g.cards) {
                people.put(person(cast, chapters, where, c));
            }
            groups.put(new JSONObject().put("name", g.name).put("people", people));
        }
        final JSONArray also = new JSONArray();
        for (FictionView.Card c : view.alsoMet) {
            also.put(person(cast, chapters, where, c));
        }
        final JSONArray ties = new JSONArray();
        for (FictionView.Tie t : view.ties) {
            ties.put(new JSONArray().put(t.a).put(t.label).put(t.b));
        }
        return place(chapters, where).put("groups", groups).put("also", also).put("ties", ties).put("hidden", view.hidden)
                .put("ahead", chapters.hiddenAfter(Math.max(0, end - 1))).put("model", cast.model).toString();
    }

    private static JSONObject person(FictionCast cast, FictionChapters chapters, FictionWhere where, FictionView.Card card) {
        final FictionCast.Person p = card.person;
        final boolean back = where.state == FictionWhere.BEFORE;
        final JSONArray moments = new JSONArray();
        for (FictionCast.Moment m : FictionView.moments(cast, chapters, where, p)) {
            moments.put(new JSONArray().put(chapters.label(chapters.indexOf(m.key, m.ch, cast.mark.chapters))).put(m.line));
        }
        return new JSONObject().put("name", p.name).put("initials", card.initials).put("line", back ? "" : p.role)
                .put("met", FictionView.firstMet(cast, chapters, p)).put("aliases", new JSONArray(back ? new ArrayList<String>() : p.aliases))
                // what was written with later chapters in mind is not for one who went back
                .put("asOf", back ? "" : p.asOf).put("now", back ? "" : p.now).put("moments", moments);
    }

    /** Where the reader is, and up to where the result was made: state "at", "past" (the reader read on) or "before" (went back). */
    private static JSONObject place(FictionChapters chapters, FictionWhere where) {
        return new JSONObject().put("state", where.state == FictionWhere.BEFORE ? "before" : where.state == FictionWhere.PAST ? "past" : "at")
                .put("built", chapters.label(Math.max(0, where.stored))).put("reader", chapters.label(Math.max(0, where.reader)));
    }

    /** The story so far in time and place, guarded like {@link #cast}. Pages are of the book as it is laid out here. */
    @JSExport
    public static String timeline(String toc, int pages, int page, String item) {
        final FictionTimeline t = FictionTimeline.fromJson(object(item));
        if (t.isEmpty()) {
            return "";
        }
        final FictionChapters chapters = FictionChapters.of(Toc.entries(toc), pages);
        final FictionWhere where = FictionWhere.of(chapters, FictionShield.end(page, pages, chapters.pages()), t.mark);
        final FictionStoryView view = FictionStoryView.build(t, chapters, where);
        final JSONArray moments = new JSONArray();
        for (FictionTimeline.Moment m : view.moments) {
            moments.put(new JSONObject().put("chapter", chapters.label(chapters.indexOf(m.key, m.ch, t.mark.chapters)))
                    .put("time", m.time).put("place", m.place).put("line", m.line).put("quote", m.quote).put("page", page(view.jump(m))));
        }
        final JSONArray places = new JSONArray();
        for (FictionTimeline.Place p : view.chips()) {
            final FictionStoryView.Jump jump = view.jump(p);
            places.put(new JSONObject().put("name", p.name).put("quote", jump == null ? "" : jump.quote).put("page", page(jump)));
        }
        final JSONObject out = place(chapters, where).put("moments", moments).put("places", places).put("hidden", view.hidden).put("model", t.model)
                .put("here", view.progress ? t.here : "").put("hereTime", view.progress ? t.hereTime : "").put("next", view.progress ? t.next : "");
        if (view.progress && t.plan != null) {
            final JSONArray legs = new JSONArray();
            final double longest = FictionStoryView.longest(t.plan);
            for (FictionTimeline.Leg l : t.plan.legs) {
                legs.put(new JSONObject().put("from", l.from).put("to", l.to).put("state", l.state).put("note", l.note)
                        .put("text", FictionTimeline.legText(l, t.plan.unit))
                        .put("plan", longest <= 0 ? 0 : l.plan / longest).put("actual", longest <= 0 || l.actual < 0 ? 0 : l.actual / longest));
            }
            out.put("plan", new JSONObject().put("what", t.plan.what).put("count", FictionTimeline.count(t.plan))
                    .put("total", t.plan.total <= 0 ? "" : FictionTimeline.amount(t.plan.total)).put("status", t.plan.status).put("note", t.plan.note)
                    .put("done", FictionStoryView.done(t.plan)).put("legs", legs));
        }
        return out.toString();
    }

    private static int page(FictionStoryView.Jump jump) {
        return jump == null ? -1 : jump.page;
    }

    // ------------------------------------------------------------------ a chapter

    /** The levels of "Chapter in short", as {@code zoom:<chapter>} keeps them. */
    @JSExport
    public static String zoom(String item) {
        return item.isEmpty() ? "" : ZoomData.fromJson(object(item)).toJson().toString();
    }

    /**
     * The argument of a chapter: its key passages as a tree, each with how well it is supported.
     *
     * @param item {@code xray:<chapter>}, or empty while its support is not rated
     */
    @JSExport
    public static String xray(String ai, String chapter, String item) {
        final AiStore.Chapter found = AiDoor.book(ai).chapter(chapter);
        final XrayTree tree = found == null ? null : XrayTree.build(XrayChapter.ideas(found));
        if (tree == null || tree.isEmpty()) {
            return "";
        }
        final XrayRatings read = XrayRatings.fromJson(object(item));
        final XrayRatings ratings = read == null ? null : read.keep(tree.ids());
        final int weakest = ratings == null ? -1 : ratings.weakestId();
        final JSONArray nodes = new JSONArray();
        for (XrayTree.Node n : tree.order) {
            final XrayRatings.Rating strength = XrayTree.strength(n, ratings);
            final XrayRatings.Entry own = ratings == null ? null : ratings.get(n.idea.id);
            int support = 0;
            int caveats = 0;
            for (XrayTree.Node child : n.children) {
                if (child.role == XrayTree.Role.CAVEAT) {
                    caveats++;
                } else {
                    support++;
                }
            }
            nodes.put(new JSONObject().put("id", n.idea.id).put("text", n.idea.text).put("depth", n.depth).put("role", n.role.name())
                    .put("kind", n.idea.kind().name()).put("category", n.idea.category == null ? "" : n.idea.category.code)
                    .put("support", support).put("caveats", caveats).put("quote", n.idea.first == null ? "" : n.idea.first).put("page", n.idea.firstPage)
                    .put("strength", strength == null ? "" : strength.code).put("bars", strength == null ? 0 : strength.bars)
                    .put("label", own == null || own.label == null ? "" : own.label).put("why", own == null || own.why == null ? "" : own.why).put("weak", n.idea.id == weakest));
        }
        final JSONObject out = new JSONObject().put("nodes", nodes).put("model", found.model).put("time", found.time).put("rated", ratings != null && !ratings.isEmpty())
                .put("stale", ratings != null && ratings.ideasTime != found.time);
        if (weakest >= 0) {
            out.put("weakest", new JSONObject().put("title", ratings.weakTitle).put("why", ratings.weakWhy));
        }
        return out.toString();
    }

    /** The chapter in the reader's own terms, as {@code lens:bridge:<chapter>} keeps it. */
    @JSExport
    public static String lens(String item) {
        final LensBridge b = LensBridge.fromJson(object(item));
        return b == null ? "" : b.toJson().toString();
    }

    /** The pictures of a chapter and its simulation, as {@code picture:<chapter>} keeps them. */
    @JSExport
    public static String pictures(String item) {
        final PictureSet set = item.isEmpty() ? null : PictureSet.fromJson(object(item));
        return set == null || set.isEmpty() ? "" : set.toJson().toString();
    }

    /**
     * The simulation of {@link #pictures} for some values of its inputs.
     *
     * @param values {id: number}; what is missing starts where the simulation starts
     * @return {inputs: [text], outputs: [text], preset, curve: [0..1 or null], at: 0..1 or null, y: 0..1 or null}
     */
    @JSExport
    public static String simulate(String item, String values, int points) {
        final SimModel sim = PictureSet.fromJson(object(item)).sim;
        final Map<String, Double> at = sim.start();
        final JSONObject given = object(values);
        for (SimModel.Input in : sim.inputs) {
            if (given.has(in.id)) {
                at.put(in.id, in.isSwitch ? given.getDouble(in.id) : in.snap(given.getDouble(in.id)));
            }
        }
        final JSONArray in = new JSONArray();
        final JSONObject now = new JSONObject();
        for (SimModel.Input i : sim.inputs) {
            final double v = at.get(i.id);
            now.put(i.id, v);
            in.put(i.isSwitch ? v > 0.5 ? i.on : i.off : SimModel.show(v));
        }
        final JSONArray out = new JSONArray();
        for (int i = 0; i < sim.outputs.size(); i++) {
            out.put(SimModel.show(sim.output(i, at)));
        }
        final JSONArray curve = new JSONArray();
        final double[] ys = sim.curve(at, points);
        final JSONObject res = new JSONObject().put("values", now).put("inputs", in).put("outputs", out).put("preset", sim.presetOf(at));
        if (ys.length > 0) {
            final SimModel.Plot plot = SimModel.plot(ys);
            for (float y : plot.y) {
                curve.put(number(y));
            }
            res.put("at", number(sim.curveAt(at))).put("y", number(plot.at(sim.curve.eval(at)))).put("low", SimModel.show(plot.min)).put("high", SimModel.show(plot.max));
        }
        return res.put("curve", curve).toString();
    }

    private static Object number(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? JSONObject.NULL : (Object) v;
    }

    /** What is known since the chapter was written, as {@code updated:<chapter>} keeps it. */
    @JSExport
    public static String updated(String item) {
        final UpdatedChapter u = item.isEmpty() ? null : UpdatedChapter.fromJson(object(item));
        return u == null || u.isEmpty() ? "" : u.toJson().toString();
    }

    /** The last blank-page recall of a chapter, as {@code recall:<chapter>} keeps it. */
    @JSExport
    public static String recall(String item) {
        final Recall.Attempt a = item.isEmpty() ? null : Recall.Attempt.fromJson(object(item));
        return a == null ? "" : a.toJson().toString();
    }

    // ------------------------------------------------------------------ export

    /**
     * Everything about a book as one Markdown file, as the phone's "Export to Markdown" writes it.
     *
     * @param book {title, author, file, date, pages, page, toc, chapters: [[key, title]], names: {category: name},
     *             marks: [{page, order, quote, note, color, kind}], bookmarks: [[page, text]]}, pages 1-based but {@code page}
     * @return the text, or empty when the book has nothing to export
     */
    @JSExport
    public static String markdown(String book, String ai, String skeleton, String study, String map) {
        final JSONObject b = new JSONObject(book);
        final List<BookChapters.Entry> toc = Toc.entries(b.getJSONArray("toc").toString());
        final List<MarkdownExport.Chapter> contents = new ArrayList<>();
        for (BookChapters.Entry e : toc) {
            if (e.page >= 0) {
                contents.add(new MarkdownExport.Chapter(e.title, e.page + 1));
            }
        }
        final List<MarkdownExport.Item> items = new ArrayList<>();
        final JSONArray marks = b.getJSONArray("marks");
        for (int i = 0; i < marks.length(); i++) {
            final JSONObject m = marks.getJSONObject(i);
            items.add(new MarkdownExport.Item(m.getInt("page"), (float) m.getDouble("order"), m.getString("quote"), m.getString("note"), m.getString("color"), m.getString("kind")));
        }
        final List<MarkdownExport.Bookmark> bookmarks = new ArrayList<>();
        final JSONArray places = b.getJSONArray("bookmarks");
        for (int i = 0; i < places.length(); i++) {
            bookmarks.add(new MarkdownExport.Bookmark(places.getJSONArray(i).getInt(0), places.getJSONArray(i).getString(1)));
        }
        final List<AiMarkdown.Chapter> order = new ArrayList<>();
        final JSONArray chapters = b.getJSONArray("chapters");
        for (int i = 0; i < chapters.length(); i++) {
            order.add(new AiMarkdown.Chapter(chapters.getJSONArray(i).getString(0), chapters.getJSONArray(i).getString(1)));
        }
        final AiStore.Book results = AiDoor.book(ai);
        final SkeletonData data = skeletonData(skeleton, study);
        final JSONObject names = b.getJSONObject("names");
        final String top = AiMarkdown.top(results, data.isEmpty() ? null
                : SkeletonModel.build(SkeletonParts.group(toc, b.getInt("pages")), data, b.getInt("page"), 0));
        final String bottom = AiMarkdown.bottom(results, order, map.isEmpty() ? null : MapBook.fromJson(map), c -> names.optString(c.code, c.code));
        final String title = b.getString("title");
        final StudyBook studied = StudyDoor.book(study);
        final String outline = studied.hasPreview() ? Outline.toMarkdown(Outline.build(title, studied, notes(studied, items))) : "";
        final List<MarkdownExport.Passage> none = new ArrayList<>();
        if (MarkdownExport.isEmpty(items, bookmarks, none) && outline.isEmpty() && top.trim().isEmpty() && bottom.trim().isEmpty()) {
            return "";
        }
        return MarkdownExport.build(new MarkdownExport.Book(title, b.getString("author"), b.getString("file"), b.getString("date"), contents),
                items, bookmarks, none, outline, top, bottom);
    }

    /** The reader's notes under the chapters of the study outline, by page as on the phone. */
    private static Map<String, List<StudyBook.Node>> notes(StudyBook study, List<MarkdownExport.Item> items) {
        final Map<String, List<StudyBook.Node>> out = new HashMap<>();
        for (MarkdownExport.Item item : items) {
            if (item.note == null || item.note.trim().isEmpty()) {
                continue;
            }
            for (StudyBook.Chapter c : study.chapters.values()) {
                if (item.page - 1 >= c.from && item.page - 1 < c.to) {
                    out.computeIfAbsent(c.key, k -> new ArrayList<>()).add(new StudyBook.Node(item.note.replace("\r", "").replace("\n", " ").trim(), Outline.NOTE, item.quote));
                    break;
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ asking an AI

    /** Books being read for an AI, by the number {@link #read} gave them. */
    private static final Map<Integer, PageText> TEXTS = new HashMap<>();
    private static int lastText;

    /** Starts to read a book; {@link #forget} it after. {@code fixed}: its pages are the same everywhere (PDF), so they have running heads. */
    @JSExport
    public static int read(int pages, boolean fixed) {
        TEXTS.put(++lastText, new PageText(pages, fixed));
        return lastText;
    }

    /** Takes a page: its words, one per line, their boxes as shares of the page, and the line each is in. */
    @JSExport
    public static void page(int text, int page, String words, float[] boxes, int[] lines) {
        TEXTS.get(text).add(page, words, boxes, lines);
    }

    /** {page, plain, words} of a page taken before, without its running heads: the pages near it must be there. */
    @JSExport
    public static String body(int text, int page) {
        return TEXTS.get(text).body(page).toString();
    }

    @JSExport
    public static void forget(int text) {
        TEXTS.remove(text);
    }

    /**
     * Goes on with a request of a tool as far as the answers reach.
     *
     * @param input   what {@link Asking} reads
     * @param answers [{text, cut}, …] in the order the questions came
     * @return {ask: {system, user, does, n, of, shown}} for the next question, {done: {save: [[folder, name, made], …], …}}, or {fail: why}
     */
    @JSExport
    public static String ask(String tool, String input, String answers) {
        final JSONObject out = new JSONObject();
        try {
            return out.put("done", Ask.run(tool, new Asking(new JSONObject(input), new JSONArray(answers)))).toString();
        } catch (Asking.Need e) {
            return out.put("ask", e.question).toString();
        } catch (Asking.Fail e) {
            return out.put("fail", e.why).toString();
        }
    }

    /** What to show of the check of a studied chapter while it is written. */
    @JSExport
    public static String visible(String soFar) {
        return StudyPrompts.visible(soFar);
    }

    /** The chapters of a studied book as it is laid out here: [[from, to, title, key], …]. */
    @JSExport
    public static String studied(String study, String toc, int pages) {
        return StudyAsk.chapters(study, Toc.entries(toc), pages).toString();
    }

    // ------------------------------------------------------------------ the whole book, chapter by chapter

    /** {@link Whole#marks}; {@code since} in milliseconds. */
    @JSExport
    public static String marks(String ai, String chapters, double since) {
        return Whole.marks(ai, chapters, (long) since).toString();
    }

    /** {@link Whole#mapped}. */
    @JSExport
    public static String mapped(String map, String chapters) {
        return Whole.mapped(map, chapters).toString();
    }

    /** {@link Whole#unread}. */
    @JSExport
    public static String unread(int pages, String item, int page, int of, double since) {
        return Whole.unread(pages, item, page, of, (long) since).toString();
    }

    // ------------------------------------------------------------------

    private static JSONObject object(String json) {
        return json.isEmpty() ? null : new JSONObject(json);
    }

    private static Set<String> set(String json) {
        final Set<String> out = new HashSet<>();
        final JSONArray list = new JSONArray(json);
        for (int i = 0; i < list.length(); i++) {
            out.add(list.getString(i));
        }
        return out;
    }
}
