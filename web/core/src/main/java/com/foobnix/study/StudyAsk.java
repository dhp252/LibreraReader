package com.foobnix.study;

import com.foobnix.ai.AiPrompts;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.BookChapters;
import com.foobnix.ai.QuoteMatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The requests of Study mode as the phone's {@code StudyJobs} makes them, for the web app. */
public final class StudyAsk {

    /** Asks the AI: system, user, what to tell the reader meanwhile. */
    public interface Asker {
        String ask(String system, String user, JSONObject step);
    }

    private StudyAsk() {
    }

    // ------------------------------------------------------------------ the preview

    /**
     * The skim of the book and what the model says of each chapter, joined with the study the book has
     * ({@code StudyJobs.PreviewJob}).
     *
     * @return what changed of {@code ai/study/<book>.json}: [[name, entry], …], an entry {del: true} goes; null when the answer cannot be read
     */
    public static JSONArray preview(String study, List<BookChapters.Entry> toc, String[] plain, int[] lengths, String title, String goal,
                                    String language, String model, int budget, long now, Asker asker) {
        final Set<String> split = StudyChapters.longParts(toc, plain.length, lengths);
        final List<BookChapters.Range> chapters = StudyChapters.cut(toc, plain.length, split);
        final StudyPrompts.Preview preview = StudyPrompts.parsePreview(asker.ask(StudyPrompts.previewSystem(language),
                StudyPrompts.preview(title, goal, SkimPack.build(chapters, plain, budget)), new JSONObject().put("does", "skim")));
        if (preview.chapters.isEmpty()) {
            return null;
        }
        final StudyBook book = StudyDoor.book(study);
        final Map<String, String> before = entries(book);
        apply(book, preview, chapters, lengths, split, goal, model, now);
        final JSONArray out = new JSONArray();
        final Map<String, String> after = entries(book);
        for (Map.Entry<String, String> e : after.entrySet()) {
            if (!e.getValue().equals(before.get(e.getKey()))) {
                out.put(new JSONArray().put(e.getKey()).put(new JSONObject(e.getValue())));
            }
        }
        for (String key : before.keySet()) {
            if (!after.containsKey(key)) {
                out.put(new JSONArray().put(key).put(new JSONObject().put("del", true)));
            }
        }
        return out;
    }

    private static Map<String, String> entries(StudyBook book) {
        final Map<String, String> out = new LinkedHashMap<>();
        out.put(StudyBook.BOOK, book.bookJson().toString());
        for (StudyBook.Chapter c : book.chapters.values()) {
            out.put(c.key, c.toJson().toString());
        }
        return out;
    }

    /** {@code StudyJobs.apply}: labels the reader set, and the questions of chapters already answered, stay. */
    private static void apply(StudyBook b, StudyPrompts.Preview preview, List<BookChapters.Range> chapters, int[] lengths,
                              Set<String> split, String goal, String model, long now) {
        b.on = true;
        b.thesis = preview.thesis;
        b.goal = goal;
        b.model = model;
        b.previewed = now;
        b.split.clear();
        b.split.addAll(split);
        final Set<String> keys = new HashSet<>();
        for (int i = 0; i < chapters.size(); i++) {
            final BookChapters.Range range = chapters.get(i);
            if (StudyChapters.isOutside(range)) {
                continue;
            }
            keys.add(range.key);
            final StudyBook.Chapter c = b.chapterOrNew(range.key);
            c.title = range.title;
            c.index = i;
            c.from = range.from;
            c.to = range.to;
            c.chars = BookChapters.length(lengths, range.from, range.to);
            final StudyPrompts.Planned planned = preview.chapters.get(i);
            if (planned == null) {
                continue;
            }
            c.line = planned.line;
            if (!c.labelMine) {
                c.label = planned.label;
            }
            c.reason = planned.reason;
            if (c.checked == 0 && !c.hasAnswers() && !planned.questions.isEmpty()) {
                c.questions.clear();
                c.questions.addAll(planned.questions);
            }
        }
        for (StudyBook.Chapter c : new ArrayList<>(b.chapters.values())) {
            if (!keys.contains(c.key) && c.checked == 0 && !c.hasAnswers()) {
                b.chapters.remove(c.key);
            }
        }
    }

    // ------------------------------------------------------------------ the check of a chapter

    /** The chapters of a studied book as it is laid out here: [[from, to, title, key], …]. */
    public static JSONArray chapters(String study, List<BookChapters.Entry> toc, int pages) {
        final StudyBook book = StudyDoor.book(study);
        final JSONArray out = new JSONArray();
        for (BookChapters.Range r : StudyChapters.cut(toc, pages, new LinkedHashSet<>(book.split))) {
            if (!StudyChapters.isOutside(r) && book.chapter(r.key) != null) {
                out.put(new JSONArray().put(r.from).put(r.to).put(r.title).put(r.key));
            }
        }
        return out;
    }

    /**
     * The reader's answers checked, and the chapter as a branch of the outline ({@code StudyJobs.CheckJob}).
     *
     * @param marks the reader's marks in the chapter, as the request lists them
     * @return the chapter's new entry; null when the answer cannot be read
     */
    public static JSONObject check(String study, BookChapters.Range range, String chapterTitle, String[] plain, int[] lengths, List<String> words,
                                   List<Integer> wordPage, String title, AiStore.Book ai, List<String> answers, String recall, List<String> marks,
                                   String language, String model, int maxChars, long now, Asker asker) {
        final StudyBook.Chapter c = StudyDoor.book(study).chapter(range.key);
        final String goal = ai.goal == null ? "" : ai.goal;
        final List<String> passages = new ArrayList<>();
        final List<String> ideas = new ArrayList<>();
        final QuoteMatcher.Words all = new QuoteMatcher.Words(words);
        for (AiStore.Chapter chapter : ai.highlights) {
            // a long part is studied by its chapters, but its passages are kept under the part
            final boolean own = chapter.key.equals(range.key);
            if (own || range.key.startsWith(chapter.key + "/")) {
                for (AiStore.Quote q : chapter.quotes) {
                    if (passages.size() < 60 && QuoteMatcher.locate(all, q.text) != null) {
                        passages.add("[" + q.category.code + "] " + q.text);
                    }
                }
            }
            for (AiStore.Idea idea : own ? chapter.ideas : new ArrayList<AiStore.Idea>()) {
                ideas.add("[" + idea.category.code + "] " + idea.text);
            }
        }
        final int room = Math.max(8000, maxChars - 8000);
        final boolean summarized = BookChapters.length(lengths, range.from, range.to) > room;
        final StringBuilder text = new StringBuilder();
        if (!summarized) {
            text.append(join(plain, range.from, range.to));
        } else {
            final List<BookChapters.Range> parts = BookChapters.parts(Collections.singletonList(range), lengths, room);
            for (int i = 0; i < parts.size(); i++) {
                final BookChapters.Range part = parts.get(i);
                text.append("<part n=\"").append(i + 1).append("\">\n")
                        .append(asker.ask(AiPrompts.summarySystem(language), AiPrompts.partSummary(title, part.title, join(plain, part.from, part.to)),
                                new JSONObject().put("does", "part").put("n", i + 1).put("of", parts.size())))
                        .append("\n</part>\n");
            }
        }
        final StudyPrompts.Check check = StudyPrompts.parseCheck(asker.ask(StudyPrompts.checkSystem(language, !goal.trim().isEmpty()),
                StudyPrompts.check(title, chapterTitle, goal, text.toString(), summarized, c.questions, answers, recall, marks, passages, ideas),
                new JSONObject().put("does", "check").put("shown", true)));
        if (check.items.isEmpty() && check.branch.isEmpty() && check.feedback.isEmpty()) {
            return null;
        }
        place(check, words, wordPage);
        c.answers.clear();
        c.answers.addAll(answers);
        c.recall = recall;
        if (c.hasAnswers()) {
            final StudyBook.Feedback f = new StudyBook.Feedback();
            f.items.addAll(check.items);
            f.text = check.feedback;
            f.recall = check.recall;
            f.model = model;
            f.time = now;
            c.feedback = f;
        }
        if (!check.branch.isEmpty()) {
            c.branch.clear();
            c.branch.addAll(check.branch);
        }
        c.checked = now;
        if (c.afterShown == 0) {
            c.afterShown = now;
        }
        return c.toJson();
    }

    private static String join(String[] plain, int from, int to) {
        final List<String> pages = new ArrayList<>();
        for (int p = from; p < to; p++) {
            if (!plain[p].isEmpty()) {
                pages.add(plain[p]);
            }
        }
        return String.join("\n\n", pages);
    }

    /** The quotes of a check found in the chapter: the book's own words and their page. */
    private static void place(StudyPrompts.Check check, List<String> words, List<Integer> wordPage) {
        final List<StudyBook.Item> items = new ArrayList<>();
        final List<StudyBook.Node> nodes = new ArrayList<>();
        final List<String> quotes = new ArrayList<>();
        for (StudyBook.Item item : check.items) {
            if (item.quote != null && !item.quote.isEmpty()) {
                items.add(item);
                quotes.add(item.quote);
            }
        }
        collect(check.branch, nodes, quotes);
        if (quotes.isEmpty()) {
            return;
        }
        for (QuoteMatcher.Found f : QuoteMatcher.locateAll(words, quotes)) {
            final int page = wordPage.get(f.firstWord);
            if (f.quote < items.size()) {
                items.get(f.quote).quote = f.text;
                items.get(f.quote).page = page;
            } else {
                nodes.get(f.quote - items.size()).quote = f.text;
                nodes.get(f.quote - items.size()).page = page;
            }
        }
    }

    private static void collect(List<StudyBook.Node> from, List<StudyBook.Node> nodes, List<String> quotes) {
        for (StudyBook.Node n : from) {
            if (n.quote != null && !n.quote.isEmpty()) {
                nodes.add(n);
                quotes.add(n.quote);
            }
            collect(n.kids, nodes, quotes);
        }
    }
}
