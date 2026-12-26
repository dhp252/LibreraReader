package com.foobnix.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The text of a book's pages for an AI, as the phone's {@code BookText} makes it: without running heads,
 * page numbers and pages of side matter. The words come from the page engine of the web app.
 */
public final class PageText {

    /** A page's words in reading order, left, top, right, bottom of each as shares of the page, and the line each is in. */
    private static final class Page {
        final String[] words;
        final float[] boxes;
        final int[] lines;
        final List<PageEdges.Line> rows;
        final PageEdges.Page edges;

        Page(String[] words, float[] boxes, int[] lines) {
            this.words = words;
            this.boxes = boxes;
            this.lines = lines;
            final List<PageEdges.Word> placed = new ArrayList<>();
            for (int i = 0; i < words.length; i++) {
                placed.add(new PageEdges.Word(words[i], boxes[4 * i], boxes[4 * i + 1], boxes[4 * i + 3]));
            }
            this.rows = PageEdges.lines(placed);
            this.edges = PageEdges.page(rows);
        }
    }

    private final int pageCount;
    private final boolean fixed;
    private final Map<Integer, Page> pages = new HashMap<>();

    public PageText(int pageCount, boolean fixed) {
        this.pageCount = pageCount;
        this.fixed = fixed;
    }

    /** @param words one per line */
    public void add(int page, String words, float[] boxes, int[] lines) {
        pages.put(page, new Page(words.isEmpty() ? new String[0] : words.split("\n", -1), boxes, lines));
    }

    /** {plain, words}: a page as an AI reads it, and its words as quotes are looked for among them. Pages near it must be there for its running heads. */
    public JSONObject body(int page) {
        final Page p = pages.get(page);
        final StringBuilder plain = new StringBuilder();
        final JSONArray words = new JSONArray();
        final JSONObject out = new JSONObject().put("page", page).put("words", words);
        final Set<Integer> heads = heads(page);
        final List<String> kept = new ArrayList<>();
        for (PageEdges.Line row : p.rows) {
            if (!heads.containsAll(row.words)) {
                kept.add(row.text);
            }
        }
        if (SideMatter.isSidePage(kept, page, pageCount)) {
            return out.put("plain", "");
        }
        List<String> run = new ArrayList<>();
        float before = -1; // the line before: its top and bottom
        float bottom = -1;
        for (int i = 0; i < p.words.length; ) {
            int end = i;
            float top = Float.MAX_VALUE;
            float low = -Float.MAX_VALUE;
            final List<String> line = new ArrayList<>();
            for (; end < p.words.length && p.lines[end] == p.lines[i]; end++) {
                if (heads.contains(end)) {
                    continue;
                }
                line.add(p.words[end]);
                top = Math.min(top, p.boxes[4 * end + 1]);
                low = Math.max(low, p.boxes[4 * end + 3]);
                if (!fixed || p.boxes[4 * end] >= 0 && p.boxes[4 * end + 1] >= 0) {
                    words.put(p.words[end]);
                }
            }
            i = end;
            if (line.isEmpty()) {
                continue;
            }
            if (before >= 0 && top - bottom > 0.8f * Math.max(bottom - before, low - top)) {
                plain.append(QuoteMatcher.join(run)).append("\n\n");
                run = new ArrayList<>();
            }
            run.addAll(line);
            before = top;
            bottom = low;
        }
        plain.append(QuoteMatcher.join(run));
        return out.put("plain", plain.toString().trim());
    }

    private Set<Integer> heads(int page) {
        if (!fixed) {
            return Collections.emptySet();
        }
        final List<PageEdges.Page> nearby = new ArrayList<>();
        for (int p = page - PageEdges.NEAR; p <= page + PageEdges.NEAR; p++) {
            if (p != page && pages.containsKey(p)) {
                nearby.add(pages.get(p).edges);
            }
        }
        return PageEdges.heads(pages.get(page).edges, nearby);
    }
}
