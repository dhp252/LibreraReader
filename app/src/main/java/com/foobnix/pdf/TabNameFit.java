package com.foobnix.pdf;

/**
 * How the names of the tabs share the bar at the foot of the main screen. Every tab there has the
 * same width, so with six tabs on a phone a long name ("Bookmarks", "Statistics") was cut, and
 * with seven the bar grew past the screen with the names still cut (scan 2026-12-07).
 * <p>
 * The names first give up the air round them (the room beside a name, the gap between tabs), then
 * shrink together, down to a floor. Only when that is not enough does the bar scroll, with every
 * tab wide enough for the longest name. Pure: lengths in pixels, no Android types.
 */
public final class TabNameFit {

    /** The longest name's width at a text size (letters round to whole pixels: it is not a straight line). */
    public interface Names {
        float widest(float textSize);
    }

    /** The size of every tab's name. */
    public final float textSize;
    /** The room each side of a name, inside its tab. */
    public final int padding;
    /** The gap each side of a tab. */
    public final int margin;
    /** The least width of a tab; 0 while the tabs share the bar's width evenly. */
    public final int minWidth;

    private TabNameFit(float textSize, int padding, int margin, int minWidth) {
        this.textSize = textSize;
        this.padding = padding;
        this.margin = margin;
        this.minWidth = minWidth;
    }

    /**
     * @param room         the bar's width inside its own padding
     * @param count        how many tabs
     * @param names        the longest name's width at a size
     * @param base         the size the names are drawn at when there is room
     * @param min          the smallest size they shrink to
     * @param step         by how much they shrink at a time
     * @param padding      the room each side of a name when there is room
     * @param tightPadding the room each side of a name once the names are close
     * @param margin       the gap each side of a tab when there is room; none once the names are close
     */
    public static TabNameFit of(int room, int count, Names names, float base, float min, float step,
                                int padding, int tightPadding, int margin) {
        if (room <= 0 || count <= 0 || base <= 0 || names == null) {
            return new TabNameFit(base, padding, margin, 0);
        }
        if (fits(room, count, names.widest(base), padding, margin)) {
            return new TabNameFit(base, padding, margin, 0);
        }
        final float floor = Math.min(base, Math.max(min, 1));
        float size = base;
        for (int n = 0; ; n++) {
            size = step > 0 ? Math.max(floor, base - n * step) : floor;
            if (fits(room, count, names.widest(size), tightPadding, 0)) {
                return new TabNameFit(size, tightPadding, 0, 0);
            }
            if (size <= floor) {
                break;
            }
        }
        // the bar scrolls: nothing is won by pressing the tabs together
        return new TabNameFit(size, tightPadding, margin, width(names.widest(size)) + 2 * tightPadding);
    }

    private static boolean fits(int room, int count, float widest, int padding, int margin) {
        return (long) count * (width(widest) + 2 * padding + 2 * margin) <= room;
    }

    /** A name's width in whole pixels, with one to spare. */
    private static int width(float text) {
        return (int) Math.ceil(text) + 1;
    }
}
