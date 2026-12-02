package com.foobnix.canvas;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The rules of ContrastGuard: vanished marks get the surface's ink, everything seen is kept. */
public class ContrastMathTest {

    @Test
    public void ratioMatchesWcag() {
        assertEquals(21.0, ContrastMath.ratio(0xFF000000, 0xFFFFFFFF), 0.01);
        assertEquals(1.0, ContrastMath.ratio(0xFF777777, 0xFF777777), 0.001);
    }

    @Test
    public void whiteOnThePaperTurnsInk() {
        // the text-selection panel and the page lock of DHP's screenshots, 2026-12-02
        assertEquals(CanvasLook.INK, ContrastMath.readable(0xFFFFFFFF, CanvasLook.BG));
        assertEquals(CanvasLook.INK, ContrastMath.readable(0xFFFFFFFF, CanvasLook.SURFACE));
        assertEquals(CanvasLook.INK, ContrastMath.readable(0xFFF5F5F5, CanvasLook.BG));
    }

    @Test
    public void blackOnTheNightSheetTurnsNightInk() {
        assertEquals(CanvasLook.INK_N, ContrastMath.readable(0xFF000000, CanvasLook.BG_N));
        assertEquals(CanvasLook.INK_N, ContrastMath.readable(CanvasLook.INK, CanvasLook.SURFACE_N));
        assertEquals(CanvasLook.INK_N, ContrastMath.readable(0xFF000000, CanvasLook.BG_OLED));
    }

    @Test
    public void marksThatAreSeenAreKept() {
        final int[][] kept = {
                {CanvasLook.INK, CanvasLook.BG}, {CanvasLook.ACCENT, CanvasLook.BG},
                {CanvasLook.MUTED, CanvasLook.BG}, {CanvasLook.FAINT, CanvasLook.BG},
                {CanvasLook.INK_N, CanvasLook.BG_N}, {CanvasLook.ACCENT_N, CanvasLook.BG_N},
                {CanvasLook.MUTED_N, CanvasLook.BG_N}, {CanvasLook.ON_ACCENT, CanvasLook.ACCENT},
                {0xFF0000FF, CanvasLook.BG}, {0xFFFF0000, CanvasLook.BG}};
        for (int[] pair : kept) {
            assertEquals(Integer.toHexString(pair[0]), pair[0], ContrastMath.readable(pair[0], pair[1]));
        }
    }

    @Test
    public void aFadedMarkIsSeenThroughItsAlpha() {
        // black at 5% on the paper is as good as gone
        assertEquals(CanvasLook.INK, ContrastMath.readable(0x0D000000, CanvasLook.BG));
        // ink at 80% still reads
        assertEquals(0xCC1C211D, ContrastMath.readable(0xCC1C211D, CanvasLook.BG));
    }

    @Test
    public void darkAndLightSurfaces() {
        assertTrue(ContrastMath.isDark(CanvasLook.BG_N));
        assertTrue(ContrastMath.isDark(CanvasLook.ACCENT));
        assertFalse(ContrastMath.isDark(CanvasLook.BG));
        assertFalse(ContrastMath.isDark(CanvasLook.CLAIM_TINT));
    }
}
