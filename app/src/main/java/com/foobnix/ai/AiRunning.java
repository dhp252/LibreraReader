package com.foobnix.ai;

/**
 * Which AI task of the open book the ✦ menu says is going on, and the word in its pill (no
 * Android here, so it is unit tested).
 * <p>
 * DHP 2026-12-09: the menu showed "Mark the whole book · running…" and "Mark key passages ·
 * running…" at once, both cut off, and did not say which task ran. Key passages of a chapter and
 * of the whole book share one task key, so both rows took its state; now the task says which one
 * it is ({@link AiProgress#wholeBook}) and the state is a pill, not words added to the name.
 */
public final class AiRunning {

    /** What the pill of a busy task says. */
    public enum Pill {
        /** Running, step {@code step} of {@code steps}: "3 of 12". */
        STEP,
        /** Running, steps not counted: "Running". */
        RUNNING,
        /** Between two runs (network, batch, paused by Android): "Waiting". */
        WAITING,
        /** Queued, not started yet: "Queued". */
        QUEUED
    }

    private AiRunning() {
    }

    /** The pill of a busy task, from {@link AiProgress#state}, {@link AiProgress#stepOf} and {@link AiProgress#status}. */
    public static Pill pill(int state, int step, int steps, String waitStatus) {
        if (state == AiProgress.RUNNING) {
            return steps > 0 && step > 0 ? Pill.STEP : Pill.RUNNING;
        }
        return waitStatus == null || waitStatus.isEmpty() ? Pill.QUEUED : Pill.WAITING;
    }

    /** The kind of a task key ({@link AiTask#key}: "kind:book"). */
    public static String kindOf(String key) {
        final int i = key == null ? -1 : key.indexOf(':');
        return i < 0 ? "" : key.substring(0, i);
    }

    /** The book name of a task key ({@link AiTask#key}: "kind:book"). */
    public static String bookOf(String key) {
        final int i = key == null ? -1 : key.indexOf(':');
        return i < 0 ? "" : key.substring(i + 1);
    }

    /** A book name as a reader knows it: its file name without the extension. */
    public static String shownBook(String bookName) {
        if (bookName == null) {
            return "";
        }
        final int dot = bookName.lastIndexOf('.');
        return dot > 0 && bookName.length() - dot <= 6 ? bookName.substring(0, dot) : bookName;
    }

    /** "Mark the whole book" is the running one: a whole-book run, or one whose scope is not known. */
    public static boolean marksBook(boolean busy, Boolean wholeBook) {
        return busy && !Boolean.FALSE.equals(wholeBook);
    }

    /** "Mark key passages" (this chapter) is the running one: a chapter run, or one whose scope is not known. */
    public static boolean marksChapter(boolean busy, Boolean wholeBook) {
        return busy && !Boolean.TRUE.equals(wholeBook);
    }
}
