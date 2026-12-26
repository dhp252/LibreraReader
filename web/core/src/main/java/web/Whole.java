package web;

import com.foobnix.ai.AiDoor;
import com.foobnix.ai.AiPrompts;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.BookChapters;
import com.foobnix.ai.SideMatter;
import com.foobnix.assist.fiction.FictionBlocks;
import com.foobnix.assist.fiction.FictionCast;
import com.foobnix.assist.fiction.FictionChapters;
import com.foobnix.assist.fiction.FictionMark;
import com.foobnix.assist.fiction.FictionPrompts;
import com.foobnix.assist.fiction.FictionQuotes;
import com.foobnix.assist.fiction.FictionShield;
import com.foobnix.assist.fiction.FictionTimeline;
import com.foobnix.bookmap.MapBook;
import com.foobnix.bookmap.MapData;
import com.foobnix.bookmap.MapDoor;
import com.foobnix.bookmap.MapPlace;
import com.foobnix.bookmap.MapPrompts;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The long work on a whole book, a step at a time, as the phone's jobs do it ({@code HighlightJob}, {@code MapJob},
 * {@code FictionJob}): which chapters are left, and the requests of one step. What a step made is kept before the next
 * one begins, so a run that was stopped goes on where it was. Its key passages are those of {@link Ask}.
 */
final class Whole {

    private static final String ASSIST = "ai/assist";
    private static final String MAP = "ai/map";

    private Whole() {
    }

    // ------------------------------------------------------------------ what is left

    /**
     * The key passages of each chapter: [state, ideas, noted], where the state is "side" (contents, index…: never asked
     * about), "done", "none" (it has nothing to mark) or "todo". The phone notes a side chapter as one with nothing to mark.
     *
     * @param chapters [[title, key], …]
     * @param since    not 0: what was made before this time is made again
     */
    static JSONArray marks(String ai, String chapters, long since) {
        final AiStore.Book book = AiDoor.book(ai);
        final JSONArray all = new JSONArray(chapters);
        final JSONArray out = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            final JSONArray c = all.getJSONArray(i);
            final AiStore.Chapter had = book.chapter(c.getString(1));
            final int ideas = had == null ? 0 : had.ideas.size();
            final boolean old = since > 0 && (had == null || had.time < since);
            final String state = SideMatter.isSideTitle(c.getString(0)) ? "side" : old || !book.isDone(c.getString(1)) ? "todo" : ideas > 0 ? "done" : "none";
            out.put(new JSONArray().put(state).put(ideas).put(book.isDone(c.getString(1))));
        }
        return out;
    }

    /** The phone keeps a chapter also when its answer could not be read, or ended before its first moment. */
    private static boolean unread(MapBook.Chapter c) {
        return c.cutOff && c.moments.isEmpty() && c.dropped == 0;
    }

    /** The book map of each chapter in the same way, and of the whole book: {chapters, moments, dropped, book: it was drawn, update: chapters changed since}. */
    static JSONObject mapped(String map, String chapters) {
        final MapBook book = MapDoor.book(map);
        final JSONArray all = new JSONArray(chapters);
        final JSONArray states = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            final JSONArray c = all.getJSONArray(i);
            final MapBook.Chapter had = book.chapter(c.getString(1));
            final int moments = had == null ? 0 : had.moments.size();
            states.put(new JSONArray().put(SideMatter.isSideTitle(c.getString(0)) ? "side" : had == null || unread(had) ? "todo" : moments > 0 ? "done" : "none").put(moments));
        }
        return new JSONObject().put("chapters", states).put("moments", MapData.moments(book)).put("dropped", MapData.dropped(book))
                .put("book", book.hasBook()).put("update", MapData.needsUpdate(book));
    }

    /**
     * The pages a request for "Who's who" may read now: [from, end], the first and the one after the last; the same twice when there is nothing new.
     *
     * @param item what is stored of it, or empty
     * @param page the first page the reader shows, of so many
     */
    static JSONArray unread(int pages, String item, int page, int of, long since) {
        final JSONObject had = item.isEmpty() ? null : new JSONObject(item);
        // where it stops is written in the same way by both of its tools
        final FictionShield.Window w = FictionShield.window(old(had, since) ? 0 : FictionCast.fromJson(had).mark.endIn(pages), page, of, pages);
        return new JSONArray().put(w.from).put(w.end);
    }

    private static boolean old(JSONObject item, long since) {
        return item == null || since > 0 && item.optLong("t") < since;
    }

    // ------------------------------------------------------------------ the book map

    /** One chapter: its threads and moments, from its text or from the ideas of its key passages. */
    static JSONObject mapChapter(Asking a) {
        final BookChapters.Range r = a.chapter;
        final AiStore.Chapter marked = a.ai.chapter(r.key);
        final boolean fromIdeas = a.in.optBoolean("fromIdeas") && marked != null && !marked.ideas.isEmpty();
        final long chars = BookChapters.length(a.lengths, r.from, r.to);
        final String title = a.chapterTitle();
        final MapPrompts.Extract extract = new MapPrompts.Extract();
        List<MapPrompts.Draft> drafts = Collections.emptyList();
        if (chars > 0 && fromIdeas) {
            add(extract, MapPrompts.parseIdeas(a.ask(MapPrompts.ideasSystem(a.language), MapPrompts.ideas(a.title, title, marked.ideas), Asking.step("map", 1, 1))), a);
            drafts = MapPlace.fromIdeas(marked, extract.moments);
        } else if (chars > 0) {
            final List<BookChapters.Range> parts = BookChapters.parts(Collections.singletonList(r), a.lengths, MapDoor.partChars(a.maxChars));
            for (int k = 0; k < parts.size(); k++) {
                final BookChapters.Range part = parts.get(k);
                add(extract, MapPrompts.parseChapter(a.ask(MapPrompts.chapterSystem(a.language),
                        MapPrompts.chapter(a.title, title, k + 1, parts.size(), a.text(part.from, part.to)), Asking.step("map", k + 1, parts.size()))), a);
            }
            drafts = extract.moments;
        }
        if (extract.cutOff && drafts.isEmpty()) {
            return new JSONObject().put("cut", true); // it could not be read, or ended too early: not kept, like key passages
        }
        final MapPlace.Placed placed = MapPlace.place(a.words, a.wordPage, drafts);
        final MapBook.Chapter c = new MapBook().chapterOrNew(r.key);
        c.n = a.in.getInt("n");
        c.title = title;
        c.from = r.from;
        c.to = r.to;
        c.chars = chars;
        c.source = fromIdeas ? MapBook.IDEAS : MapBook.OWN;
        c.model = a.model;
        c.cutOff = extract.cutOff;
        c.noText = chars == 0;
        c.dropped = placed.dropped;
        c.threads.addAll(extract.threads);
        c.moments.addAll(placed.moments);
        return Asking.save(MAP, r.key, MapDoor.json(c)).put("marked", placed.moments.size()).put("lost", placed.dropped).put("cut", extract.cutOff).put("empty", chars == 0);
    }

    private static void add(MapPrompts.Extract to, MapPrompts.Extract part, Asking a) {
        part.cutOff |= a.cut;
        to.add(part);
    }

    /** The whole book, from its chapters: what runs through them and how their moments are linked. */
    static JSONObject mapBook(Asking a) {
        final MapBook book = MapDoor.book(a.in.optString("map"));
        final JSONArray save = new JSONArray();
        final List<MapBook.Chapter> chapters = new ArrayList<>();
        boolean noText = false;
        for (MapBook.Chapter c : book.ordered()) {
            // moments a map got before in an index or a page of thanks go
            if (!c.moments.isEmpty() && SideMatter.isSideTitle(c.title)) {
                c.moments.clear();
                c.threads.clear();
                save.put(new JSONArray().put(MAP).put(c.key).put(MapDoor.json(c)));
            }
            if (!c.moments.isEmpty()) {
                chapters.add(c);
            }
            noText |= c.noText;
        }
        if (chapters.isEmpty()) {
            throw new Asking.Fail(noText ? "empty" : "moments");
        }
        final MapPrompts.Plan plan = MapPrompts.parseBook(a.ask(MapPrompts.bookSystem(a.language), MapPrompts.book(a.title, chapters, a.maxChars), Asking.step("draw")));
        if (plan == null) {
            throw new Asking.Fail(a.cut ? "cut" : "unreadable");
        }
        final MapBook made = new MapBook();
        made.premise = plan.premise;
        made.lanes.addAll(plan.lanes);
        made.arcs.addAll(plan.arcs);
        made.key.addAll(plan.key);
        for (MapBook.Chapter c : chapters) {
            made.seen.add(c.key);
        }
        made.model = a.model;
        return new JSONObject().put("save", save.put(new JSONArray().put(MAP).put(MapBook.BOOK).put(MapDoor.json(made))));
    }

    // ------------------------------------------------------------------ who's who

    /** The people met in the next part of the text the reader has read. */
    static JSONObject cast(Asking a) {
        final JSONObject item = a.item(FictionCast.KEY);
        final FictionCast cast = old(item, since(a)) ? new FictionCast() : FictionCast.fromJson(item);
        final Part p = new Part(a, cast.mark);
        if (p.block == null) {
            if (cast.isEmpty()) {
                return p.nothingNew(null, null);
            }
            cast.mark = FictionMark.at(p.chapters, p.window.end);
            return p.nothingNew(FictionCast.KEY, cast.toJson());
        }
        final boolean update = !cast.mark.isEmpty();
        final String answer = a.ask(FictionPrompts.castSystem(a.language, update) + "\n" + AiPrompts.SIDE_MATTER,
                FictionPrompts.castUser(a.title, update ? cast : null, p.n, p.of, p.text(a)), p.step("people"));
        final FictionCast parsed = FictionCast.parse(answer, p.chapters, FictionChapters.n(p.block.firstChapter()), FictionChapters.n(p.block.lastChapter()));
        if (parsed == null) {
            throw new Asking.Fail(a.cut ? "cut" : "unreadable");
        }
        if (!parsed.story && cast.isEmpty()) {
            throw new Asking.Fail("story");
        }
        cast.merge(parsed);
        if (cast.isEmpty() && p.isLast()) {
            throw new Asking.Fail("nobody");
        }
        cast.mark = FictionMark.at(p.chapters, p.end());
        cast.model = a.model;
        return p.made(FictionCast.KEY, cast.toJson());
    }

    /** What has happened in the next part of the text the reader has read. */
    static JSONObject timeline(Asking a) {
        final JSONObject item = a.item(FictionTimeline.KEY);
        final FictionTimeline timeline = old(item, since(a)) ? new FictionTimeline() : FictionTimeline.fromJson(item);
        // the pages of its quotes, in the layout the text is read in now
        timeline.rescale(timeline.mark.pages, a.plain.length);
        final Part p = new Part(a, timeline.mark);
        if (p.block == null) {
            if (timeline.isEmpty()) {
                return p.nothingNew(null, null);
            }
            timeline.mark = FictionMark.at(p.chapters, p.window.end);
            return p.nothingNew(FictionTimeline.KEY, timeline.toJson());
        }
        final boolean update = !timeline.mark.isEmpty();
        final String answer = a.ask(FictionPrompts.timelineSystem(a.language, update) + "\n" + AiPrompts.SIDE_MATTER,
                FictionPrompts.timelineUser(a.title, names(a, p), update ? timeline : null, p.n, p.of, p.text(a)), p.step("story"));
        final FictionTimeline parsed = FictionTimeline.parse(answer, p.chapters, FictionChapters.n(p.block.lastChapter()));
        if (parsed == null) {
            throw new Asking.Fail(a.cut ? "cut" : "unreadable");
        }
        if (!parsed.story && timeline.isEmpty()) {
            throw new Asking.Fail("story");
        }
        // a quote counts only when the pages that were sent hold it
        new FictionQuotes(a.plain, p.block.from(), p.block.to()).check(parsed);
        timeline.merge(parsed);
        if (timeline.isEmpty() && p.isLast()) {
            throw new Asking.Fail("nobody");
        }
        timeline.mark = FictionMark.at(p.chapters, p.end());
        timeline.model = a.model;
        return p.made(FictionTimeline.KEY, timeline.toJson());
    }

    private static long since(Asking a) {
        return a.in.optLong("since");
    }

    /** The names the request may carry: none from a who's who that knows more than the reader has read. */
    private static List<String> names(Asking a, Part p) {
        final FictionCast cast = FictionCast.fromJson(a.item(FictionCast.KEY));
        return cast.isEmpty() || cast.mark.endIn(a.plain.length) > p.window.end ? new ArrayList<>() : FictionPrompts.names(cast, p.chapters, p.block.lastChapter());
    }

    /** The text between what is known and the reader's page, and the first block of it, which is the n-th of this run. */
    private static final class Part {
        final FictionChapters chapters;
        final FictionShield.Window window;
        /** Null when there is no new text. */
        final FictionBlocks.Block block;
        final int n;
        final int of;

        Part(Asking a, FictionMark mark) {
            final int pages = a.plain.length;
            chapters = FictionChapters.of(Toc.entries(a.in.getJSONArray("toc").toString()), pages);
            // the one place the pages to read are decided
            window = FictionShield.window(mark.endIn(pages), FictionShield.ticket(a.in.getInt("page"), a.in.getInt("of")), pages);
            if (window.end <= 0) {
                throw new Asking.Fail("page");
            }
            final List<FictionBlocks.Block> blocks = FictionBlocks.blocks(chapters, window, a.lengths, FictionPrompts.cap(a.maxChars));
            if (blocks.isEmpty() && window.from == 0) {
                throw new Asking.Fail("empty");
            }
            block = blocks.isEmpty() ? null : blocks.get(0);
            n = a.in.optInt("done") + 1;
            of = n - 1 + blocks.size();
        }

        boolean isLast() {
            return n == of;
        }

        /** The first page that was not read. */
        int end() {
            return isLast() ? window.end : block.to();
        }

        String text(Asking a) {
            return FictionBlocks.text(chapters, window, block, a.plain);
        }

        JSONObject step(String does) {
            return Asking.step(does, n, of).put("where", chapters.range(block.firstChapter(), block.lastChapter()));
        }

        JSONObject made(String key, JSONObject item) {
            return Asking.save(ASSIST, key, item).put("more", !isLast());
        }

        /** What is stored now also stands for the reader's page. */
        JSONObject nothingNew(String key, JSONObject item) {
            return (key == null || window.isEmpty() ? new JSONObject() : Asking.save(ASSIST, key, item)).put("same", true);
        }
    }
}
