package com.foobnix.canvas.library;

/**
 * The numbers under the title of the Continue reading card (library idea 13): "42% · page 61 of
 * 146", or "42%" when the page count is not known.
 * <p>
 * Pure (no Android types), so it is tested on the JVM.
 */
public final class ContinueLine {

    private ContinueLine() {
    }

    /** The page the reader is on, 1..pages; 0 when the page count or the progress is not known. */
    public static int page(Float progress, Integer pages) {
        if (pages == null || pages <= 0 || CoverState.fraction(progress) <= 0) {
            return 0;
        }
        final int page = Math.round(CoverState.fraction(progress) * pages);
        return Math.max(1, Math.min(pages, page));
    }

    /** Whole percent, 0 when the book was not started; same rounding as the cover marks. */
    public static int percent(Float progress) {
        return CoverState.percent(progress);
    }

    /**
     * Whether there is a place to continue from: the book has a reading position (a progress
     * record: its time, or a progress above nothing). A book whose progress was reset has none
     * and is not offered on the card; a book just opened on its first page has a record and is.
     *
     * @param progress   the record's progress, 0 for none
     * @param recordTime when the record was written, 0 for no record
     */
    public static boolean started(float progress, long recordTime) {
        return progress > 0 || recordTime > 0;
    }

    /** A book that was read to the end. */
    public static boolean finished(Float progress) {
        return CoverState.fraction(progress) >= CoverState.FINISHED_AT;
    }

    /**
     * The line itself, from three formats: {@code both} (percent, page, pages), {@code onlyPercent}
     * (percent); null when the book was not started.
     */
    public static String text(Float progress, Integer pages, String both, String onlyPercent) {
        final int percent = percent(progress);
        if (percent <= 0) {
            return null;
        }
        final int page = page(progress, pages);
        if (page > 0) {
            return String.format(both, percent, page, pages);
        }
        return String.format(onlyPercent, percent);
    }
}
