package com.foobnix.pdf;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TabNameFitTest {

    // a 411 dp phone at density 2.625: the flush bar is 1080 px less 2 x 13 px of its own padding
    private static final int ROOM = 1054;
    private static final float BASE = 31.5f;   // 12 sp
    private static final float MIN = 26.25f;   // 10 sp
    private static final float STEP = 1.3125f; // 0.5 sp
    private static final int PADDING = 18;     // 7 dp
    private static final int TIGHT = 3;        // 1 dp
    private static final int MARGIN = 5;       // 2 dp

    /** Names whose longest is {@code widest} px at the base size, each size rounded up to a whole pixel. */
    private static TabNameFit.Names names(float widest) {
        return size -> (float) Math.ceil(widest * size / BASE);
    }

    private static TabNameFit fit(int count, float widest) {
        return TabNameFit.of(ROOM, count, names(widest), BASE, MIN, STEP, PADDING, TIGHT, MARGIN);
    }

    /** The width every tab gets when they share the bar evenly, less its margins and padding. */
    private static float nameRoom(int count, TabNameFit f) {
        return ROOM / (float) count - 2 * f.margin - 2 * f.padding;
    }

    @Test
    public void namesWithRoomKeepTheirSizeAndTheirAir() {
        final TabNameFit f = fit(5, 150);
        assertEquals(BASE, f.textSize, 0.001f);
        assertEquals(PADDING, f.padding);
        assertEquals(MARGIN, f.margin);
        assertEquals(0, f.minWidth);
    }

    @Test
    public void sixTabsGiveUpTheAirRoundTheNamesBeforeTheNamesShrink() {
        // the emulator's numbers: "Bookmarks" is 165 px at 12 sp, 1054 / 6 = 175 px a tab
        final TabNameFit f = fit(6, 165);
        assertEquals(TIGHT, f.padding);
        assertEquals(0, f.margin);
        assertEquals(0, f.minWidth);
        assertEquals(BASE, f.textSize, 0.001f);
        assertTrue(names(165).widest(f.textSize) <= nameRoom(6, f));
    }

    @Test
    public void sevenTabsShrinkTheNamesTogetherUntilTheLongestFits() {
        final TabNameFit f = fit(7, 165);
        assertEquals(MIN, f.textSize, 0.001f);
        assertEquals(TIGHT, f.padding);
        assertEquals(0, f.margin);
        assertEquals(0, f.minWidth);
        assertTrue(names(165).widest(f.textSize) <= nameRoom(7, f));
        // and not further than needed: one step larger would not fit
        assertTrue(names(165).widest(f.textSize + STEP) > nameRoom(7, f) - 1);
    }

    @Test
    public void whenTheFloorIsNotEnoughTheBarScrollsWithWholeNames() {
        final TabNameFit f = fit(9, 170);
        assertEquals(MIN, f.textSize, 0.001f);
        assertEquals(TIGHT, f.padding);
        assertEquals(MARGIN, f.margin);
        assertTrue(f.minWidth >= names(170).widest(MIN) + 2 * TIGHT);
        assertTrue(9L * (f.minWidth + 2 * MARGIN) > ROOM);
    }

    @Test
    public void namesMadeSmallerThanTheFloorAreLeftAtTheirSize() {
        final TabNameFit f = TabNameFit.of(300, 7, size -> 100, 20f, MIN, STEP, PADDING, TIGHT, MARGIN);
        assertEquals(20f, f.textSize, 0.001f);
        assertTrue(f.minWidth > 0);
    }

    @Test
    public void nothingToMeasureChangesNothing() {
        assertEquals(BASE, fit(0, 150).textSize, 0.001f);
        assertEquals(PADDING, fit(0, 150).padding);
        assertEquals(MARGIN, fit(0, 150).margin);
        assertEquals(0, TabNameFit.of(0, 6, names(150), BASE, MIN, STEP, PADDING, TIGHT, MARGIN).minWidth);
        assertEquals(0, TabNameFit.of(ROOM, 6, null, BASE, MIN, STEP, PADDING, TIGHT, MARGIN).minWidth);
    }
}
