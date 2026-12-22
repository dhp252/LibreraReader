package org.ebookdroid.droids.mupdf.codec;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlaceSearchTest {

    @Test
    public void aFixedLayoutIsSearchedNearby() {
        assertEquals(10, PlaceSearch.range(false, 0));
        assertEquals(10, PlaceSearch.range(false, 5000));
    }

    /** Measured 2026-12-22: the farthest a tablet's place lay from the phone's estimate, per phone page count. */
    @Test
    public void theMeasuredShiftsAreCovered() {
        final int[][] pagesAndShift = {{318, 11}, {1075, 9}, {1380, 31}, {2198, 28}, {6277, 22}};
        for (int[] book : pagesAndShift) {
            assertTrue(book[0] + " pages", PlaceSearch.range(true, book[0]) >= book[1]);
        }
    }

    @Test
    public void theSearchStaysBounded() {
        assertEquals(10, PlaceSearch.range(true, 0));
        assertEquals(40, PlaceSearch.range(true, 100_000));
    }
}
