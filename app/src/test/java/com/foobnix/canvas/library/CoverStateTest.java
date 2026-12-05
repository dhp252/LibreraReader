package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CoverStateTest {

    @Test
    public void neverOpenedLocalBookIsNew() {
        assertEquals(CoverState.NEW, CoverState.of(null, null, false));
        assertEquals(CoverState.NEW, CoverState.of(0f, 0L, false));
        assertEquals(CoverState.NEW, CoverState.of(0f, null, false));
    }

    @Test
    public void openedAtNoPageShowsNothing() {
        assertEquals(CoverState.NONE, CoverState.of(0f, 1700000000000L, false));
        assertEquals(CoverState.NONE, CoverState.of(null, 1700000000000L, false));
    }

    @Test
    public void partlyReadIsReading() {
        assertEquals(CoverState.READING, CoverState.of(0.42f, 1700000000000L, false));
        // progress counts even when the time was never written (synced from another device)
        assertEquals(CoverState.READING, CoverState.of(0.01f, null, false));
        assertEquals(CoverState.READING, CoverState.of(0.989f, 1L, false));
    }

    @Test
    public void lastPageIsFinished() {
        // the reader stores page / pages: the last page is exactly 1
        assertEquals(CoverState.FINISHED, CoverState.of(1f, 1L, false));
        assertEquals(CoverState.FINISHED, CoverState.of(299f / 300f, 1L, false));
        assertEquals(CoverState.FINISHED, CoverState.of(CoverState.FINISHED_AT, 1L, false));
        // an old import stored more than 1
        assertEquals(CoverState.FINISHED, CoverState.of(3f, 1L, false));
    }

    @Test
    public void remoteItemsShowNothing() {
        assertEquals(CoverState.NONE, CoverState.of(null, null, true));
        assertEquals(CoverState.NONE, CoverState.of(0.5f, 1L, true));
        assertEquals(CoverState.NONE, CoverState.of(1f, 1L, true));
    }

    @Test
    public void badProgressCountsAsNone() {
        assertEquals(CoverState.NEW, CoverState.of(Float.NaN, null, false));
        assertEquals(CoverState.NEW, CoverState.of(-0.5f, null, false));
        assertEquals(0f, CoverState.fraction(Float.NaN), 0f);
        assertEquals(0f, CoverState.fraction(null), 0f);
    }

    @Test
    public void fractionIsClamped() {
        assertEquals(0.42f, CoverState.fraction(0.42f), 1e-6f);
        assertEquals(1f, CoverState.fraction(5f), 0f);
        assertEquals(0f, CoverState.fraction(-1f), 0f);
    }

    @Test
    public void percentForWords() {
        assertEquals(0, CoverState.percent(null));
        assertEquals(42, CoverState.percent(0.42f));
        assertEquals(43, CoverState.percent(0.425f));
        // opened books never say 0%, unfinished ones never 100%
        assertEquals(1, CoverState.percent(0.001f));
        assertEquals(99, CoverState.percent(0.9899f));
        assertEquals(100, CoverState.percent(1f));
        assertEquals(100, CoverState.percent(2f));
    }
}
