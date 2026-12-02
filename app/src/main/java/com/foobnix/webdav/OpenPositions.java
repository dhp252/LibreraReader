package com.foobnix.webdav;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.foobnix.android.utils.LOG;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.wrapper.DocumentController;

import org.ebookdroid.common.settings.books.SharedBooks;

/**
 * Where another device left a book, without making the reader wait for it.
 * <p>
 * DHP 2026-12-03: "I want the book to open right away, don't make the user wait any moment".
 * A book used to wait up to 1.5 s for the shared positions before it opened. Now it opens at
 * the position known here while the positions sync in the background
 * ({@link WebDav#refreshPositionsAsync}); when they come and another device read further on
 * since, the book goes there with the usual note and its undo ({@link BookSync}), as long as
 * the reader has not turned a page yet and it comes within {@link #WINDOW_MS}. Later than that,
 * or once they read on, the page they are on stays.
 * <p>
 * One book at a time, on the main thread except {@link #begin}.
 */
public final class OpenPositions {

    /** After this long the positions are too late to move a book the reader is already reading. */
    static final long WINDOW_MS = 15_000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Pending pending;

    private OpenPositions() {
    }

    private static final class Pending {
        final String path;
        final long knownBefore;
        final long started = SystemClock.uptimeMillis();
        boolean synced;
        com.foobnix.model.AppBook elsewhere;
        DocumentController dc;
        int firstPage = -1;
        boolean moved;
        boolean done;

        Pending(String path, long knownBefore) {
            this.path = path;
            this.knownBefore = knownBefore;
        }
    }

    /**
     * On the thread that opens the book, before its position is read: notes the newest read known
     * here and starts the positions sync, returning at once. Not for a book opened at a set place
     * (a bookmark, a search hit, page 1 always).
     */
    public static void begin(Activity a, String path) {
        try {
            if (a == null || path == null || AppState.get().isAlwaysOpenOnPage1
                    || a.getIntent().getFloatExtra(DocumentController.EXTRA_PERCENT, 0f) > 0f) {
                return;
            }
            final Pending p = new Pending(path, SharedBooks.load(path).t);
            MAIN.post(() -> pending = p);
            WebDav.refreshPositionsAsync(a.getApplicationContext(), changed -> {
                final com.foobnix.model.AppBook there = changed ? SharedBooks.newestElsewhere(path) : null;
                MAIN.post(() -> {
                    p.synced = true;
                    p.elsewhere = there;
                    check(p);
                });
            });
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The reader shows the book (BookSync.shown). */
    static void shown(DocumentController dc) {
        final Pending p = pending;
        if (p == null || dc.getCurrentBook() == null || !p.path.equals(dc.getCurrentBook().getPath())) {
            return;
        }
        p.dc = dc;
        check(p);
    }

    /** Every page the reader shows (DocumentController.saveCurrentPage): a second page means they read on. */
    public static void pageShown(DocumentController dc) {
        final Pending p = pending;
        if (p == null || p.done || dc.getCurrentBook() == null || !p.path.equals(dc.getCurrentBook().getPath())) {
            return;
        }
        final int page = dc.getCurentPageFirst1();
        if (p.firstPage < 0) {
            p.firstPage = page;
        } else if (page != p.firstPage) {
            p.moved = true;
        }
    }

    private static void check(Pending p) {
        if (p.done || !p.synced || p.dc == null) {
            return;
        }
        p.done = true;
        if (pending == p) {
            pending = null;
        }
        if (p.elsewhere == null || p.moved || SystemClock.uptimeMillis() - p.started > WINDOW_MS) {
            return;
        }
        BookSync.followAfterOpen(p.dc, p.knownBefore, p.elsewhere);
    }
}
