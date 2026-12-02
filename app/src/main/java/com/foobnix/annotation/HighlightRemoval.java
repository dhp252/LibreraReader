package com.foobnix.annotation;

import com.foobnix.pdf.info.model.AnnotationType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * "Remove highlights from this PDF": which annotations of a page go. Pure logic, no Android.
 * <p>
 * The highlights the app saves for the AI carry {@link #AI_AUTHOR} as their author. Those saved
 * before that have no author, so a highlight without any author counts as the AI's when its color
 * is one of the AI's category colors.
 */
public final class HighlightRemoval {

    /** The author (/T) written on the highlights the AI saves into a PDF. */
    public static final String AI_AUTHOR = "Yggdrasil AI";

    public enum Scope {
        /** Only the highlights the AI saved. */
        AI_ONLY,
        /** Every highlight, underline and strike-out, whoever made it. */
        ALL_MARKUP,
        /**
         * "Erase my annotations" (DHP 2026-12-02): every mark a reader puts on a page and can
         * take off again (highlights, underlines, strike-outs, squiggles, pen strokes, notes,
         * shapes, stamps), whichever app made it, except those the AI signed. Never links,
         * form fields or attachments: they belong to the document.
         */
        USER_MARKS
    }

    /** What the filter needs to know of one annotation. */
    public static final class Item {
        public final AnnotationType type;
        /** 0xaarrggbb or 0xrrggbb; only the RGB part counts. 0 when it has no color. */
        public final int color;
        /** The annotation's author; null or empty when none. */
        public final String author;

        public Item(AnnotationType type, int color, String author) {
            this.type = type;
            this.color = color;
            this.author = author;
        }
    }

    private HighlightRemoval() {
    }

    /** Highlight, underline or strike-out: the marks of the annotation toolbar's text tools. */
    public static boolean isMarkup(AnnotationType type) {
        return type == AnnotationType.HIGHLIGHT || type == AnnotationType.UNDERLINE || type == AnnotationType.STRIKEOUT;
    }

    /** A mark a reader makes on a page: what {@link Scope#USER_MARKS} takes off. */
    public static boolean isUserMark(AnnotationType type) {
        if (type == null) {
            return false;
        }
        switch (type) {
            case HIGHLIGHT:
            case UNDERLINE:
            case STRIKEOUT:
            case SQUIGGLY:
            case INK:
            case TEXT:
            case FREETEXT:
            case LINE:
            case SQUARE:
            case CIRCLE:
            case POLYGON:
            case POLYLINE:
            case CARET:
            case STAMP:
                return true;
            default:
                return false;
        }
    }

    /** Signed by the AI ({@link #AI_AUTHOR}). Unlike {@link #isAi}, the colour alone never counts. */
    public static boolean isSignedByAi(Item item) {
        return item != null && item.author != null && AI_AUTHOR.equalsIgnoreCase(item.author.trim());
    }

    private static int rgb(int color) {
        return color & 0xffffff;
    }

    /**
     * A highlight the AI saved: its author says so, or (an older save, no author) it is a highlight
     * in one of the AI colors.
     *
     * @param aiColors the AI category colors (0xaarrggbb or 0xrrggbb)
     */
    public static boolean isAi(Item item, Set<Integer> aiColors) {
        if (item == null || item.type != AnnotationType.HIGHLIGHT) {
            return false;
        }
        if (item.author != null && !item.author.trim().isEmpty()) {
            return AI_AUTHOR.equalsIgnoreCase(item.author.trim());
        }
        if (item.color == 0 || aiColors == null) {
            return false;
        }
        for (Integer c : aiColors) {
            if (c != null && rgb(c) == rgb(item.color)) {
                return true;
            }
        }
        return false;
    }

    public static boolean matches(Scope scope, Item item, Set<Integer> aiColors) {
        if (scope == Scope.USER_MARKS) {
            // a highlight in an AI colour with no author may be the reader's own: only a signature counts
            return item != null && isUserMark(item.type) && !isSignedByAi(item);
        }
        if (item == null || !isMarkup(item.type)) {
            return false;
        }
        return scope == Scope.ALL_MARKUP || isAi(item, aiColors);
    }

    /** How many of the page's annotations the scope removes. */
    public static int count(List<Item> items, Scope scope, Set<Integer> aiColors) {
        int n = 0;
        for (Item item : items) {
            if (matches(scope, item, aiColors)) {
                n++;
            }
        }
        return n;
    }

    /**
     * The indexes (in the page's annotation order) to delete, highest first: deleting one shifts the
     * ones after it, so going from the end keeps the rest valid.
     */
    public static List<Integer> indexesToDelete(List<Item> items, Scope scope, Set<Integer> aiColors) {
        final List<Integer> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            if (matches(scope, items.get(i), aiColors)) {
                out.add(i);
            }
        }
        Collections.reverse(out);
        return out;
    }

    /**
     * The page's annotations as items. The three lists come from separate native calls and should
     * be as long as the first; a missing color or author counts as none.
     *
     * @param types   type of each annotation, in page order
     * @param colors  color of each (0 none), may be shorter
     * @param authors author of each (null none), may be shorter
     */
    public static List<Item> items(List<AnnotationType> types, List<Integer> colors, List<String> authors) {
        final List<Item> items = new ArrayList<>(types.size());
        for (int i = 0; i < types.size(); i++) {
            final int color = colors != null && i < colors.size() && colors.get(i) != null ? colors.get(i) : 0;
            final String author = authors != null && i < authors.size() ? authors.get(i) : null;
            items.add(new Item(types.get(i), color, author));
        }
        return items;
    }
}
