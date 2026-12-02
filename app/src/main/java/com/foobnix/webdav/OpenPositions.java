package com.foobnix.webdav;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.LOG;
import com.foobnix.model.AppBook;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.wrapper.DocumentController;

import org.ebookdroid.common.settings.books.SharedBooks;

import java.util.ArrayList;
import java.util.List;

/**
 * Where another device left a book, without making the reader wait for it.
 * <p>
 * DHP 2026-12-03: "I want the book to open right away, don't make the user wait any moment".
 * A book used to wait up to 1.5 s for the shared positions before it opened. Now it opens at
 * the position known here while the positions sync in the background
 * ({@link WebDav#refreshPositionsAsync}).
 * <ul>
 * <li>For the first {@link #HOLD_MS} after the book shows, while the answer has not come, a
 * touch on the book is held: the page stays, a small "Syncing with server" note shows at the
 * top (DHP: "if the user turns a page within 2 s, hold the page a bit, show a small loading on
 * top"). When the answer comes, or the time is up, the book goes to the other device's page if
 * it read further on since (the usual note with its undo, {@link BookSync}); otherwise the held
 * touch is played to the book as it was made, so the page turns then.</li>
 * <li>After that, an answer that comes within {@link #WINDOW_MS} still moves the book, as long
 * as the reader has not turned a page; once they read on, their page stays.</li>
 * </ul>
 * One book at a time, on the main thread except {@link #begin}.
 */
public final class OpenPositions {

    /** How long after the book shows a touch on it is held for the answer. */
    static final long HOLD_MS = 2_000;

    /** How long the note says where the book jumped. */
    static final long JUMPED_NOTE_MS = 3_000;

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
        AppBook elsewhere;
        DocumentController dc;
        int firstPage = -1;
        boolean moved;
        boolean done;
        /** No sync of its own started (a full sync was running): nothing to hold for, a pull may still come. */
        boolean noHold;
        Hold hold;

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
                    || a.getIntent().getFloatExtra(DocumentController.EXTRA_PERCENT, 0f) > 0f
                    || !WebDav.isEnabled(a.getApplicationContext())) {
                return;
            }
            final Pending p = new Pending(path, SharedBooks.load(path).t);
            MAIN.post(() -> pending = p);
            final boolean started = WebDav.refreshPositionsAsync(a.getApplicationContext(), changed -> {
                // whatever brought them (this sync, or the book's own pull that came first), the
                // files hold the other devices' reads now: compared with what was known before
                final AppBook there = SharedBooks.newestElsewhere(path);
                MAIN.post(() -> {
                    p.synced = true;
                    p.elsewhere = there;
                    check(p);
                });
            });
            if (!started) {
                // a full sync runs (or Wi-Fi only without Wi-Fi): nothing to hold the page for;
                // a pull of the book that brings positions still comes here (pulled)
                MAIN.post(() -> p.noHold = true);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The reader shows the book (BookSync.shown). */
    static void shown(DocumentController dc) {
        final Pending p = pending;
        if (p == null || p.done || dc.getCurrentBook() == null || !p.path.equals(dc.getCurrentBook().getPath())) {
            return;
        }
        p.dc = dc;
        if (!p.synced && !p.noHold && p.hold == null) {
            p.hold = Hold.over(dc.getActivity());
            if (p.hold != null) {
                MAIN.postDelayed(p.hold.timeUp = () -> {
                    // no answer in time: the touch goes to the book, the jump rule below still applies
                    endHold(p, true);
                }, HOLD_MS);
            }
        }
        check(p);
    }

    /**
     * The book's own pull (BookSync.pulled, on showing it) brought positions while the open is
     * still pending: they are judged here, against the read known before the book opened, since
     * opening itself dated this device's record (DHP 2026-12-03: no jump was seen). False when
     * no open is pending for {@code book}.
     */
    static boolean pulled(DocumentController dc, String book) {
        final Pending p = pending;
        if (p == null || p.done || book == null || !p.path.equals(book)) {
            return false;
        }
        p.synced = true;
        p.elsewhere = SharedBooks.newestElsewhere(book);
        if (p.dc == null) {
            p.dc = dc;
        }
        check(p);
        return true;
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
        String jumped = null;
        if (p.elsewhere != null && !p.moved && SystemClock.uptimeMillis() - p.started <= WINDOW_MS) {
            jumped = BookSync.followAfterOpen(p.dc, p.knownBefore, p.elsewhere);
        }
        // a held touch was meant for the page they opened on: after a jump it is dropped, and
        // the "syncing" note says where the book went (DHP 2026-12-03)
        endHold(p, jumped == null, jumped);
    }

    private static void endHold(Pending p, boolean replay) {
        endHold(p, replay, null);
    }

    private static void endHold(Pending p, boolean replay, String jumped) {
        final Hold hold = p.hold;
        if (hold == null) {
            return;
        }
        p.hold = null;
        if (hold.timeUp != null) {
            MAIN.removeCallbacks(hold.timeUp);
        }
        hold.end(replay, jumped);
    }

    /**
     * A clear layer over the book that keeps the touches made on it while the positions are on
     * their way, with a small note at the top once there is one.
     */
    private static final class Hold extends View {

        private final FrameLayout content;
        private final List<MotionEvent> held = new ArrayList<>();
        private View note;
        Runnable timeUp;

        private Hold(Context c, FrameLayout content) {
            super(c);
            this.content = content;
        }

        static Hold over(Activity a) {
            if (a == null || a.isFinishing()) {
                return null;
            }
            final FrameLayout content = a.findViewById(android.R.id.content);
            if (content == null) {
                return null;
            }
            final Hold hold = new Hold(a, content);
            content.addView(hold, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            return hold;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            held.add(MotionEvent.obtain(event));
            if (note == null) {
                note = showNote();
            }
            return true;
        }

        private View showNote() {
            final Context c = getContext();
            final int pad = Dips.dpToPx(8);
            final LinearLayout bar = new LinearLayout(c);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(pad + pad / 2, pad / 2 + 2, pad + pad / 2, pad / 2 + 2);
            final GradientDrawable bubble = new GradientDrawable();
            bubble.setColor(0xe0323232);
            bubble.setCornerRadius(Dips.dpToPx(16));
            bar.setBackground(bubble);

            final ProgressBar spinner = new ProgressBar(c, null, android.R.attr.progressBarStyleSmall);
            spinner.setId(R.id.syncHoldSpinner);
            spinner.setIndeterminate(true);
            final int size = Dips.dpToPx(16);
            bar.addView(spinner, new LinearLayout.LayoutParams(size, size));

            final TextView text = new TextView(c);
            text.setId(R.id.syncHoldText);
            text.setTextColor(Color.WHITE);
            text.setTextSize(13);
            text.setText(R.string.sync_holding);
            text.setPadding(pad, 0, 0, 0);
            bar.addView(text);

            final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            params.topMargin = Dips.dpToPx(56);
            content.addView(bar, params);
            return bar;
        }

        /**
         * Takes the layer away; with {@code replay}, the touches it kept go to the book as they
         * were made. With {@code jumped} (the book went to another device's page) the note, if it
         * shows, says so for a moment instead of going at once.
         */
        void end(boolean replay, String jumped) {
            try {
                if (note != null) {
                    if (jumped != null) {
                        final View bar = note;
                        bar.findViewById(R.id.syncHoldSpinner).setVisibility(View.GONE);
                        final TextView text = bar.findViewById(R.id.syncHoldText);
                        text.setPadding(0, 0, 0, 0);
                        text.setText(jumped);
                        bar.postDelayed(() -> bar.animate().alpha(0).setDuration(200)
                                .withEndAction(() -> content.removeView(bar)), JUMPED_NOTE_MS);
                    } else {
                        content.removeView(note);
                    }
                }
                content.removeView(this);
                if (replay) {
                    for (MotionEvent event : held) {
                        content.dispatchTouchEvent(event);
                    }
                }
            } catch (Exception e) {
                LOG.e(e);
            } finally {
                for (MotionEvent event : held) {
                    event.recycle();
                }
                held.clear();
            }
        }
    }
}
