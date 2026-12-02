package com.foobnix.ai;

import java.util.Set;

/**
 * Whether the ✦ menu's AI features already have a result stored for this book (made here, synced
 * from another device, or written into the synced folder by anything else): the row's icon is then
 * in the accent, else muted (opening it asks the API). Null when the menu cannot tell without reading the
 * book (its chapter is not known yet): the row keeps the usual colour. No Android here.
 */
public final class AiStored {

    private AiStored() {
    }

    /**
     * The row's icon colour: {@code storedColor} (the theme's accent) when the result is here and
     * opening it costs no request, {@code apiColor} (muted) when opening it asks the API; null
     * when the menu cannot tell.
     */
    public static Integer color(Boolean stored, int storedColor, int apiColor) {
        return stored == null ? null : stored ? storedColor : apiColor;
    }

    /** An assist result of the chapter ({@code <prefix><chapter key>}); null when the chapter is not known. */
    public static Boolean chapterItem(Set<String> assistKeys, String prefix, String chapterKey) {
        return chapterKey == null ? null : assistKeys.contains(prefix + chapterKey);
    }

    /** Key passages of the chapter (or nothing to mark in it); null when the chapter is not known. */
    public static Boolean keyPassages(AiStore.Book data, String chapterKey) {
        return chapterKey == null ? null : data.isDone(chapterKey);
    }

    /** The chapter's summary; null when the chapter is not known. */
    public static Boolean chapterSummary(AiStore.Book data, String chapterKey) {
        return chapterKey == null ? null : data.summary(chapterKey) != null;
    }

    /** One row over two stores (e.g. Chapter in short: its zoom levels or the F-004 summary): stored when either is. */
    public static Boolean either(Boolean one, Boolean other) {
        if (one == null || other == null) {
            return one == null ? other : one;
        }
        return one || other;
    }
}
