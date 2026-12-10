package com.foobnix.ai;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AiRunningTest {

    @Test
    public void aChapterRunMarksOnlyTheChapterRow() {
        assertTrue(AiRunning.marksChapter(true, false));
        assertFalse(AiRunning.marksBook(true, false));
    }

    @Test
    public void aWholeBookRunMarksOnlyTheBookRow() {
        assertTrue(AiRunning.marksBook(true, true));
        assertFalse(AiRunning.marksChapter(true, true));
    }

    @Test
    public void aRunOfUnknownScopeMarksBoth() {
        assertTrue(AiRunning.marksBook(true, null));
        assertTrue(AiRunning.marksChapter(true, null));
    }

    @Test
    public void nothingRunningMarksNothing() {
        assertFalse(AiRunning.marksBook(false, true));
        assertFalse(AiRunning.marksChapter(false, false));
        assertFalse(AiRunning.marksBook(false, null));
    }

    @Test
    public void thePillSaysTheState() {
        assertEquals(AiRunning.Pill.STEP, AiRunning.pill(AiProgress.RUNNING, 3, 12, ""));
        assertEquals(AiRunning.Pill.RUNNING, AiRunning.pill(AiProgress.RUNNING, 0, 0, ""));
        assertEquals(AiRunning.Pill.RUNNING, AiRunning.pill(AiProgress.RUNNING, 0, 12, ""));
        assertEquals(AiRunning.Pill.WAITING, AiRunning.pill(AiProgress.WAITING, 0, 0, "No network"));
        assertEquals(AiRunning.Pill.QUEUED, AiRunning.pill(AiProgress.WAITING, 0, 0, ""));
        assertEquals(AiRunning.Pill.QUEUED, AiRunning.pill(AiProgress.WAITING, 0, 0, null));
    }

    @Test
    public void aTaskKeyGivesItsKindAndBook() {
        assertEquals("highlights", AiRunning.kindOf("highlights:Storytelling with Data.pdf"));
        assertEquals("Storytelling with Data.pdf", AiRunning.bookOf("highlights:Storytelling with Data.pdf"));
        // a book name may hold a colon of its own
        assertEquals("Part 1: Habits.epub", AiRunning.bookOf("map:Part 1: Habits.epub"));
        assertEquals("", AiRunning.kindOf("nokey"));
        assertEquals("", AiRunning.bookOf(null));
    }

    @Test
    public void aBookIsShownWithoutItsExtension() {
        assertEquals("Storytelling with Data", AiRunning.shownBook("Storytelling with Data.pdf"));
        assertEquals("Book.v2 final", AiRunning.shownBook("Book.v2 final"));
        assertEquals("README", AiRunning.shownBook("README"));
        assertEquals("", AiRunning.shownBook(null));
    }
}
