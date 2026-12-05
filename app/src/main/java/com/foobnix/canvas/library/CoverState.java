package com.foobnix.canvas.library;

/**
 * What a book's grid tile says about its reading, drawn on the cover by {@link CoverMarks}: a
 * progress line while it is being read, a tick once it is finished, a gold dot while it has never
 * been opened, nothing for a book that is not on this device (DHP 2026-12-05, library idea 4).
 * <p>
 * Pure (no Android types), so it is tested on the JVM.
 */
public final class CoverState {

    /** Nothing on the cover: a WebDAV or cloud item (its own badge says where it is), or no data. */
    public static final int NONE = 0;
    /** Opened and not finished: the progress line along the foot of the cover. */
    public static final int READING = 1;
    /** Read to the end: the small tick in the lower corner. */
    public static final int FINISHED = 2;
    /** A book on the device that was never opened: the small gold dot in the lower corner. */
    public static final int NEW = 3;

    /**
     * A book counts as finished from here on. The reader stores page / pages
     * ({@code AppBook.currentPageChanged}, {@code MyMath.percent}), so the last page is exactly
     * 1; the margin only absorbs float rounding and very long books whose last page was never
     * the first one on screen (a page in a thousand).
     */
    public static final float FINISHED_AT = 0.99f;

    private CoverState() {
    }

    /**
     * @param progress   {@code FileMeta.getIsRecentProgress()}: 0..1, null when never read
     * @param recentTime {@code FileMeta.getIsRecentTime()}: when it was last opened, null or 0 when never
     * @param remote     the item is not a book on this device (a {@code webdav:} or {@code cloud-} item)
     */
    public static int of(Float progress, Long recentTime, boolean remote) {
        if (remote) {
            return NONE;
        }
        final float p = valid(progress);
        if (p >= FINISHED_AT) {
            return FINISHED;
        }
        if (p > 0) {
            return READING;
        }
        if (recentTime == null || recentTime <= 0) {
            return NEW;
        }
        // opened (it has a time) but at no page yet: an empty line would only be noise
        return NONE;
    }

    /** The share of the line to fill, 0..1 (a value above 1 from an old import counts as 1). */
    public static float fraction(Float progress) {
        return Math.min(1f, valid(progress));
    }

    /**
     * The progress in whole percent for words ("42% read"): rounded as the list rows do, never 0
     * for a book that was opened, never 100 for one not finished.
     */
    public static int percent(Float progress) {
        final float p = fraction(progress);
        if (p <= 0) {
            return 0;
        }
        final int percent = Math.round(100f * p);
        if (p < FINISHED_AT) {
            return Math.max(1, Math.min(99, percent));
        }
        return Math.min(100, percent);
    }

    private static float valid(Float progress) {
        if (progress == null || progress.isNaN() || progress <= 0) {
            return 0;
        }
        return progress;
    }
}
