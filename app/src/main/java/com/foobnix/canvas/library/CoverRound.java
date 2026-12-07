package com.foobnix.canvas.library;

/**
 * The size and place of the round buttons that lie in a corner of a book's cover: the download
 * badge ({@link CloudCoverBadge}, lower corner) and the round behind ⋮ ({@link CoverOverlays},
 * upper corner). Both ask here, so the two rounds are the same size and sit the same distance
 * from the cover's edge (DHP 2026-12-07). Pure: lengths in pixels, no Android types.
 */
public final class CoverRound {

    /** The round's diameter on a cover large enough for it, in dp. */
    public static final int MAX_DP = 30;
    /** On a small cover: this share of its shorter side. */
    static final float SHARE = 0.42f;
    /** The gap to the cover's edge is at least this, in dp... */
    public static final int MARGIN_MIN_DP = 3;
    /** ...and this share of the diameter on a larger round. */
    static final float MARGIN_SHARE = 0.2f;
    /** The mark inside the round of ⋮ (the three dots' picture), as a share of the diameter. */
    static final float MARK_SHARE = 2f / 3f;

    private CoverRound() {
    }

    /**
     * @param shorterSide the cover's shorter side
     * @param max         {@link #MAX_DP} in pixels
     */
    public static float diameter(float shorterSide, float max) {
        return Math.max(0, Math.min(max, shorterSide * SHARE));
    }

    /** @param min {@link #MARGIN_MIN_DP} in pixels */
    public static float margin(float diameter, float min) {
        return Math.max(min, diameter * MARGIN_SHARE);
    }

    /** Where the round of ⋮ and its mark lie inside the button's square touch area, which fills the cover's corner. */
    public static final class InArea {
        /** The side of the touch area: never smaller than the round and its gap. */
        public final int area;
        /** The round's insets from the area's sides that lie on the cover's edge, and from the two others. */
        public final int roundEdge, roundInner;
        /** The mark's paddings, the same way. */
        public final int markEdge, markInner;

        InArea(int area, int roundEdge, int roundInner, int markEdge, int markInner) {
            this.area = area;
            this.roundEdge = roundEdge;
            this.roundInner = roundInner;
            this.markEdge = markEdge;
            this.markInner = markInner;
        }

        /** The round's diameter as it is drawn. */
        public int diameter() {
            return area - roundEdge - roundInner;
        }
    }

    /**
     * The round of the given diameter in the corner of a touch area of at least {@code area}:
     * {@code margin} from the two sides on the cover's edge, the mark in its middle.
     */
    public static InArea inArea(int area, float diameter, float margin) {
        final int d = Math.round(diameter);
        final int edge = Math.round(margin);
        final int side = Math.max(area, edge + d);
        final int mark = Math.round(d * MARK_SHARE);
        // the mark's middle is the round's: half of what the round leaves, on each side
        final int around = (d - mark) / 2;
        return new InArea(side, edge, side - edge - d, edge + around, side - edge - around - mark);
    }
}
