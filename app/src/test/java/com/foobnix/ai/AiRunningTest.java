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
}
