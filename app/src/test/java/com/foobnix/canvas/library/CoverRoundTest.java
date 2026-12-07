package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CoverRoundTest {

    /** Lengths in dp at density 1, then again at a real density. */
    private static CoverRound.InArea menu(int coverPx, int areaPx, float density) {
        final float d = CoverRound.diameter(coverPx, CoverRound.MAX_DP * density);
        return CoverRound.inArea(areaPx, d, CoverRound.margin(d, CoverRound.MARGIN_MIN_DP * density));
    }

    @Test
    public void theRoundIs30DpOnAnOrdinaryCoverAndAShareOfASmallOne() {
        assertEquals(30f, CoverRound.diameter(120, 30), 0.001f);
        assertEquals(30f, CoverRound.diameter(72, 30), 0.001f);
        assertEquals(16.8f, CoverRound.diameter(40, 30), 0.001f);
        assertEquals(0f, CoverRound.diameter(0, 30), 0.001f);
    }

    @Test
    public void theGapToTheEdgeIsAFifthOfTheRoundAndNeverUnder3Dp() {
        assertEquals(6f, CoverRound.margin(30, 3), 0.001f);
        assertEquals(3.36f, CoverRound.margin(16.8f, 3), 0.001f);
        assertEquals(3f, CoverRound.margin(10, 3), 0.001f);
    }

    @Test
    public void theMenuRoundIsTheDownloadBadgesSizeAtTheSameDistanceFromTheEdge() {
        for (float density : new float[]{1f, 2f, 2.75f, 3f}) {
            for (int coverDp : new int[]{40, 64, 72, 80, 96, 120, 200}) {
                final int cover = Math.round(coverDp * density);
                // what CloudCoverBadge draws: the same two calls on the cover's shorter side
                final float badge = CoverRound.diameter(cover, CoverRound.MAX_DP * density);
                final float badgeMargin = CoverRound.margin(badge, CoverRound.MARGIN_MIN_DP * density);
                final int area = Math.round(Math.max(32, Math.min(48, coverDp / 2)) * density);
                final CoverRound.InArea in = menu(cover, area, density);

                final String at = coverDp + " dp at " + density;
                assertEquals(at, badge, in.diameter(), 0.51f);
                assertEquals(at, badgeMargin, in.roundEdge, 0.51f);
                // the touch area holds the round and its gap, and is never smaller than asked
                assertTrue(at, in.area >= area);
                assertTrue(at, in.roundInner >= 0);
                assertEquals(at, in.area, in.roundEdge + in.diameter() + in.roundInner);
            }
        }
    }

    @Test
    public void theMarkSitsInTheMiddleOfTheRound() {
        final CoverRound.InArea in = menu(120, 48, 1f);
        assertEquals(48, in.area);
        assertEquals(30, in.diameter());
        assertEquals(6, in.roundEdge);
        assertEquals(12, in.roundInner);
        // a 20 dp mark, 5 dp inside the round on every side
        assertEquals(20, in.area - in.markEdge - in.markInner);
        assertEquals(in.roundEdge + 5, in.markEdge);
        assertEquals(in.roundInner + 5, in.markInner);
    }

    @Test
    public void aNarrowCoverKeepsTheRoundInsideItsTouchArea() {
        // 64 dp: the area would be 32 dp, the round and its gap need a little more
        final CoverRound.InArea in = menu(64, 32, 1f);
        assertEquals(27, in.diameter());
        assertEquals(5, in.roundEdge);
        assertEquals(32, in.area);
        assertEquals(0, in.roundInner);
    }
}
