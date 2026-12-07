package com.foobnix.webdav;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;

/**
 * The books being fetched from the WebDAV server for the WebDAV tab: one at a time from a queue
 * ("Download all"), one whose cover badge was tapped ({@link #download}), or one the reader
 * tapped to open ({@link #fetchNow}). It keeps each book's state and percent so the cover can
 * show them, outside any screen: leaving the tab does not stop it (the app being killed does).
 * <p>
 * The "run" is what the "Download all" status line counts ("3 of 12") and its Stop button
 * stops: only books added by {@link #enqueue}. A book fetched from its badge or by a tap is not
 * part of it (DHP 2026-12-05): the cover shows its own progress and its own cancel, so the run's
 * numbers and Stop stay about the books the reader asked for in one go.
 * <p>
 * It also remembers for a minute which books just arrived (by server path and by local path),
 * so a cover can flash a tick when its book is here.
 * <p>
 * Free of Android types, so it is tested on the JVM. The fetch itself is a {@link Fetcher}
 * given by the caller.
 */
public final class WebDavDownloads {

    public static final int NONE = 0;
    public static final int QUEUED = 1;
    public static final int ACTIVE = 2;

    /** How long a cover shows the tick after its book arrived. */
    public static final long JUST_ARRIVED_MS = 1500;
    /**
     * How long an arrival is remembered: the tab's list is read again after an arrival, and
     * until then the server-only item of a book already here must not offer the download again.
     */
    static final long ARRIVED_KEEP_MS = 60_000;

    /** Fetches one book; reports progress and stops (IOException) when cancelled. */
    public interface Fetcher {
        void fetch(WebDavClient.Entry entry, WebDavClient.Progress progress, WebDavClient.Cancel cancel) throws IOException;

        /**
         * Where the book lands on this device, so the cover of its local item can show that it
         * just arrived; null when not known. Must not throw.
         */
        default String localPathOf(WebDavClient.Entry entry) {
            return null;
        }
    }

    /** How one book fetched by {@link #download} or {@link #fetchNow} ended; called on the fetching thread. */
    public interface Outcome {
        /**
         * @param arrived the book is on this device now
         * @param error   why it is not; null when it arrived or was cancelled
         */
        void ended(WebDavClient.Entry entry, boolean arrived, String error);
    }

    /** {@code serverPath} is the book that changed, null when the queue as a whole did. May be called on any thread. */
    public interface Listener {
        void changed(String serverPath);
    }

    private static final long TICK_MS = 80;

    /** Ranks: the worker takes the waiting book of the lowest rank, in the order added among equals. */
    private static final long RANK_SINGLE = 1L << 40;
    private static final long RANK_RUN = Long.MAX_VALUE;

    private static final WebDavDownloads INSTANCE = new WebDavDownloads();

    private static final class Job {
        final WebDavClient.Entry entry;
        final Fetcher fetcher;
        Outcome outcome;
        volatile boolean cancelled;
        volatile boolean active;
        /** Part of the run ("Download all"); a book cancelled on its own leaves it. Read and written under the lock. */
        boolean queued;
        /** See {@link #RANK_SINGLE}; under the lock. */
        long rank = RANK_SINGLE;
        volatile long read;
        volatile long total = -1;
        long lastTick;
        /** Breaks off the request the fetch is waiting in ({@link WebDavClient.Cancel#onAbortable}); null before it started. */
        volatile Runnable abort;

        Job(WebDavClient.Entry entry, Fetcher fetcher) {
            this.entry = entry;
            this.fetcher = fetcher;
        }
    }

    private static final class Arrival {
        final String serverPath;
        final String localPath;
        final long at;

        Arrival(String serverPath, String localPath, long at) {
            this.serverPath = serverPath;
            this.localPath = localPath;
            this.at = at;
        }
    }

    public static WebDavDownloads get() {
        return INSTANCE;
    }

    WebDavDownloads() {
        this(System::currentTimeMillis);
    }

    /** @param clock the time arrivals are measured with (a fake one in tests) */
    WebDavDownloads(LongSupplier clock) {
        this.clock = clock;
    }

    private final LongSupplier clock;
    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** By server path and by local path, both keys to the same arrival. */
    private final Map<String, Arrival> arrivals = new HashMap<>();
    private Thread worker;
    private long ranks;
    /** What the run has finished since it was last empty, for the status line. */
    private int doneInRun;
    private int failedInRun;
    private int totalInRun;
    private String lastError;

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void fire(String path) {
        for (Listener l : listeners) {
            l.changed(path);
        }
    }

    // ---- reading -------------------------------------------------------------------------------

    public synchronized int stateOf(String serverPath) {
        final Job job = jobs.get(serverPath);
        return job == null ? NONE : job.active ? ACTIVE : QUEUED;
    }

    /** How much of the book is here, 0..1; -1 when the server did not say how long it is (or it has not begun). */
    public synchronized float fractionOf(String serverPath) {
        final Job job = jobs.get(serverPath);
        return job == null ? 0 : fraction(job.read, job.total);
    }

    /** Pure: the share read of a length, -1 when the length is unknown. */
    public static float fraction(long read, long total) {
        if (total <= 0) {
            return -1;
        }
        return Math.max(0f, Math.min(1f, (float) read / (float) total));
    }

    /** Books waiting or being fetched, of the run or not. */
    public synchronized int pending() {
        return jobs.size();
    }

    /** Books of the run ("Download all") waiting or being fetched. */
    public synchronized int queuePending() {
        int n = 0;
        for (Job job : jobs.values()) {
            if (job.queued) {
                n++;
            }
        }
        return n;
    }

    /** The server path of the run's book being fetched, null when none is. */
    public synchronized String activeQueuedPath() {
        for (Job job : jobs.values()) {
            if (job.queued && job.active) {
                return job.entry.path;
            }
        }
        return null;
    }

    /** Books that were in the run being worked off now (for "3 of 12"). */
    public synchronized int doneInRun() {
        return doneInRun;
    }

    public synchronized int totalInRun() {
        return totalInRun;
    }

    public synchronized int failedInRun() {
        return failedInRun;
    }

    public synchronized String lastError() {
        return lastError;
    }

    // ---- just arrived --------------------------------------------------------------------------

    /**
     * How long ago (ms) the book at {@code path} arrived, by its server path or its local path;
     * -1 when it did not arrive in the last minute (or was forgotten).
     */
    public synchronized long arrivedAgo(String path) {
        if (path == null) {
            return -1;
        }
        final Arrival arrival = arrivals.get(path);
        if (arrival == null) {
            return -1;
        }
        final long ago = clock.getAsLong() - arrival.at;
        if (ago >= ARRIVED_KEEP_MS) {
            forgetLocked(path);
            return -1;
        }
        // a clock set back counts as "now"
        return Math.max(0, ago);
    }

    /** The book at {@code path} (server or local path) arrived less than {@link #JUST_ARRIVED_MS} ago. */
    public synchronized boolean justArrived(String path) {
        final long ago = arrivedAgo(path);
        return ago >= 0 && ago < JUST_ARRIVED_MS;
    }

    /** Drops the arrival of a book (its local copy was removed, say), by its server or local path. */
    public void forget(String path) {
        synchronized (this) {
            forgetLocked(path);
        }
        fire(path);
    }

    private void forgetLocked(String path) {
        final Arrival arrival = arrivals.remove(path);
        if (arrival != null) {
            arrivals.remove(arrival.serverPath, arrival);
            if (arrival.localPath != null) {
                arrivals.remove(arrival.localPath, arrival);
            }
        }
    }

    private void arrivedLocked(String serverPath, String localPath) {
        final long now = clock.getAsLong();
        for (Iterator<Arrival> it = arrivals.values().iterator(); it.hasNext(); ) {
            if (now - it.next().at >= ARRIVED_KEEP_MS) {
                it.remove();
            }
        }
        forgetLocked(serverPath);
        final Arrival arrival = new Arrival(serverPath, localPath, now);
        arrivals.put(serverPath, arrival);
        if (localPath != null) {
            arrivals.put(localPath, arrival);
        }
    }

    // ---- the queue -----------------------------------------------------------------------------

    /**
     * Adds books to the run, in order, skipping those already waiting or being fetched (also a
     * book fetched from its badge: it comes anyway, outside the run's numbers).
     *
     * @return how many were added
     */
    public int enqueue(List<WebDavClient.Entry> entries, Fetcher fetcher) {
        int added = 0;
        synchronized (this) {
            if (runPendingLocked() == 0) {
                doneInRun = 0;
                failedInRun = 0;
                totalInRun = 0;
                lastError = null;
            }
            for (WebDavClient.Entry entry : entries) {
                if (entry.directory || jobs.containsKey(entry.path)) {
                    continue;
                }
                final Job job = new Job(entry, fetcher);
                job.queued = true;
                job.rank = RANK_RUN;
                jobs.put(entry.path, job);
                forgetLocked(entry.path);
                added++;
            }
            totalInRun += added;
            if (added > 0) {
                startWorkerLocked();
            }
        }
        for (WebDavClient.Entry entry : entries) {
            fire(entry.path);
        }
        fire(null);
        return added;
    }

    /**
     * Fetches one book in the background without opening it (its cover badge was tapped),
     * through the same worker as the run, so books still come one at a time. It goes before the
     * run's books still waiting (the reader picked this one), after other single books. Not
     * part of the run (see the class comment).
     *
     * @param outcome told how it ended; may be null
     * @return false when the book is already waiting or being fetched (nothing was done)
     */
    public boolean download(WebDavClient.Entry entry, Fetcher fetcher, Outcome outcome) {
        synchronized (this) {
            if (entry.directory || jobs.containsKey(entry.path)) {
                return false;
            }
            final Job job = new Job(entry, fetcher);
            job.outcome = outcome;
            job.rank = RANK_SINGLE + (++ranks);
            jobs.put(entry.path, job);
            forgetLocked(entry.path);
            startWorkerLocked();
        }
        fire(entry.path);
        fire(null);
        return true;
    }

    /**
     * A book waiting for the worker goes first (its cover was tapped: the reader wants to read
     * it now). It stays in the run when it was in it.
     *
     * @return false when it is not waiting (being fetched, or not there)
     */
    public synchronized boolean hurry(String serverPath) {
        final Job job = jobs.get(serverPath);
        if (job == null || job.active || job.cancelled) {
            return false;
        }
        job.rank = ++ranks;
        return true;
    }

    /**
     * Cancels one book: a waiting one is dropped at once, the one being fetched has its request
     * broken off (also while the server does not answer: {@link #abort}; no file is left:
     * {@link WebDavClient#download} deletes its ".part") and its state
     * goes back to {@link #NONE} when it has stopped. A book of the run leaves it, so its
     * numbers stay right ("3 of 11", and "finished" at the end when the rest arrived).
     *
     * @return false when the book was neither waiting nor being fetched
     */
    public boolean cancel(String serverPath) {
        final Job job;
        final boolean dropped;
        synchronized (this) {
            job = jobs.get(serverPath);
            if (job == null) {
                return false;
            }
            job.cancelled = true;
            if (job.queued) {
                job.queued = false;
                totalInRun = Math.max(0, totalInRun - 1);
            }
            dropped = !job.active;
            if (dropped) {
                jobs.remove(serverPath);
            }
        }
        if (dropped && job.outcome != null) {
            job.outcome.ended(job.entry, false, null);
        }
        if (!dropped) {
            abort(job);
        }
        fire(serverPath);
        fire(null);
        return true;
    }

    /**
     * Ends the request a cancelled fetch is waiting in. Without it a book whose server stopped
     * answering stays "being fetched" until the read times out (a minute), whatever the reader
     * taps. Called outside the lock.
     */
    private static void abort(Job job) {
        final Runnable abort = job.abort;
        if (abort != null) {
            try {
                abort.run();
            } catch (RuntimeException e) {
                // the fetch still stops at its next chunk
            }
        }
    }

    /**
     * Stops the run: its book being fetched and those waiting. Books fetched from their badge or
     * by a tap go on; each has its own cancel on its cover.
     */
    public void cancelAll() {
        final List<String> paths = new ArrayList<>();
        final List<Job> fetching = new ArrayList<>();
        synchronized (this) {
            for (Iterator<Map.Entry<String, Job>> it = jobs.entrySet().iterator(); it.hasNext(); ) {
                final Job job = it.next().getValue();
                if (!job.queued) {
                    continue;
                }
                job.cancelled = true;
                if (!job.active) {
                    paths.add(job.entry.path);
                    it.remove();
                } else {
                    fetching.add(job);
                }
            }
            // A run stopped short keeps a total above what came, which is how the status line
            // tells "stopped" from "finished": also when no book of the run was being fetched
            // (the worker was on a book from its badge) and the waiting ones were only dropped.
            totalInRun = doneInRun + failedInRun + Math.max(runActiveLocked(), paths.isEmpty() ? 0 : 1);
        }
        for (Job job : fetching) {
            abort(job);
        }
        for (String p : paths) {
            fire(p);
        }
        fire(null);
    }

    private int runPendingLocked() {
        int n = 0;
        for (Job job : jobs.values()) {
            if (job.queued) {
                n++;
            }
        }
        return n;
    }

    private int runActiveLocked() {
        int n = 0;
        for (Job job : jobs.values()) {
            if (job.queued && job.active) {
                n++;
            }
        }
        return n;
    }

    private void startWorkerLocked() {
        if (worker == null) {
            worker = new Thread(this::work, "@T WebDAV downloads");
            worker.start();
        }
    }

    /**
     * Fetches one book now on the calling thread (a book the reader tapped), with the same state
     * and progress as a queued one. A book waiting in the queue is taken out of it first (and
     * out of the run).
     *
     * @return true when the book arrived and was not cancelled meanwhile; false when it is
     * already being fetched (nothing was done) or was cancelled (nothing to report)
     * @throws IOException when the fetch failed (not when it was cancelled)
     */
    public boolean fetchNow(WebDavClient.Entry entry, Fetcher fetcher) throws IOException {
        final Job job;
        final Job known;
        synchronized (this) {
            known = jobs.get(entry.path);
            if (known != null && known.active) {
                return false;
            }
            job = new Job(entry, fetcher);
            job.active = true;
            jobs.put(entry.path, job);
            forgetLocked(entry.path);
            if (known != null) {
                known.cancelled = true;
                // fetched here instead: whoever waited for it hears from this fetch
                job.outcome = known.outcome;
                if (known.queued) {
                    known.queued = false;
                    totalInRun = Math.max(0, totalInRun - 1);
                }
            }
        }
        if (known != null) {
            fire(null);
        }
        fire(entry.path);
        boolean arrived = false;
        String error = null;
        try {
            run(job);
            arrived = true;
        } catch (IOException | RuntimeException e) {
            error = describe(e);
            if (!job.cancelled) {
                throw e;
            }
        } finally {
            end(job, arrived, error);
        }
        return arrived && !job.cancelled;
    }

    private void work() {
        while (true) {
            final Job job;
            synchronized (this) {
                Job next = null;
                for (Job j : jobs.values()) {
                    if (!j.active && !j.cancelled && (next == null || j.rank < next.rank)) {
                        next = j;
                    }
                }
                if (next == null) {
                    worker = null;
                    break;
                }
                next.active = true;
                job = next;
            }
            fire(job.entry.path);
            boolean arrived = false;
            String error = null;
            try {
                run(job);
                arrived = true;
            } catch (IOException | RuntimeException e) {
                error = describe(e);
            }
            end(job, arrived, error);
        }
        fire(null);
    }

    /** A fetch has ended: the book leaves the list, the run counts it, its arrival is kept. */
    private void end(Job job, boolean arrived, String error) {
        final String path = job.entry.path;
        final String local = arrived ? job.fetcher.localPathOf(job.entry) : null;
        synchronized (this) {
            if (jobs.get(path) == job) {
                jobs.remove(path);
            }
            if (job.queued) {
                if (arrived) {
                    doneInRun++;
                } else if (!job.cancelled) {
                    failedInRun++;
                    lastError = error;
                }
            }
            if (arrived) {
                arrivedLocked(path, local);
            }
        }
        fire(path);
        fire(null);
        if (job.outcome != null) {
            job.outcome.ended(job.entry, arrived, arrived || job.cancelled ? null : error);
        }
    }

    private static String describe(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    private void run(final Job job) throws IOException {
        try {
            job.fetcher.fetch(job.entry, (read, total) -> {
                job.read = read;
                job.total = total;
                final long now = System.currentTimeMillis();
                if (now - job.lastTick >= TICK_MS) {
                    job.lastTick = now;
                    fire(job.entry.path);
                }
            }, new WebDavClient.Cancel() {
                @Override
                public boolean isCancelled() {
                    return job.cancelled;
                }

                @Override
                public void onAbortable(Runnable abort) {
                    job.abort = abort;
                    if (job.cancelled) {
                        // cancelled while the request was being set up
                        abort(job);
                    }
                }
            });
        } finally {
            job.abort = null;
        }
    }
}
