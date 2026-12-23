package com.foobnix.webdav;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.wrapper.DocumentController;

import org.ebookdroid.common.settings.SettingsManager;
import org.ebookdroid.common.settings.books.SharedBooks;

import java.lang.ref.WeakReference;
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
 * <li>After that, an answer still moves the book, as long as the reader has not turned a page;
 * once they read on, their page stays.</li>
 * </ul>
 * The page the book opened at is not a read of this device: its record keeps the time it had
 * ({@link OpenRead}) until a page is turned, or it would beat the read it is waiting for, and one
 * that comes later still. Whatever settles the open (this sync, the book's own pull, a full sync on
 * its way), the shared file is looked at then. From then on it is a book open like any other, which
 * follows a newer read ({@link BookSync}).
 * <p>
 * One book at a time, on the main thread except {@link #begin}.
 */
public final class OpenPositions {

    /** How long after the book shows a touch on it is held for the answer. */
    static final long HOLD_MS = 2_000;

    /** How long the note says where the book jumped. */
    static final long JUMPED_NOTE_MS = 3_000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Pending pending;

    private OpenPositions() {
    }

    private static final class Pending {
        final String path;
        final OpenRead read;
        /** The screen it opens in: the same book in another one, opened later, is another open. */
        final WeakReference<Activity> activity;
        private WeakReference<DocumentController> dc = new WeakReference<>(null);
        Hold hold;

        Pending(Activity activity, String path, long knownBefore) {
            this.activity = new WeakReference<>(activity);
            this.path = path;
            this.read = new OpenRead(knownBefore);
        }

        void setReader(DocumentController reader) {
            if (dc.get() != reader) {
                dc = new WeakReference<>(reader);
            }
        }

        /** The reader that shows the book, once it does; null before, and when it is gone. */
        DocumentController reader() {
            return dc.get();
        }
    }

    /**
     * On the thread that opens the book, before its position is read: notes the newest read known
     * here and starts the positions sync, returning at once. Not for a book opened at a set place
     * (a bookmark, a search hit, page 1 always).
     */
    public static void begin(Activity a, String path) {
        try {
            if (a == null || path == null) {
                return;
            }
            final AppBook record = SharedBooks.load(path);
            // an earlier reader's first page or jump: this open says itself whether its page is a read
            record.opened();
            if (AppState.get().isAlwaysOpenOnPage1
                    || a.getIntent().getFloatExtra(DocumentController.EXTRA_PERCENT, 0f) > 0f
                    || !WebDav.isEnabled(a.getApplicationContext())) {
                MAIN.post(() -> pending = null);
                return;
            }
            final Pending p = new Pending(a, path, record.t);
            MAIN.post(() -> pending = p);
            final boolean started = WebDav.refreshPositionsAsync(a.getApplicationContext(), ok -> MAIN.post(() -> {
                keepRecord(p);
                p.read.answered(ok);
                if (!ok) {
                    look(p);
                }
                check(p);
                if (!ok) {
                    // no network: nothing to hold the page for, the touch goes to the book
                    endHold(p, true);
                }
            }));
            if (!started) {
                // a full sync runs (or Wi-Fi only without Wi-Fi): nothing to hold the page for;
                // when it has the positions, or a pull of the book does, they come here (pulled)
                MAIN.post(p.read::noSync);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The reader shows the book (BookSync.shown). */
    static void shown(DocumentController dc) {
        final Pending p = pendingOf(dc);
        if (p == null) {
            return;
        }
        p.setReader(dc);
        if (p.read.awaitsAnswer() && p.hold == null) {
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
     * still pending: they are judged here, against the read known before the book opened
     * (DHP 2026-12-03: no jump was seen). False when no open is pending in {@code dc}.
     */
    static boolean pulled(DocumentController dc) {
        final Pending p = pendingOf(dc);
        if (p == null || p.read.moved()) {
            return false;
        }
        p.setReader(dc);
        p.read.answered(true);
        check(p);
        return true;
    }

    /** The open still waiting for the positions, if it is the one {@code dc} shows; else null. */
    private static Pending pendingOf(DocumentController dc) {
        final Pending p = pending;
        if (p == null || p.read.over() || dc.getActivity() == null || p.activity.get() != dc.getActivity()
                || dc.getCurrentBook() == null || !p.path.equals(dc.getCurrentBook().getPath())) {
            return null;
        }
        return p;
    }

    /**
     * Whether the page about to show is the one the book opened at, with the positions still on
     * their way: its record keeps the time of the read it was left with ({@link OpenRead}).
     */
    public static boolean keepsTime(DocumentController dc, int page) {
        final Pending p = pendingOf(dc);
        return p != null && p.read.keepsTime(page);
    }

    /** Every page the reader shows (DocumentController.saveCurrentPage): a second page means they read on. */
    public static void pageShown(DocumentController dc) {
        final Pending p = pendingOf(dc);
        if (p == null || p.reader() != dc || dc.getPageCount() <= 0) {
            return;
        }
        if (p.read.shown(dc.getCurentPageFirst1())) {
            // the first page is up: positions that came before it are judged now, once the
            // reader is done showing it
            MAIN.post(() -> {
                if (p.read.mustLook()) {
                    look(p);
                }
                check(p);
            });
        } else if (p.read.moved()) {
            MAIN.post(() -> check(p));
        }
    }

    /**
     * The sync read every record anew. The reader keeps the one it saves to (as in
     * BookSync.pulled): coming back to the screen it would go by the new one, without the note.
     */
    private static void keepRecord(Pending p) {
        final AppBook mine = SettingsManager.getBookSettings();
        final DocumentController dc = p.reader();
        // a reader closed meanwhile keeps nothing: the library goes by what the sync brought
        if (p == pending && dc != null && dc.getActivity() != null && !dc.getActivity().isFinishing() && mine != null
                && ExtUtils.getFileName(p.path).equals(ExtUtils.getFileName(mine.path))) {
            SharedBooks.cache.put(ExtUtils.getFileName(p.path), mine);
        }
    }

    /** Whether a newer read is in the shared file already: then this open has what it waited for. */
    private static void look(Pending p) {
        if (p == pending && p.read.isWaiting()) {
            final AppBook there = SharedBooks.newestRead(p.path);
            if (there != null) {
                p.read.found(there.t);
            }
        }
    }

    /** Once the positions are settled and the book is on screen: it goes to the newer read, or stays. */
    private static void check(Pending p) {
        // not on screen at the moment (the app left, the screen off): judged when it comes back
        // (shown), and by the pull that coming back starts. Closed, or another book opened: never
        if (p != pending || !p.read.canJudge() || !isOnScreen(p)) {
            return;
        }
        p.read.end();
        pending = null;
        String jumped = null;
        if (!p.read.moved()) {
            // when it stays, the record keeps its old time: nothing was read here yet, and a newer
            // read that is only offered (JumpRule.OFFER) or still on its way must not lose to it
            final AppBook there = SharedBooks.newestRead(p.path);
            if (there != null) {
                jumped = BookSync.followAfterOpen(p.reader(), p.read.knownBefore, there);
            }
        }
        // a held touch was meant for the page they opened on: after a jump it is dropped, and
        // the "syncing" note says where the book went (DHP 2026-12-03)
        endHold(p, jumped == null, jumped);
    }

    /** Whether the reader shows this book now, and keeps its record. */
    private static boolean isOnScreen(Pending p) {
        final DocumentController dc = p.reader();
        if (dc == null || !BookSync.isShown(dc) || dc.getActivity() == null || dc.getActivity().isFinishing()) {
            return false;
        }
        final AppBook current = SettingsManager.getBookSettings();
        return current != null
                && ExtUtils.getFileName(p.path).equals(ExtUtils.getFileName(current.path));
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
