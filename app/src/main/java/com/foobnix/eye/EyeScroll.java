package com.foobnix.eye;

/**
 * The speed factor Eye mode gives scroll mode's auto-scroll ({@link ScrollZones}): read by the
 * auto-scroll thread of {@code VerticalModeController} on every step. 1 = the set speed, 0 = wait.
 * The set speed itself ({@code AppState.autoScrollSpeed}) is never changed (D-89).
 * <p>
 * Eye mode renews the factor with every analysed frame. One that is not renewed for
 * {@link #STALE_MS} counts as 1: when the frames stop (the camera taken by another app, the
 * analysis failing) the scroll must not stay held or fast with nothing left to change it. Pure:
 * the clock is {@link System#nanoTime()}, or given.
 */
public final class EyeScroll {

    /** Frames come 5 to 10 a second: a factor this old has no camera behind it any more. */
    static final long STALE_MS = 1_500L;
    /** How long the auto-scroll thread sleeps between looks while the factor is 0. */
    static final long WAIT_MS = 50L;

    private static volatile float factor = 1;
    private static volatile long setAt;

    private EyeScroll() {
    }

    public static float factor() {
        return factor(now());
    }

    /** The factor at {@code nowMs} (the clock of {@link #set(float, long)}). */
    public static float factor(long nowMs) {
        final float f = factor;
        return f != 1 && nowMs - setAt > STALE_MS ? 1 : f;
    }

    static void set(float f) {
        set(f, now());
    }

    static void set(float f, long nowMs) {
        setAt = nowMs;
        factor = f;
    }

    private static long now() {
        return System.nanoTime() / 1_000_000L;
    }

    /**
     * The auto-scroll thread's steps: one pixel every {@code baseMs / factor} ms, as before, but
     * never more than one step per display frame. Faster than that (a high speed, or the bottom
     * zone's speed-up) puts several pixels into one step instead: every step is a pass over the
     * book's pages on the UI thread, and steps the screen cannot show only cost time. Not
     * thread-safe: one per auto-scroll thread.
     */
    public static final class Pacer {

        /** Pixels earned and not yet scrolled; the first step moves at once, as it always did. */
        private double due = 1;

        /**
         * How long to sleep now, earning that time's pixels for {@link #take}.
         *
         * @param baseMs  ms per pixel at the set speed
         * @param factor  {@link EyeScroll#factor()}: 0 waits ({@link EyeScroll#WAIT_MS}) and earns nothing
         * @param frameMs the display's frame time, the shortest sleep
         */
        public long sleepMs(long baseMs, float factor, long frameMs) {
            if (factor <= 0) {
                return WAIT_MS;
            }
            final double perPixel = Math.max(1, baseMs) / (double) factor;
            final long sleep = Math.max(Math.max(1, frameMs), Math.round(perPixel));
            due += sleep / perPixel;
            return sleep;
        }

        /** The whole pixels to scroll now; the rest stays for the next step. */
        public int take() {
            final int px = (int) due;
            due -= px;
            return px;
        }
    }
}
