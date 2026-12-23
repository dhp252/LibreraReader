package com.foobnix.canvas;

/**
 * Whether a mark can be seen on the surface under it, by the WCAG contrast ratio. Pure maths, no
 * Android, so the rules are tested on the JVM (ContrastMathTest).
 * <p>
 * Why (DHP 2026-12-02): the old Yggdrasil code drew icons white because its panels and bars were
 * dark; on the canvas look's light paper those icons vanished (the text-selection panel, the
 * page lock). {@link ContrastGuard} uses this to catch every such mark, not one at a time.
 */
public final class ContrastMath {

    /** WCAG 2.1, 1.4.11: icons and other non-text marks. */
    public static final double MIN_MARK = 3.0;

    /**
     * Below this a mark is as good as gone (white on the paper is 1.05). The guard stops here,
     * under the WCAG 3:1, so the quiet greys the design means (FAINT on the paper, 2.3; a faded
     * row of the AI menu) are left as they are.
     */
    public static final double MIN_SEEN = 2.0;

    private ContrastMath() {
    }

    private static double channel(int c) {
        final double s = c / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    /** Relative luminance of the colour's RGB, 0 (black) to 1 (white). */
    public static double luminance(int argb) {
        return 0.2126 * channel((argb >> 16) & 0xFF) + 0.7152 * channel((argb >> 8) & 0xFF) + 0.0722 * channel(argb & 0xFF);
    }

    /** {@code top} drawn over {@code under} (taken as opaque): the colour the eye gets. */
    public static int over(int top, int under) {
        final int a = (top >>> 24) & 0xFF;
        if (a == 0xFF) {
            return top;
        }
        final int r = (((top >> 16) & 0xFF) * a + ((under >> 16) & 0xFF) * (255 - a)) / 255;
        final int g = (((top >> 8) & 0xFF) * a + ((under >> 8) & 0xFF) * (255 - a)) / 255;
        final int b = ((top & 0xFF) * a + (under & 0xFF) * (255 - a)) / 255;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** The contrast ratio of a mark on a surface, 1 (none) to 21 (black on white). */
    public static double ratio(int mark, int surface) {
        final int s = surface | 0xFF000000;
        final double l1 = luminance(over(mark, s));
        final double l2 = luminance(s);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    /** A dark surface: light marks stand out on it more than dark ones. */
    public static boolean isDark(int surface) {
        return ratio(0xFFFFFFFF, surface) > ratio(0xFF000000, surface);
    }

    /**
     * {@code wanted} when it stands out on {@code surface} by at least {@code min}; else the ink of
     * that surface ({@code nightInk} on a dark one, {@code dayInk} on a light one).
     */
    public static int readable(int wanted, int surface, int dayInk, int nightInk, double min) {
        if (ratio(wanted, surface) >= min) {
            return wanted;
        }
        return isDark(surface) ? nightInk : dayInk;
    }

    /** The same with the canvas look's inks, for a mark that has all but vanished ({@link #MIN_SEEN}). */
    public static int readable(int wanted, int surface) {
        return readable(wanted, surface, CanvasLook.INK, CanvasLook.INK_N, MIN_SEEN);
    }
}
