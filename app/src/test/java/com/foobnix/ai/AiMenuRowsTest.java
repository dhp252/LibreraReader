package com.foobnix.ai;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static com.foobnix.ai.AiMenuRows.Row;
import static com.foobnix.ai.AiMenuRows.Tool.GOAL;
import static com.foobnix.ai.AiMenuRows.Tool.REMOVE_BOOK;
import static com.foobnix.ai.AiMenuRows.Tool.REMOVE_CHAPTER;
import static com.foobnix.ai.AiMenuRows.Tool.SAVE_INTO_PDF;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AiMenuRowsTest {

    @Test
    public void sectionsInOrder() {
        final List<Row> heads = new ArrayList<>();
        for (Row r : AiMenuRows.main()) {
            if (r.isHead()) {
                heads.add(r);
            }
        }
        assertEquals(Arrays.asList(Row.HEAD_BOOK, Row.HEAD_CHAPTER, Row.HEAD_REMEMBER, Row.HEAD_EXPLORE, Row.HEAD_MORE,
                Row.HEAD_DANGER), heads);
        assertEquals("the menu starts with the whole book (DHP 2026-12-02)", Row.HEAD_BOOK, AiMenuRows.main().get(0));
    }

    @Test
    public void rowsUnderTheirHeads() {
        final List<Row> rows = AiMenuRows.main();
        // Export to Markdown ends the book's section (DHP 2026-12-17)
        assertEquals(Arrays.asList(Row.HEAD_BOOK, Row.SKELETON, Row.BOOK_MAP, Row.STUDY, Row.WHOS_WHO, Row.MARK_BOOK,
                Row.EXPORT_MD), rows.subList(0, 7));
        assertEquals(Arrays.asList(Row.HEAD_CHAPTER, Row.IN_SHORT, Row.MARK_CHAPTER, Row.XRAY, Row.LENS, Row.PICTURE,
                Row.UPDATED, Row.ANOTHER_WAY), rows.subList(7, 15));
        assertEquals(Arrays.asList(Row.HEAD_REMEMBER, Row.RECALL, Row.REVIEW_CHAPTER, Row.REVIEW_TODAY, Row.USE_IT,
                Row.EDITION), rows.subList(15, 21));
        assertEquals(Arrays.asList(Row.HEAD_EXPLORE, Row.PATH, Row.TOPIC, Row.CONNECTIONS), rows.subList(21, 25));
        assertEquals(Arrays.asList(Row.HEAD_MORE, Row.KEY_PASSAGE_TOOLS, Row.HOW_YOU_READ, Row.STORED),
                rows.subList(25, 29));
        // the clears last, under a head of their own (DHP 2026-12-14: it was not seen under More)
        assertEquals(Arrays.asList(Row.HEAD_DANGER, Row.CLEAR_ALL, Row.CLEAR_EVERY_BOOK),
                rows.subList(29, rows.size()));
    }

    @Test
    public void everyToolOnceAndNoDuplicateEntries() {
        final List<Row> rows = AiMenuRows.main();
        assertEquals(rows.size(), new HashSet<>(rows).size());
        assertEquals(Row.values().length, rows.size());
        // gone from the menu: second entry points (Teach-back via Recall, Debate via X-ray) and the old summaries
        final HashSet<String> names = new HashSet<>();
        for (Row r : rows) {
            names.add(r.name());
        }
        assertFalse(names.contains("TEACH_BACK"));
        assertFalse(names.contains("DEBATE"));
        assertFalse(names.contains("SUMMARY_CHAPTER"));
        assertTrue(names.contains("IN_SHORT"));
    }

    @Test
    public void toolsOfABookWithoutMarks() {
        assertEquals(Arrays.asList(GOAL), AiMenuRows.keyPassageTools(false, false, true));
    }

    @Test
    public void marksCanBeRemovedAndSavedIntoAPdf() {
        assertEquals(Arrays.asList(GOAL, REMOVE_CHAPTER, REMOVE_BOOK, SAVE_INTO_PDF),
                AiMenuRows.keyPassageTools(false, true, true));
        assertEquals("not a PDF the app may draw into", Arrays.asList(GOAL, REMOVE_CHAPTER, REMOVE_BOOK),
                AiMenuRows.keyPassageTools(false, true, false));
    }

    @Test
    public void whileMarkingOnlyTheGoal() {
        assertEquals(Arrays.asList(GOAL), AiMenuRows.keyPassageTools(true, true, true));
    }
}
