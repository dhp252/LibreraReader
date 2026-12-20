package com.foobnix.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The rows of the ✦ menu, Layout A (DHP 2026-12-02): one level, under the heads This book,
 * This chapter, Remember, Explore and More, then the Danger zone (clearing results); every tool
 * always there. Only the destructive key
 * passage tools are one popup down ({@link #keyPassageTools}). No Android here.
 */
public final class AiMenuRows {

    public enum Row {
        // the whole book first, then the chapter (DHP 2026-12-02); its AI results as Markdown last
        // (DHP 2026-12-17: for Obsidian)
        HEAD_BOOK, SKELETON, BOOK_MAP, STUDY, WHOS_WHO, MARK_BOOK, EXPORT_MD,
        HEAD_CHAPTER, IN_SHORT, MARK_CHAPTER, XRAY, LENS, PICTURE, UPDATED, ANOTHER_WAY,
        HEAD_REMEMBER, RECALL, REVIEW_CHAPTER, REVIEW_TODAY, USE_IT, EDITION,
        HEAD_EXPLORE, PATH, TOPIC, CONNECTIONS,
        HEAD_MORE, KEY_PASSAGE_TOOLS, HOW_YOU_READ, STORED,
        // last, apart and in the danger colour, as on the library's book sheet (DHP 2026-12-14)
        HEAD_DANGER, CLEAR_ALL, CLEAR_EVERY_BOOK;

        /** A section head: named, not tapped. */
        public boolean isHead() {
            return name().startsWith("HEAD_");
        }
    }

    /** Rows of the Key passage tools popup. */
    public enum Tool {
        GOAL, REMOVE_CHAPTER, REMOVE_BOOK, SAVE_INTO_PDF
    }

    private static final List<Row> MAIN = Collections.unmodifiableList(Arrays.asList(Row.values()));

    private AiMenuRows() {
    }

    /** The ✦ menu, in order: every tool shows, whatever is stored or switched on. */
    public static List<Row> main() {
        return MAIN;
    }

    /**
     * Key passage tools: the reading goal always; removing and saving them only when the book has
     * marks and none are being made (that writes the same AI file).
     *
     * @param busy        key passages of this book are queued or run
     * @param hasMarks    the book has AI highlights to remove or save
     * @param pdfDrawable a PDF the app may draw into
     */
    public static List<Tool> keyPassageTools(boolean busy, boolean hasMarks, boolean pdfDrawable) {
        final List<Tool> rows = new ArrayList<>();
        rows.add(Tool.GOAL);
        if (!busy && hasMarks) {
            rows.add(Tool.REMOVE_CHAPTER);
            rows.add(Tool.REMOVE_BOOK);
            if (pdfDrawable) {
                rows.add(Tool.SAVE_INTO_PDF);
            }
        }
        return rows;
    }
}
