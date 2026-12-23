package com.foobnix.webdav;

/**
 * A book that opened before the other devices' positions were in ({@link OpenPositions}): what the
 * reader did with it since, and what is known of the positions. Pure, JVM-tested.
 * <p>
 * Showing the page a book opens at is not a read of this device: turning a page is. Dated "now",
 * that record was saved a second after opening, beat the other device's read in the merge however
 * much further that one was, and went up to the server as the newest. So the first page keeps the
 * time of the read the book was left with ({@link #keepsTime}), and goes on keeping it when the
 * book stays: whenever a newer read arrives later, it still is the newer one.
 * <p>
 * The positions are judged once that first page is up ({@link #canJudge}), also when they were in
 * before it: a reader without a page yet cannot go to another one. A sync that failed says nothing
 * about them ({@link #answered}): the open goes on waiting, until a newer read turns up
 * ({@link #found}), another sync brings them, or a page is turned.
 */
final class OpenRead {

    /** The newest read known here before the book opened. */
    final long knownBefore;

    private int firstPage = -1;
    private boolean settled;
    private boolean noSync;
    private boolean moved;
    private boolean over;

    OpenRead(long knownBefore) {
        this.knownBefore = knownBefore;
    }

    /** Whether {@code page} (1-based), about to show, keeps the time of the read the book was left with. */
    boolean keepsTime(int page) {
        return !over && !moved && (firstPage < 0 || page == firstPage);
    }

    /** {@code page} (1-based) shows: a second page means the reader read on. True for the first page. */
    boolean shown(int page) {
        if (firstPage < 0) {
            firstPage = page;
            return true;
        }
        if (page != firstPage) {
            moved = true;
        }
        return false;
    }

    /** The sync started for this open ended: {@code ok} when the other devices' positions are in. */
    void answered(boolean ok) {
        if (ok) {
            settled = true;
        } else {
            noSync = true;
        }
    }

    /** No sync was started for this open (a full sync is running, or none may run now). */
    void noSync() {
        noSync = true;
    }

    /** Whether an answer may come any moment, so that a touch is worth holding for it. */
    boolean awaitsAnswer() {
        return !over && !settled && !noSync;
    }

    /** Whether this open still waits for the positions, whoever brings them. */
    boolean isWaiting() {
        return !over && !settled;
    }

    /**
     * Whether nobody may say when the positions are in: a full sync may have brought them before
     * the book showed. The shared file is looked at then.
     */
    boolean mustLook() {
        return isWaiting() && noSync;
    }

    /** The shared file holds a read of {@code time}: newer than the one known before, it is what this open waited for. */
    void found(long time) {
        if (time > knownBefore) {
            settled = true;
        }
    }

    /** Whether the open can be settled now: the book goes to the other device's page, or stays. */
    boolean canJudge() {
        return !over && firstPage >= 0 && (settled || moved);
    }

    /** Whether the reader turned a page since the book opened: their page stays then. */
    boolean moved() {
        return moved;
    }

    /** Judged: a book open like any other. */
    void end() {
        over = true;
    }

    boolean over() {
        return over;
    }
}
