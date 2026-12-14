package com.foobnix.ai;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import com.foobnix.android.utils.Apps;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Where a long AI task stands, for the screens that open while it runs (design-2026-10-25.md):
 * per task key, its state, the running job (in this process) and the screen attached to it. A
 * screen attached before the job starts gets it when it starts; a screen whose activity is gone is
 * left out. The job talks to the screen itself; this only hands the screen over.
 */
public final class AiProgress {

    public static final int WAITING = 0;
    public static final int RUNNING = 1;
    public static final int DONE = 2;
    public static final int FAILED = 3;
    public static final int CANCELLED = 4;

    /** What a running job lets a screen do. */
    public interface Attachable {
        void attach(Object screen, Activity owner);
    }

    /** A screen that also wants to hear when its task waits (between runs) or ends (cancelled). */
    public interface TaskScreen {
        void onWaiting(String status);

        void onEnded(int state, String message);
    }

    /** Hears a task change state (queued, runs, waits, ended), on the main thread: the reader's ✦ button. */
    public interface Listener {
        void onChanged(String key, int state);
    }

    private static final class Entry {
        int state = WAITING;
        String status = "";
        String message;
        /** Key passages: the whole book (TRUE), one chapter (FALSE), not known (null: queued before a restart). */
        Boolean wholeBook;
        /** The running job's last step: what it does, step {@code step} of {@code steps} (0: not counted). */
        String stepText = "";
        int step;
        int steps;
        /** When the state last changed ({@link #clock}): a task just queued is not taken for stale. */
        long since;
        Attachable job;
        /**
         * The job of the run started last under this key, kept after it ended or was cancelled:
         * that run's own end ({@link #endRun}) changes nothing once a newer run is queued.
         */
        Object run;
        Object screen;
        Activity owner;
    }

    /** The time in ms (a fixed clock in tests). */
    static volatile java.util.function.LongSupplier clock = System::currentTimeMillis;

    /** The main thread (a plain call in tests). */
    static volatile Executor main;

    private static final Map<String, Entry> entries = new HashMap<>();
    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static volatile String running;

    private AiProgress() {
    }

    public static void main(Runnable r) {
        Executor m = main;
        if (m == null) {
            final Handler handler = new Handler(Looper.getMainLooper());
            m = handler::post;
            main = m;
        }
        m.execute(r);
    }

    private static Entry entry(String key) {
        Entry e = entries.get(key);
        if (e == null) {
            e = new Entry();
            entries.put(key, e);
        }
        return e;
    }

    // --- the task's side (AiWork) ---

    /** The task was queued (or was already): waiting until it runs, unless it runs now. */
    public static void queued(String key) {
        queued(key, null);
    }

    /**
     * As {@link #queued(String)}, saying whether it is the whole book (key passages: one task key
     * serves a chapter and the whole book, and the ✦ menu marks only the row that runs).
     */
    public static void queued(String key, Boolean wholeBook) {
        synchronized (entries) {
            final Entry e = entry(key);
            if (e.state != RUNNING) {
                e.state = WAITING;
                e.since = clock.getAsLong();
                e.status = "";
                e.message = null;
                e.job = null;
                e.run = null;
                e.wholeBook = wholeBook;
                e.stepText = "";
                e.step = 0;
                e.steps = 0;
            }
        }
        changed(key);
    }

    /** The task's job runs: a screen waiting for it gets it. */
    public static void started(String key, Attachable job) {
        started(key, job, null);
    }

    /** As {@link #started(String, Attachable)}, saying whether it is the whole book (null: not known). */
    public static void started(String key, Attachable job, Boolean wholeBook) {
        start(key, job, wholeBook, false);
    }

    /**
     * As {@link #started(String, Attachable, Boolean)}, for a task's run: nothing changes, and
     * false is returned, when the reader cancelled the task while its run was on its way in (a
     * new request is queued first, {@link #queued}, so it is never taken for that).
     */
    public static boolean startRun(String key, Attachable job, Boolean wholeBook) {
        return start(key, job, wholeBook, true);
    }

    private static boolean start(String key, Attachable job, Boolean wholeBook, boolean unlessCancelled) {
        final Object screen;
        final Activity owner;
        synchronized (entries) {
            final Entry e = entry(key);
            if (unlessCancelled && e.state == CANCELLED) {
                return false;
            }
            e.state = RUNNING;
            e.since = clock.getAsLong();
            e.status = "";
            e.message = null;
            if (wholeBook != null) {
                e.wholeBook = wholeBook;
            }
            e.stepText = "";
            e.step = 0;
            e.steps = 0;
            e.job = job;
            e.run = job;
            screen = alive(e) ? e.screen : null;
            owner = e.owner;
            running = key;
        }
        if (screen != null) {
            job.attach(screen, owner);
        }
        changed(key);
        return true;
    }

    /**
     * The running job's progress (as its notification shows it): the ✦ menu's "Running now" row
     * says it. Screens hear it from the job itself, so no one is told here.
     */
    public static void step(String key, String status, int step, int steps) {
        synchronized (entries) {
            final Entry e = entry(key);
            e.stepText = status == null ? "" : status;
            e.step = Math.max(0, step);
            e.steps = Math.max(0, steps);
        }
    }

    /** Between two runs (network, a restart): the screen hears why it waits. */
    public static void waiting(String key, String status) {
        waiting(key, null, status);
    }

    /**
     * As {@link #waiting(String, String)}, from the end of the run of {@code job}: nothing changes
     * when the reader cancelled that run or a newer one is queued. Says whether it changed.
     */
    public static boolean waitRun(String key, Object job, String status) {
        return waiting(key, job, status);
    }

    private static boolean waiting(String key, Object run, String status) {
        final Object screen;
        synchronized (entries) {
            if (run != null && !isRun(entries.get(key), run)) {
                return false;
            }
            final Entry e = entry(key);
            e.state = WAITING;
            e.since = clock.getAsLong();
            e.status = status;
            e.job = null;
            screen = alive(e) ? e.screen : null;
            if (key.equals(running)) {
                running = null;
            }
        }
        if (screen instanceof TaskScreen) {
            toScreen(key, screen, () -> ((TaskScreen) screen).onWaiting(status));
        }
        changed(key);
        return true;
    }

    /** The task ended (done, failed, cancelled); the screen hears it when it wants to. */
    public static void ended(String key, int state, String message) {
        ended(key, null, state, message);
    }

    /**
     * As {@link #ended(String, int, String)}, from the end of the run of {@code job}: nothing
     * changes when the reader cancelled that run (it ended for everyone then) or a newer one is
     * queued. Says whether it changed.
     */
    public static boolean endRun(String key, Object job, int state, String message) {
        return ended(key, job, state, message);
    }

    /**
     * The reader cancelled the task: it ends now for the screens, the ✦ button and the menu,
     * whether it was queued, waiting for its turn or running. Before 2026-12-10 it ended only when
     * its run did, and a task cancelled while it waited (for the network, its batch, its turn)
     * never did: it stayed "Waiting" and a tap on its row showed it again instead of starting.
     *
     * @return the job running it in this process, to be stopped at once, or null
     */
    public static Attachable cancel(String key, String message) {
        final Object screen;
        final Attachable job;
        synchronized (entries) {
            final Entry e = entries.get(key);
            if (e == null || (e.state != WAITING && e.state != RUNNING)) {
                return null;
            }
            job = e.job;
            e.state = CANCELLED;
            e.since = clock.getAsLong();
            e.status = "";
            e.message = message;
            e.job = null;
            e.stepText = "";
            e.step = 0;
            e.steps = 0;
            screen = alive(e) ? e.screen : null;
            if (key.equals(running)) {
                running = null;
            }
        }
        if (screen instanceof TaskScreen) {
            toScreen(key, screen, () -> ((TaskScreen) screen).onEnded(CANCELLED, message));
        }
        changed(key);
        return job;
    }

    /** Whether {@code e} still belongs to the run of {@code job}, not cancelled. */
    private static boolean isRun(Entry e, Object job) {
        return e != null && e.run == job && e.state != CANCELLED;
    }

    private static boolean ended(String key, Object run, int state, String message) {
        final Object screen;
        synchronized (entries) {
            if (run != null && !isRun(entries.get(key), run)) {
                return false;
            }
            final Entry e = entry(key);
            e.state = state;
            e.since = clock.getAsLong();
            e.message = message;
            e.job = null;
            screen = alive(e) ? e.screen : null;
            if (key.equals(running)) {
                running = null;
            }
        }
        if (screen instanceof TaskScreen) {
            toScreen(key, screen, () -> ((TaskScreen) screen).onEnded(state, message));
        }
        changed(key);
        return true;
    }

    public static void listen(Listener l) {
        listeners.add(l);
    }

    public static void unlisten(Listener l) {
        listeners.remove(l);
    }

    private static void changed(String key) {
        if (listeners.isEmpty()) {
            return;
        }
        main(() -> {
            final int state = state(key);
            for (Listener l : listeners) {
                try {
                    l.onChanged(key, state);
                } catch (RuntimeException e) {
                    failed(e);
                }
            }
        });
    }

    /**
     * Tells a screen on the main thread, if it is still the task's screen and its activity is
     * still there when the call runs: the reader may have closed since the task's thread asked
     * (a dialog dismissed on a window that is gone crashed the app). A failing screen is logged.
     */
    private static void toScreen(String key, Object screen, Runnable call) {
        main(() -> {
            synchronized (entries) {
                final Entry e = entries.get(key);
                if (e == null || e.screen != screen || !alive(e)) {
                    return;
                }
            }
            try {
                call.run();
            } catch (RuntimeException e) {
                failed(e);
            }
        });
    }

    private static void failed(RuntimeException e) {
        android.util.Log.e("AiProgress", "a screen of an AI task failed", e);
    }

    // --- a screen's side ---

    /** A screen shows the task: it gets the running job now, or when it starts. */
    public static void attach(String key, Activity owner, Object screen) {
        final Attachable job;
        synchronized (entries) {
            final Entry e = entry(key);
            e.screen = screen;
            e.owner = owner;
            job = e.job;
        }
        if (job != null) {
            job.attach(screen, owner);
        }
    }

    /** The screen closes: the task goes on without it. */
    public static void detach(String key, Object screen) {
        final Attachable job;
        synchronized (entries) {
            final Entry e = entries.get(key);
            if (e == null || e.screen != screen) {
                return;
            }
            e.screen = null;
            e.owner = null;
            job = e.job;
        }
        if (job != null) {
            job.attach(null, null);
        }
    }

    public static int state(String key) {
        synchronized (entries) {
            final Entry e = entries.get(key);
            return e == null ? -1 : e.state;
        }
    }

    public static String status(String key) {
        synchronized (entries) {
            final Entry e = entries.get(key);
            return e == null ? "" : e.status;
        }
    }

    /** Key passages: whether the task is the whole book; null when not known. */
    public static Boolean wholeBook(String key) {
        synchronized (entries) {
            final Entry e = entries.get(key);
            return e == null ? null : e.wholeBook;
        }
    }

    /** The running job's last step, as {@code {step, steps}} (0, 0 when not counted or not running). */
    public static int[] stepOf(String key) {
        synchronized (entries) {
            final Entry e = entries.get(key);
            return e == null || e.state != RUNNING ? new int[]{0, 0} : new int[]{e.step, e.steps};
        }
    }

    /** What the running job does now ("" when not known or not running). */
    public static String stepText(String key) {
        synchronized (entries) {
            final Entry e = entries.get(key);
            return e == null || e.state != RUNNING ? "" : e.stepText;
        }
    }

    /**
     * Whether the task says it is queued or waiting, while no job of it runs in this process, and
     * has said so for at least {@code forMs}: a task whose work may be gone (cancelled while it
     * waited its turn, or never started). {@link AiWork#forgetStale} asks WorkManager about it.
     */
    public static boolean idleBusy(String key, long forMs) {
        synchronized (entries) {
            final Entry e = entries.get(key);
            return e != null && e.job == null && (e.state == WAITING || e.state == RUNNING)
                    && clock.getAsLong() - e.since >= forMs;
        }
    }

    /** Whether the task is queued, waiting or running. */
    public static boolean isBusy(String key) {
        final int state = state(key);
        return state == RUNNING || state == WAITING;
    }

    /** Whether the task's job runs in this process now. */
    public static boolean isRunning(String key) {
        synchronized (entries) {
            final Entry e = entries.get(key);
            return e != null && e.state == RUNNING && e.job != null;
        }
    }

    /** The keys of every task queued, waiting or running (the menu's pills), of any book. */
    public static java.util.List<String> busyKeys() {
        final java.util.List<String> out = new java.util.ArrayList<>();
        synchronized (entries) {
            for (Map.Entry<String, Entry> e : entries.entrySet()) {
                if (e.getValue().state == RUNNING || e.getValue().state == WAITING) {
                    out.add(e.getKey());
                }
            }
        }
        return out;
    }

    /** The key of the task running now, or null. */
    public static String running() {
        return running;
    }

    private static boolean alive(Entry e) {
        return e.screen != null && (e.owner == null || !Apps.isDestroyedActivity(e.owner));
    }

    /** For tests: forget everything. */
    static void clear() {
        synchronized (entries) {
            entries.clear();
            running = null;
        }
        listeners.clear();
    }
}
