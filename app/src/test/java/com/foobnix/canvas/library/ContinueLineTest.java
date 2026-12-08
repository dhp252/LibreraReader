package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ContinueLineTest {

    private static final String BOTH = "%1$d%% · page %2$d of %3$d";
    private static final String PCT = "%1$d%%";

    @Test
    public void percentAndPage() {
        assertEquals("42% · page 61 of 146", ContinueLine.text(0.42f, 146, BOTH, PCT));
        assertEquals(61, ContinueLine.page(0.42f, 146));
    }

    @Test
    public void withoutPagesOnlyThePercent() {
        assertEquals("42%", ContinueLine.text(0.42f, null, BOTH, PCT));
        assertEquals("42%", ContinueLine.text(0.42f, 0, BOTH, PCT));
    }

    @Test
    public void notStartedHasNoLine() {
        assertNull(ContinueLine.text(null, 146, BOTH, PCT));
        assertNull(ContinueLine.text(0f, 146, BOTH, PCT));
        assertEquals(0, ContinueLine.page(0f, 146));
    }

    @Test
    public void aBookWithoutAReadingPositionIsNotToContinue() {
        // progress reset: no record
        assertFalse(ContinueLine.started(0f, 0));
        // just opened, still on the first page: a record, no progress to speak of
        assertTrue(ContinueLine.started(0f, 1_700_000_000_000L));
        assertTrue(ContinueLine.started(0.42f, 1_700_000_000_000L));
        assertTrue(ContinueLine.started(0.42f, 0));
    }

    @Test
    public void pageStaysInsideTheBook() {
        assertEquals(1, ContinueLine.page(0.001f, 100));
        assertEquals(100, ContinueLine.page(1.5f, 100));
    }

    @Test
    public void finishedFromNinetyNinePercent() {
        assertTrue(ContinueLine.finished(0.995f));
        assertFalse(ContinueLine.finished(0.5f));
        assertFalse(ContinueLine.finished(null));
    }
}
