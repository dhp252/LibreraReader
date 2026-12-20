package com.foobnix.annotation;

import com.foobnix.ai.AiCategory;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.BookChapters;
import com.foobnix.assist.skeleton.SkeletonModel;
import com.foobnix.bookmap.MapBook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The AI results of a book as Markdown, for the notes export ({@link MarksExport}): ready to paste
 * into Obsidian or a knowledge vault and distil into notes. {@link #top} goes under the title (the
 * whole-book summary, the skeleton); {@link #bottom} goes after the reader's own marks (every idea of
 * each chapter in reading order, nested under the idea it supports, with its key sentences as quotes
 * and the chapter's stored summary; then the book map: premise, threads, key moments, links, and
 * each chapter's moments). Sections with nothing in them are left out. No Android here.
 * <p>
 * DHP 2026-12-17: "export or save the mark or the important idea, like for example the bookmap or
 * the skeleton. As a markdown file that later can be copied into things like Obsidian".
 */
public final class AiMarkdown {

    /** The category names as the app shows them ("Main idea"). */
    public interface Names {
        String category(AiCategory category);
    }

    /** A chapter in reading order, as the current layout counts it: its stored key and title. */
    public static final class Chapter {
        public final String key;
        public final String title;

        public Chapter(String key, String title) {
            this.key = key == null ? "" : key;
            this.title = title == null ? "" : title.trim();
        }
    }

    private AiMarkdown() {
    }

    /** The whole-book summary and the skeleton; empty when the book has neither. */
    public static String top(AiStore.Book ai, SkeletonModel skeleton) {
        final StringBuilder md = new StringBuilder();
        final AiStore.Summary book = ai == null ? null : ai.summary(AiStore.BOOK);
        if (book != null && !isBlank(book.text)) {
            md.append("\n## Book in short\n\n").append(trimLines(book.text)).append('\n');
        }
        if (skeleton != null) {
            skeleton(md, skeleton);
        }
        return md.toString();
    }

    /** Every idea of each chapter, then the book map; empty when the book has neither. */
    public static String bottom(AiStore.Book ai, List<Chapter> order, MapBook map, Names names) {
        final StringBuilder md = new StringBuilder();
        if (ai != null) {
            ideas(md, ai, order == null ? Collections.<Chapter>emptyList() : order, names);
        }
        if (map != null && !map.isEmpty()) {
            map(md, map);
        }
        return md.toString();
    }

    // --- the skeleton ---

    private static void skeleton(StringBuilder md, SkeletonModel m) {
        if (isBlank(m.line) && isBlank(m.paragraph) && m.parts.isEmpty()) {
            return;
        }
        md.append("\n## Skeleton\n");
        if (!isBlank(m.line)) {
            md.append("\n**").append(oneLine(m.line)).append("**\n");
        }
        if (!isBlank(m.paragraph) && !m.paragraph.trim().equals(m.line == null ? "" : m.line.trim())) {
            md.append('\n').append(trimLines(m.paragraph)).append('\n');
        }
        if (!isBlank(m.note)) {
            md.append("\n*").append(oneLine(m.note)).append("*\n");
        }
        if (m.totals != null && !m.totals.isEmpty()) {
            md.append('\n').append(oneLine(join(m.totals, " · "))).append('\n');
        }
        if (m.parts.isEmpty()) {
            return;
        }
        md.append('\n');
        for (SkeletonModel.PartView p : m.parts) {
            md.append("- **").append(oneLine(nameOf(p.title, p.from))).append("**");
            line(md, p.line);
            flags(md, p.conclusion, p.optional);
            md.append('\n');
            if (m.grouped && p.chapterCount > 0) {
                for (SkeletonModel.ChapterView c : p.chapters) {
                    md.append("  - ").append(oneLine(nameOf(c.title, c.from)));
                    line(md, c.line);
                    md.append('\n');
                }
            }
        }
    }

    private static void line(StringBuilder md, String line) {
        if (!isBlank(line)) {
            md.append(" — ").append(oneLine(line));
        }
    }

    private static void flags(StringBuilder md, boolean conclusion, boolean optional) {
        if (conclusion) {
            md.append(" *(conclusion)*");
        } else if (optional) {
            md.append(" *(optional background)*");
        }
    }

    // --- ideas by chapter ---

    private static void ideas(StringBuilder md, AiStore.Book ai, List<Chapter> order, Names names) {
        final Map<String, AiStore.Chapter> marked = new HashMap<>();
        for (AiStore.Chapter c : ai.highlights) {
            if (!c.ideas.isEmpty() || !c.quotes.isEmpty()) {
                marked.put(c.key, c);
            }
        }
        final Map<String, AiStore.Summary> summaries = new HashMap<>();
        for (AiStore.Summary s : ai.summaries) {
            if (!AiStore.BOOK.equals(s.key) && !isBlank(s.text)) {
                summaries.put(s.key, s);
            }
        }
        // the book's order first, then what this layout does not know, as stored
        final Set<String> keys = new LinkedHashSet<>();
        final Map<String, String> titles = new HashMap<>();
        for (Chapter c : order) {
            if (marked.containsKey(c.key) || summaries.containsKey(c.key)) {
                keys.add(c.key);
                titles.put(c.key, c.title);
            }
        }
        for (AiStore.Chapter c : ai.highlights) {
            if (marked.containsKey(c.key)) {
                keys.add(c.key);
            }
        }
        for (AiStore.Summary s : ai.summaries) {
            if (summaries.containsKey(s.key)) {
                keys.add(s.key);
            }
        }
        if (keys.isEmpty()) {
            return;
        }
        md.append("\n## Ideas by chapter\n");
        for (String key : keys) {
            final AiStore.Chapter c = marked.get(key);
            final AiStore.Summary s = summaries.get(key);
            String title = titles.get(key);
            if (isBlank(title)) {
                title = c != null && !isBlank(c.title) ? c.title : s != null && !isBlank(s.title) ? s.title : untitled(key);
            }
            md.append("\n### ").append(oneLine(title)).append('\n');
            if (s != null) {
                md.append("\n**In short:** ").append(oneLine(s.text)).append('\n');
            }
            if (c == null) {
                continue;
            }
            if (!c.ideas.isEmpty()) {
                md.append('\n');
                chapterIdeas(md, c, names);
            } else {
                // key passages from before ideas: the sentences, each with its category
                for (AiStore.Quote q : c.quotes) {
                    md.append('\n');
                    quote(md, q.text, "");
                    md.append("\np. ").append(q.page + 1).append(" · ").append(label(q.category, names)).append('\n');
                }
            }
            if (c.incomplete) {
                md.append("\n*The AI's answer was cut off: some ideas of this chapter are missing.*\n");
            }
        }
    }

    /** The chapter's ideas as a nested list: each under the idea it supports, its key sentences below it. */
    private static void chapterIdeas(StringBuilder md, AiStore.Chapter c, Names names) {
        final Map<Integer, List<AiStore.Idea>> children = new HashMap<>();
        final Set<Integer> ids = new LinkedHashSet<>();
        for (AiStore.Idea idea : c.ideas) {
            ids.add(idea.id);
        }
        final List<AiStore.Idea> roots = new ArrayList<>();
        for (AiStore.Idea idea : c.ideas) {
            if (idea.parent >= 0 && idea.parent != idea.id && ids.contains(idea.parent)) {
                List<AiStore.Idea> list = children.get(idea.parent);
                if (list == null) {
                    list = new ArrayList<>();
                    children.put(idea.parent, list);
                }
                list.add(idea);
            } else {
                roots.add(idea);
            }
        }
        final Map<Integer, List<String>> sentences = new HashMap<>();
        for (AiStore.Quote q : c.quotes) {
            if (q.idea >= 0 && !isBlank(q.text)) {
                List<String> list = sentences.get(q.idea);
                if (list == null) {
                    list = new ArrayList<>();
                    sentences.put(q.idea, list);
                }
                list.add(q.text);
            }
        }
        final Set<Integer> written = new LinkedHashSet<>();
        for (AiStore.Idea idea : roots) {
            idea(md, idea, 0, children, sentences, names, written);
        }
        // ideas whose parents form a loop are under no root: listed at the top level
        for (AiStore.Idea idea : c.ideas) {
            if (!written.contains(idea.id)) {
                idea(md, idea, 0, children, sentences, names, written);
            }
        }
    }

    private static void idea(StringBuilder md, AiStore.Idea idea, int depth, Map<Integer, List<AiStore.Idea>> children,
                             Map<Integer, List<String>> sentences, Names names, Set<Integer> written) {
        if (!written.add(idea.id)) {
            return;
        }
        final String indent = spaces(depth * 2);
        md.append(indent).append("- **").append(label(idea.category, names)).append(":** ").append(oneLine(idea.text));
        if (idea.page >= 0) {
            md.append(" (p. ").append(idea.page + 1).append(')');
        }
        if (!idea.marked) {
            md.append(" *(not found in the text)*");
        }
        md.append('\n');
        final List<String> said = sentences.get(idea.id);
        if (said != null) {
            for (String s : said) {
                quote(md, s, spaces(depth * 2 + 2));
            }
        }
        final List<AiStore.Idea> under = children.get(idea.id);
        if (under != null) {
            for (AiStore.Idea child : under) {
                idea(md, child, depth + 1, children, sentences, names, written);
            }
        }
    }

    private static String label(AiCategory category, Names names) {
        if (category == null) {
            return "";
        }
        String name;
        try {
            name = names == null ? category.code : names.category(category);
        } catch (RuntimeException e) {
            name = category.code;
        }
        return ColorNames.emoji(ColorNames.hex(category.color)) + " " + name;
    }

    // --- the book map ---

    private static void map(StringBuilder md, MapBook map) {
        md.append("\n## Book map\n");
        if (!isBlank(map.premise)) {
            md.append('\n').append(trimLines(map.premise)).append('\n');
        }
        if (!map.lanes.isEmpty()) {
            md.append("\n### Threads\n\n");
            for (MapBook.Lane lane : map.lanes) {
                md.append("- **").append(oneLine(lane.name)).append("**");
                line(md, lane.what);
                md.append('\n');
            }
        }
        final List<String> key = new ArrayList<>();
        for (String id : map.key) {
            if (moment(map, id) != null) {
                key.add(id);
            }
        }
        if (!key.isEmpty()) {
            md.append("\n### Key moments\n\n");
            for (String id : key) {
                momentLine(md, map, id);
            }
        }
        final List<MapBook.Arc> arcs = new ArrayList<>();
        for (MapBook.Arc a : map.arcs) {
            if (moment(map, a.from) != null && moment(map, a.to) != null) {
                arcs.add(a);
            }
        }
        if (!arcs.isEmpty()) {
            md.append("\n### Links\n\n");
            for (MapBook.Arc a : arcs) {
                md.append("- ").append(oneLine(moment(map, a.from).label)).append(" → ")
                        .append(oneLine(moment(map, a.to).label));
                if (!isBlank(a.type)) {
                    md.append(" *(").append(oneLine(a.type)).append(")*");
                }
                if (!isBlank(a.why)) {
                    md.append(": ").append(oneLine(a.why));
                }
                md.append('\n');
            }
        }
        boolean any = false;
        for (MapBook.Chapter c : map.ordered()) {
            if (c.moments.isEmpty()) {
                continue;
            }
            if (!any) {
                md.append("\n### By chapter\n");
                any = true;
            }
            md.append("\n#### ").append(oneLine(isBlank(c.title) ? "Chapter " + c.n : c.title)).append("\n\n");
            // its own moments: two stored chapters may carry the same number (a map built in two
            // runs whose layouts differ), so an id would find the other one's
            for (MapBook.Moment m : c.moments) {
                momentLine(md, c, m);
            }
        }
    }

    private static void momentLine(StringBuilder md, MapBook map, String id) {
        momentLine(md, chapterOf(map, id), moment(map, id));
    }

    private static void momentLine(StringBuilder md, MapBook.Chapter c, MapBook.Moment m) {
        if (m == null) {
            return;
        }
        md.append("- ");
        if (!isBlank(m.kind)) {
            md.append('*').append(m.kind).append("* ");
        }
        md.append(oneLine(m.label));
        final List<String> where = new ArrayList<>();
        if (c != null && !isBlank(c.title)) {
            where.add(oneLine(c.title));
        }
        if (m.page >= 0) {
            where.add("p. " + (m.page + 1));
        }
        if (!where.isEmpty()) {
            md.append(" (").append(join(where, ", ")).append(')');
        }
        if (!m.threads.isEmpty()) {
            md.append(" · ").append(oneLine(join(m.threads, ", ")));
        }
        md.append('\n');
        if (!isBlank(m.quote)) {
            quote(md, m.quote, "  ");
        }
    }

    /** The moment of an id ("3.4": chapter 3's fourth moment), or null. */
    static MapBook.Moment moment(MapBook map, String id) {
        final MapBook.Chapter c = chapterOf(map, id);
        if (c == null) {
            return null;
        }
        final int index = Integer.parseInt(id.substring(id.indexOf('.') + 1)) - 1;
        return index >= 0 && index < c.moments.size() ? c.moments.get(index) : null;
    }

    private static MapBook.Chapter chapterOf(MapBook map, String id) {
        final int dot = id == null ? -1 : id.indexOf('.');
        if (dot <= 0) {
            return null;
        }
        try {
            final int n = Integer.parseInt(id.substring(0, dot));
            Integer.parseInt(id.substring(dot + 1));
            for (MapBook.Chapter c : map.chapters.values()) {
                if (c.n == n) {
                    return c;
                }
            }
        } catch (NumberFormatException e) {
            // not an id of this map
        }
        return null;
    }

    // --- text ---

    private static void quote(StringBuilder md, String text, String indent) {
        for (String line : text.replace("\r", "").split("\n")) {
            if (!line.trim().isEmpty()) {
                md.append(indent).append("> ").append(line.trim()).append('\n');
            }
        }
    }

    private static String nameOf(String title, int from) {
        return isBlank(title) ? "From page " + (from + 1) : title;
    }

    /**
     * A name for a chapter without a title that the current layout does not know either (a book
     * without a table of contents, the pages before the first chapter), from its stored key
     * ({@link BookChapters}): never the key itself.
     */
    static String untitled(String key) {
        if (BookChapters.FRONT.equals(key)) {
            return "Before the first chapter";
        }
        if (key != null && key.startsWith("@pages:")) {
            try {
                return "From page " + (Integer.parseInt(key.substring("@pages:".length())) + 1);
            } catch (NumberFormatException e) {
                // not a block's key
            }
        }
        return "Untitled chapter";
    }

    private static String trimLines(String text) {
        return text.replace("\r", "").trim();
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replace("\r", " ").replace("\n", " ").replaceAll("\\s+", " ").trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String spaces(int n) {
        final StringBuilder out = new StringBuilder();
        for (int i = 0; i < n; i++) {
            out.append(' ');
        }
        return out.toString();
    }

    private static String join(List<String> parts, String by) {
        final StringBuilder out = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.trim().isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(by);
            }
            out.append(p.trim());
        }
        return out.toString();
    }
}
