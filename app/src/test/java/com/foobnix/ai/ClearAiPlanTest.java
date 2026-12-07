package com.foobnix.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class ClearAiPlanTest {

    @Test
    public void theFourResultFilesOfABookAndNeverItsMarks() {
        assertEquals(Arrays.asList("ai/Dune.epub.json", "ai/study/Dune.epub.json", "ai/map/Dune.epub.json", "ai/assist/Dune.epub.json"),
                ClearAiPlan.files("Dune.epub"));
        for (String path : ClearAiPlan.files("Dune.epub")) {
            assertFalse(path, path.startsWith("marks/"));
        }
        // named as the stores name them (a name unfit for a file system is made safe)
        assertEquals("ai/a_b.pdf.json", ClearAiPlan.files("a:b.pdf").get(0));
    }

    @Test
    public void theClosingLineSaysWhereTheResultsWent() {
        assertEquals(ClearAiPlan.DONE, ClearAiPlan.outcome(false, true, false));
        assertEquals(ClearAiPlan.DONE, ClearAiPlan.outcome(false, true, true));
        assertEquals(ClearAiPlan.DONE, ClearAiPlan.outcome(false, false, false));
        assertEquals(ClearAiPlan.DONE_SERVER, ClearAiPlan.outcome(true, true, false));
        assertEquals(ClearAiPlan.DONE_SERVER_LATER, ClearAiPlan.outcome(true, true, true));
        // the server's half still waits (a running sync, a timeout): the dialog does not
        assertEquals(ClearAiPlan.DONE_SERVER_BACKGROUND, ClearAiPlan.outcome(true, false, false));
        assertEquals(ClearAiPlan.DONE_SERVER_BACKGROUND, ClearAiPlan.outcome(true, false, true));
    }

    @Test
    public void onlyTheBooksOwnLinesLeaveTheLibraryFile() {
        assertTrue(ClearAiPlan.isOfBook("review:index:Dune.epub", "Dune.epub", "Dune.epub"));
        assertTrue(ClearAiPlan.isOfBook("review:index:Dune.epub", null, "Dune.epub"));
        assertTrue(ClearAiPlan.isOfBook("use:index:e1", "Dune.epub", "Dune.epub"));
        // another book's
        assertFalse(ClearAiPlan.isOfBook("review:index:Emma.epub", "Emma.epub", "Dune.epub"));
        assertFalse(ClearAiPlan.isOfBook("use:index:e2", "Emma.epub", "Dune.epub"));
        assertFalse(ClearAiPlan.isOfBook("use:index:e3", null, "Dune.epub"));
        // the lens, a connection between two books, a topic: not this book's alone
        assertFalse(ClearAiPlan.isOfBook("lens:profile", null, "Dune.epub"));
        assertFalse(ClearAiPlan.isOfBook("link:7", "Dune.epub", "Dune.epub"));
        assertFalse(ClearAiPlan.isOfBook("topic:power", "Dune.epub", "Dune.epub"));
        assertFalse(ClearAiPlan.isOfBook(null, "Dune.epub", "Dune.epub"));
    }
}
