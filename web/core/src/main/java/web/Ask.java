package web;

import com.foobnix.ai.AiCategory;
import com.foobnix.ai.AiDoor;
import com.foobnix.ai.AiPrompts;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.BookChapters;
import com.foobnix.ai.IdeaMarks;
import com.foobnix.ai.QuoteMatcher;
import com.foobnix.ai.SideMatter;
import com.foobnix.assist.lens.LensBridge;
import com.foobnix.assist.lens.LensDoor;
import com.foobnix.assist.lens.LensIdea;
import com.foobnix.assist.lens.LensLadder;
import com.foobnix.assist.lens.LensProfile;
import com.foobnix.assist.lens.LensPrompts;
import com.foobnix.assist.pictures.PictureDoor;
import com.foobnix.assist.pictures.PictureIdea;
import com.foobnix.assist.pictures.PicturePrompts;
import com.foobnix.assist.pictures.PictureSet;
import com.foobnix.assist.pictures.PictureSource;
import com.foobnix.assist.recall.Recall;
import com.foobnix.assist.skeleton.SkeletonData;
import com.foobnix.assist.skeleton.SkeletonParts;
import com.foobnix.assist.skeleton.SkeletonPrompts;
import com.foobnix.assist.updated.UpdatedChapter;
import com.foobnix.assist.updated.UpdatedLens;
import com.foobnix.assist.updated.UpdatedNote;
import com.foobnix.assist.updated.UpdatedPrompts;
import com.foobnix.assist.xray.XrayChapter;
import com.foobnix.assist.xray.XrayIdea;
import com.foobnix.assist.xray.XrayPrompts;
import com.foobnix.assist.xray.XrayRatings;
import com.foobnix.assist.zoom.ZoomData;
import com.foobnix.assist.zoom.ZoomGoal;
import com.foobnix.assist.zoom.ZoomPrompts;
import com.foobnix.assist.zoom.ZoomText;
import com.foobnix.study.Outline;
import com.foobnix.study.SkimPack;
import com.foobnix.study.StudyAsk;
import com.foobnix.study.StudyBook;
import com.foobnix.study.StudyDoor;
import com.foobnix.study.StudyPrompts;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The requests of the phone app's AI tools, one after the other as its jobs make them ({@code AiJobs}, {@code ZoomJob},
 * {@code XrayJob}…), with its prompts and its reading of the answers. Those that work through a whole book are in
 * {@link Whole}. Nothing here knows the network or a key.
 */
final class Ask {

    /** Text of a chapter asked for its ideas at once ({@code AiJobs.IDEAS_PART_CHARS}). */
    private static final int IDEAS_PART_CHARS = 20000;
    private static final String ASSIST = "ai/assist";

    private Ask() {
    }

    static JSONObject run(String tool, Asking a) {
        switch (tool) {
            case "summary":
                return summary(a);
            case "passages":
                return passages(a);
            case "zoom":
                return zoom(a);
            case "xray":
                return xray(a);
            case "picture":
                return picture(a);
            case "updated":
                return updated(a);
            case "lens":
                return lens(a);
            case "ladder":
                return ladder(a);
            case "skeleton":
                return skeleton(a);
            case "recall":
                return recall(a);
            case "preview":
                return preview(a);
            case "check":
                return check(a);
            case "back":
                return back(a);
            case "mapChapter":
                return Whole.mapChapter(a);
            case "mapBook":
                return Whole.mapBook(a);
            case "cast":
                return Whole.cast(a);
            case "timeline":
                return Whole.timeline(a);
            default:
                throw new IllegalArgumentException(tool);
        }
    }

    // ------------------------------------------------------------------ a chapter in a page

    private static JSONObject summary(Asking a) {
        final BookChapters.Range c = a.chapter;
        final long total = BookChapters.length(a.lengths, c.from, c.to);
        if (total == 0) {
            throw new Asking.Fail("empty");
        }
        final String system = AiPrompts.summarySystem(a.language);
        final JSONObject last = Asking.step("write").put("shown", true);
        final String answer;
        if (total <= a.maxChars) {
            answer = a.ask(system, AiPrompts.chapterSummary(a.title, a.chapterTitle(), a.text(c.from, c.to)), last);
        } else {
            // too long for one request: the parts first, then their summaries into one
            final List<BookChapters.Range> parts = BookChapters.parts(Collections.singletonList(c), a.lengths, a.maxChars);
            List<String> summaries = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                final BookChapters.Range part = parts.get(i);
                summaries.add(a.ask(system, AiPrompts.partSummary(a.title, part.title, a.text(part.from, part.to)), Asking.step("part", i + 1, parts.size())));
            }
            while (summaries.size() > 1 && length(summaries) > a.maxChars) {
                final List<String> shorter = condense(a, system, summaries);
                if (shorter.size() >= summaries.size()) {
                    break;
                }
                summaries = shorter;
            }
            answer = a.ask(system, AiPrompts.joinSummaries(a.title, AiPrompts.CHAPTER_TASK, summaries), last);
        }
        final JSONObject made = new JSONObject().put("title", a.chapterTitle()).put("text", answer.trim()).put("model", a.model);
        // an answer that was cut off is shown, not kept
        return a.cut ? new JSONObject().put("cut", true).put("text", answer.trim()) : Asking.save("ai", "summary " + c.key, made);
    }

    /** Groups of summaries that fit in one request, each group summarized into one. */
    private static List<String> condense(Asking a, String system, List<String> summaries) {
        final List<List<String>> groups = new ArrayList<>();
        long size = 0;
        for (String s : summaries) {
            if (groups.isEmpty() || size + s.length() > a.maxChars) {
                groups.add(new ArrayList<>());
                size = 0;
            }
            groups.get(groups.size() - 1).add(s);
            size += s.length();
        }
        final List<String> out = new ArrayList<>();
        for (List<String> group : groups) {
            out.add(group.size() == 1 ? group.get(0) : a.ask(system, AiPrompts.joinSummaries(a.title, AiPrompts.PARTS_TASK, group), Asking.step("join")));
        }
        return out;
    }

    private static long length(List<String> texts) {
        long n = 0;
        for (String t : texts) {
            n += t.length();
        }
        return n;
    }

    /** The other levels of "Chapter in short". */
    private static JSONObject zoom(Asking a) {
        final int max = a.max(600, 40_000, 4000);
        final List<String> pages = new ArrayList<>();
        int chars = 0;
        for (int p = a.chapter.from; p < a.chapter.to && chars < max; p++) {
            pages.add(a.plain[p]);
            chars += a.plain[p].length() + 2;
        }
        final ZoomText text = ZoomText.of(pages);
        if (text.chars() < 600) {
            throw new Asking.Fail("short");
        }
        final int all = Math.max(1, a.chapter.pages());
        final int read = Math.max(1, text.pageCount());
        final ZoomGoal goal = ZoomGoal.fromJson(a.item(ZoomGoal.KEY));
        final String bookGoal = a.ai.goal == null ? "" : a.ai.goal.trim();
        final String answer = a.ask(ZoomPrompts.system(a.language, goal != null),
                ZoomPrompts.user(a.title, a.chapterTitle(), text.plain(), read < all, goal == null ? null : goal.prompt(bookGoal)), Asking.step("write"));
        final ZoomData data = ZoomData.parse(answer);
        if (data == null) {
            throw new Asking.Fail(a.cut ? "cut" : "unreadable");
        }
        data.place(text, all);
        data.title = a.chapterTitle();
        data.chars = text.chars();
        data.fullChars = read < all ? (long) text.chars() * all / read : text.chars();
        data.model = a.model;
        data.goal = goal == null ? "" : goal.id(bookGoal);
        if (goal == null) {
            data.kept.clear();
            data.squeezed.clear();
        }
        return Asking.save(ASSIST, ZoomData.key(a.chapter.key), data.toJson());
    }

    // ------------------------------------------------------------------ key passages

    private static JSONObject passages(Asking a) {
        final BookChapters.Range c = a.chapter;
        final String name = "passages " + c.key;
        final JSONObject none = new JSONObject().put("none", true);
        if (SideMatter.isSideTitle(c.title)) {
            return Asking.save("ai", name, none).put("side", true);
        }
        if (BookChapters.length(a.lengths, c.from, c.to) == 0) {
            return Asking.save("ai", name, none).put("empty", true);
        }
        final String goal = a.ai.goal == null ? "" : a.ai.goal;
        final boolean hasGoal = !goal.trim().isEmpty();
        final String system = AiPrompts.ideasSystem(hasGoal, a.language);
        final List<BookChapters.Range> parts = BookChapters.parts(Collections.singletonList(c), a.lengths, Math.min(a.maxChars, IDEAS_PART_CHARS));
        final List<List<AiPrompts.Idea>> partIdeas = new ArrayList<>();
        boolean cut = false;
        for (int i = 0; i < parts.size(); i++) {
            final BookChapters.Range part = parts.get(i);
            final AiPrompts.Ideas answer = AiPrompts.parseIdeas(a.ask(system, AiPrompts.ideas(a.title, a.chapterTitle(), a.text(part.from, part.to), goal),
                    Asking.step("ideas", i + 1, parts.size())));
            cut |= answer.cutOff || a.cut;
            final List<AiPrompts.Idea> ideas = new ArrayList<>();
            for (AiPrompts.Idea idea : answer.ideas) {
                // without a goal there is nothing to judge "apply" against
                if (idea.category != AiCategory.APPLY || hasGoal) {
                    ideas.add(idea);
                }
            }
            partIdeas.add(ideas);
        }
        final List<AiPrompts.Idea> ideas = IdeaMarks.join(partIdeas);
        final IdeaMarks.Placed placed = IdeaMarks.place(a.words, a.wordPage, ideas);
        // one more try, part by part, for the ideas none of whose quotes are in the book
        int first = 0;
        for (int k = 0; k < parts.size(); k++) {
            final List<AiPrompts.Idea> missing = IdeaMarks.unmarked(ideas.subList(first, first + partIdeas.get(k).size()), placed);
            first += partIdeas.get(k).size();
            if (!missing.isEmpty()) {
                final BookChapters.Range part = parts.get(k);
                final String answer = a.ask(AiPrompts.repairSystem(), AiPrompts.repair(a.title, a.chapterTitle(), a.text(part.from, part.to), missing),
                        Asking.step("again", k + 1, parts.size()).put("ideas", missing.size()));
                IdeaMarks.repair(placed, a.words, a.wordPage, missing, AiPrompts.parseRepair(answer));
            }
        }
        if (ideas.isEmpty()) {
            return cut ? new JSONObject().put("cut", true) : Asking.save("ai", name, none);
        }
        final AiStore.Chapter done = IdeaMarks.chapter(c.key, c.title, a.model, a.now, ideas, placed, a.wordPage, cut);
        return Asking.save("ai", name, AiDoor.json(done)).put("marked", ideas.size() - done.notLocated()).put("lost", done.notLocated()).put("cut", cut);
    }

    private static JSONObject xray(Asking a) {
        final AiStore.Chapter chapter = a.ai.chapter(a.chapter.key);
        final List<XrayIdea> ideas = chapter == null ? new ArrayList<>() : XrayChapter.ideas(chapter);
        if (ideas.isEmpty()) {
            throw new Asking.Fail("passages");
        }
        final Set<Integer> ids = new HashSet<>();
        for (XrayIdea idea : ideas) {
            ids.add(idea.id);
        }
        final XrayRatings ratings = XrayRatings.parse(a.ask(XrayPrompts.system(a.language), XrayPrompts.user(a.title, chapter.title, ideas), Asking.step("write")), ids);
        if (ratings == null) {
            throw new Asking.Fail("unreadable");
        }
        ratings.ideasTime = chapter.time;
        ratings.model = a.model;
        return Asking.save(ASSIST, "xray:" + chapter.key, ratings.toJson());
    }

    // ------------------------------------------------------------------ pictures, notes, your own terms

    private static JSONObject picture(Asking a) {
        final int max = a.max(PicturePrompts.MIN_CHARS, PicturePrompts.MAX_CHARS, 6000);
        final List<PictureIdea> ideas = PictureDoor.ideas(a.ai.chapter(a.chapter.key));
        while (ideas.size() > 1 && PicturePrompts.ideasBody(ideas).length() > max) {
            ideas.remove(ideas.size() - 1);
        }
        final PicturePrompts.Sent sent = ideas.isEmpty() ? PicturePrompts.Sent.TEXT : PicturePrompts.Sent.IDEAS;
        String body;
        if (!ideas.isEmpty()) {
            body = PicturePrompts.ideasBody(ideas);
        } else {
            // whole pages only, so every word a quote is looked for among was sent
            int to = a.chapter.from;
            while (to < a.chapter.to && (a.text(a.chapter.from, to).isEmpty() || a.text(a.chapter.from, to + 1).length() <= max)) {
                to++;
            }
            a.forget(to);
            body = a.text(a.chapter.from, to);
            if (body.length() < PicturePrompts.MIN_CHARS) {
                throw new Asking.Fail("short");
            }
            body = body.length() > max ? body.substring(0, max) : body;
        }
        final PictureSource source = ideas.isEmpty() ? PictureSource.ofText(a.words, a.wordPage, body) : PictureSource.ofIdeas(ideas, body);
        final PictureSet set = PictureSet.parse(a.ask(PicturePrompts.system(a.language, sent), PicturePrompts.user(a.title, a.chapter.title, sent, body), Asking.step("write")), source);
        if (set == null) {
            throw new Asking.Fail("unreadable");
        }
        set.title = a.chapter.title.trim();
        set.at = a.now;
        set.model = a.model;
        return Asking.save(ASSIST, PictureSet.key(a.chapter.key), set.toJson());
    }

    private static JSONObject updated(Asking a) {
        final String text = a.start(600, a.max(600, 40_000, 6000));
        final List<String> lens = UpdatedLens.fields(a.item(LensProfile.KEY));
        final UpdatedChapter made = UpdatedChapter.parse(a.ask(UpdatedPrompts.system(a.language, lens),
                UpdatedPrompts.user(a.title, a.author, 0, a.chapterTitle(), text), Asking.step("write")));
        if (made == null) {
            throw new Asking.Fail("unreadable");
        }
        made.place(a.words, a.wordPage);
        if (lens.isEmpty()) {
            // no lens was sent: nothing may pass as "in your terms"
            for (UpdatedNote n : made.notes) {
                n.terms = "";
            }
        }
        made.title = a.chapter.title.trim();
        // the phone looks its own pages up when the layout is another one, and this is never one of its
        made.layout = UpdatedChapter.layoutKey(a.in.getBoolean("fixed"), 0, 0, 0);
        made.at = a.now;
        made.model = a.model;
        made.author = a.author;
        return Asking.save(ASSIST, UpdatedChapter.key(a.chapter.key), made.toJson());
    }

    private static LensProfile profile(Asking a) {
        final LensProfile profile = LensProfile.fromJson(a.item(LensProfile.KEY));
        if (!profile.isSet()) {
            throw new Asking.Fail("lens");
        }
        return profile;
    }

    private static JSONObject lens(Asking a) {
        final LensProfile profile = profile(a);
        final LensProfile.Level level = LensProfile.Level.fromJson(a.item(LensProfile.LEVEL_KEY));
        final AiStore.Chapter stored = a.ai.chapter(a.chapter.key);
        final List<LensIdea> ideas = LensDoor.ideas(stored);
        final boolean fromIdeas = !ideas.isEmpty();
        final String user = fromIdeas ? LensPrompts.bridgeUser(a.title, a.author, a.chapter.title, ideas)
                : LensPrompts.bridgeUser(a.title, a.author, a.chapter.title, a.start(LensPrompts.MIN_CHARS, a.max(LensPrompts.MIN_CHARS, LensPrompts.MAX_CHARS, 4000)));
        final LensBridge bridge = LensBridge.parse(a.ask(LensPrompts.bridgeSystem(profile, level, a.language, fromIdeas), user, Asking.step("write")));
        if (bridge == null) {
            throw new Asking.Fail("unreadable");
        }
        if (fromIdeas) {
            bridge.attach(ideas);
            bridge.ideasTime = stored.time;
        } else {
            final QuoteMatcher.Words all = new QuoteMatcher.Words(a.words);
            for (LensBridge.Row row : bridge.rows) {
                final int[] at = row.quote.isEmpty() ? null : QuoteMatcher.locate(all, row.quote);
                // not the book's words: nothing to jump to
                row.quote = at == null ? "" : QuoteMatcher.join(a.words.subList(at[0], at[1] + 1));
                row.page = at == null ? -1 : a.wordPage.get(at[0]);
                row.id = -1;
            }
        }
        bridge.title = a.chapter.title;
        bridge.fromIdeas = fromIdeas;
        bridge.lens = profile.signature(level);
        bridge.lensName = profile.shortName();
        bridge.model = a.model;
        return Asking.save(ASSIST, LensBridge.key(a.chapter.key), bridge.toJson());
    }

    /** The four rungs of one row of a chapter's bridge; kept inside the row. */
    private static JSONObject ladder(Asking a) {
        final LensProfile profile = profile(a);
        final LensProfile.Level level = LensProfile.Level.fromJson(a.item(LensProfile.LEVEL_KEY));
        final LensBridge bridge = LensBridge.fromJson(a.item(LensBridge.key(a.chapter.key)));
        final LensBridge.Row row = bridge.rows.get(a.in.getInt("row"));
        final LensLadder ladder = LensLadder.parse(a.ask(LensPrompts.ladderSystem(profile, level, a.language),
                LensPrompts.ladderUser(a.title, a.author, bridge.title, row.idea, row.yours, row.quote), Asking.step("write")));
        if (ladder == null) {
            throw new Asking.Fail("unreadable");
        }
        row.ladder = ladder;
        return Asking.save(ASSIST, LensBridge.key(a.chapter.key), bridge.toJson());
    }

    // ------------------------------------------------------------------ the whole book

    private static JSONObject skeleton(Asking a) {
        final List<SkeletonParts.Part> parts = SkeletonParts.group(Toc.entries(a.in.getJSONArray("toc").toString()), a.plain.length);
        final List<BookChapters.Range> chapters = SkeletonParts.chapters(parts);
        if (chapters.isEmpty() || BookChapters.length(a.lengths, 0, a.plain.length) == 0) {
            throw new Asking.Fail("empty");
        }
        final String pack = SkimPack.build(chapters, a.plain, a.max(8000, 150_000, 4000));
        final SkeletonPrompts.Answer answer = SkeletonPrompts.parse(a.ask(SkeletonPrompts.system(a.language, SkeletonParts.hasGroups(parts)),
                SkeletonPrompts.user(a.title, parts, chapters, pack), Asking.step("skim")));
        if (answer.isEmpty()) {
            throw new Asking.Fail(a.cut ? "cut" : "unreadable");
        }
        return Asking.save(ASSIST, SkeletonData.KEY, SkeletonData.fromAnswer(answer, parts, chapters, a.lengths, a.model, a.now).toJson());
    }

    private static final String STUDY = "ai/study";

    /** The preview of Study mode: what each chapter is about, how to read it, and what to ask of it. */
    private static JSONObject preview(Asking a) {
        if (BookChapters.length(a.lengths, 0, a.plain.length) == 0) {
            throw new Asking.Fail("empty");
        }
        final JSONArray changed = StudyAsk.preview(a.in.optString("study"), Toc.entries(a.in.getJSONArray("toc").toString()), a.plain, a.lengths, a.title,
                a.ai.goal == null ? "" : a.ai.goal, a.language, a.model, Math.max(8000, a.maxChars - 4000), a.now, a::ask);
        if (changed == null) {
            throw new Asking.Fail(a.cut ? "cut" : "unreadable");
        }
        final JSONArray save = new JSONArray();
        for (int i = 0; i < changed.length(); i++) {
            save.put(new JSONArray().put(STUDY).put(changed.getJSONArray(i).get(0)).put(changed.getJSONArray(i).get(1)));
        }
        return new JSONObject().put("save", save);
    }

    /** A studied chapter: the reader's answers checked, and its part of the outline. */
    private static JSONObject check(Asking a) {
        if (BookChapters.length(a.lengths, a.chapter.from, a.chapter.to) == 0) {
            throw new Asking.Fail("empty");
        }
        final JSONObject made = StudyAsk.check(a.in.getString("study"), a.chapter, a.chapterTitle(), a.plain, a.lengths, a.words, a.wordPage, a.title, a.ai,
                strings(a.in.getJSONArray("answers")), a.in.getString("said"), strings(a.in.getJSONArray("marks")), a.language, a.model, a.maxChars, a.now, a::ask);
        if (made == null) {
            throw new Asking.Fail(a.cut ? "cut" : "unreadable");
        }
        return Asking.save(STUDY, a.chapter.key, made);
    }

    /** What the reader still remembers of a book they studied, against its outline. Shown, not kept. */
    private static JSONObject back(Asking a) {
        final StudyBook book = StudyDoor.book(a.in.getString("study"));
        final String outline = Outline.toMarkdown(Outline.build(a.title, book, new HashMap<>()));
        return new JSONObject().put("text", a.ask(StudyPrompts.recallSystem(a.language), StudyPrompts.recall(a.title, outline, a.in.getString("said")),
                Asking.step("check").put("shown", true)).trim());
    }

    private static List<String> strings(JSONArray list) {
        final List<String> out = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            out.add(list.getString(i));
        }
        return out;
    }

    // ------------------------------------------------------------------ remember

    /** What the reader wrote from memory, checked against the chapter's key ideas. */
    private static JSONObject recall(Asking a) {
        final Recall.Attempt before = Recall.Attempt.fromJson(a.item(Recall.key(a.chapter.key)));
        final List<Recall.Idea> passages = ideas(a.ai.chapter(a.chapter.key));
        final List<Recall.Idea> known = new ArrayList<>(passages);
        if (known.isEmpty() && before != null) {
            for (Recall.Idea i : before.ideas) {
                final Recall.Idea copy = i.copy();
                copy.state = "";
                known.add(copy);
            }
        }
        final String text = known.isEmpty() ? a.start(Recall.MIN_CHARS, a.max(Recall.MIN_CHARS, Recall.MAX_CHARS, 4000)) : null;
        final String said = a.in.getString("said");
        final Recall.Check check = Recall.parseCheck(a.ask(Recall.checkSystem(a.language, text == null),
                Recall.checkUser(a.title, a.chapterTitle(), known, text, said), Asking.step("check")), known);
        if (check == null) {
            throw new Asking.Fail("unreadable");
        }
        if (text != null) {
            Recall.place(check.ideas, a.words, a.wordPage);
        }
        return Asking.save(ASSIST, Recall.key(a.chapter.key), Recall.attempt(before, a.chapter.title, a.now, a.in.getInt("expected"), said, false,
                0, check, !passages.isEmpty()).toJson());
    }

    /** The key ideas of a chapter from its key passages ({@code RecallChapter.fromPassages}). */
    private static List<Recall.Idea> ideas(AiStore.Chapter chapter) {
        final List<Recall.Idea> all = new ArrayList<>();
        for (AiStore.Idea idea : chapter == null ? new ArrayList<AiStore.Idea>() : chapter.ideas) {
            if (idea.text == null || idea.text.trim().isEmpty()) {
                continue;
            }
            final Recall.Idea i = new Recall.Idea(idea.id, idea.text);
            i.parent = idea.parent;
            final List<AiStore.Quote> marks = new ArrayList<>(chapter.quotes);
            marks.addAll(chapter.paragraphs);
            marks.removeIf(q -> q.idea != idea.id || q.text == null);
            marks.sort((x, y) -> Integer.compare(x.page, y.page));
            for (AiStore.Quote q : marks) {
                i.add(q.text, q.page);
            }
            if (i.quotes.isEmpty() && idea.page >= 0) {
                i.quotes.add("");
                i.pages.add(idea.page);
            }
            all.add(i);
        }
        return Recall.keyIdeas(all);
    }
}
