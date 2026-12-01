package com.foobnix.webdav;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The books being fetched from the WebDAV server for the WebDAV tab: one at a time from a queue
 * ("Download all"), or one the reader tapped. It keeps each book's state and percent so the
 * cover can show them, outside any screen: leaving the tab does not stop it (the app being
 * killed does).
 * <p>
 * Free of Android types, so it is tested on the JVM. The fetch itself is a {@link Fetcher}
 * given by the caller.
 */
public final class WebDavDownloads {

    public static final int NONE = 0;
    public static final int QUEUED = 1;
    public static final int ACTIVE = 2;

    /** Fetches one book; reports progress and stops (IOException) when cancelled. */
    public interface Fetcher {
        void fetch(WebDavClient.Entry entry, WebDavClient.Progress progress, WebDavClient.Cancel cancel) throws IOException;
    }

    /** {@code serverPath} is the book that changed, null when the queue as a whole did. May be called on any thread. */
    public interface Listener {
        void changed(String serverPath);
    }

    private static final long TICK_MS = 80;

    private static final WebDavDownloads INSTANCE = new WebDavDownloads();

    private static final class Job {
        final WebDavClient.Entry entry;
        final Fetcher fetcher;
        volatile boolean cancelled;
        volatile boolean active;
        /** Added by {@link #enqueue} (the queue), not a book the reader tapped. */
        boolean queued;
        volatile long read;
        volatile long total = -1;
        long lastTick;

        Job(WebDavClient.Entry entry, Fetcher fetcher) {
            this.entry = entry;
            this.fetcher = fetcher;
        }
    }

    public static WebDavDownloads get() {
        return INSTANCE;
    }

    WebDavDownloads() {
    }

    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private Thread worker;
    /** What the queue has finished since it was last empty, for the status line. */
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

    /** Books waiting or being fetched. */
    public synchronized int pending() {
        return jobs.size();
    }

    /** Books of the queue ("Download all") waiting or being fetched. */
    public synchronized int queuePending() {
        int n = 0;
        for (Job job : jobs.values()) {
            if (job.queued) {
                n++;
            }
        }
        return n;
    }

    /** The server path of the queue's book being fetched, null when none is. */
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

    // ---- the queue -----------------------------------------------------------------------------

    /**
     * Adds books to the queue, in order, skipping those already queued or being fetched.
     *
     * @return how many were added
     */
    public int enqueue(List<WebDavClient.Entry> entries, Fetcher fetcher) {
        int added = 0;
        synchronized (this) {
            if (jobs.isEmpty()) {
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
                jobs.put(entry.path, job);
                added++;
            }
            totalInRun += added;
            if (added > 0 && worker == null) {
                worker = new Thread(this::work, "@T WebDAV downloads");
                worker.start();
            }
        }
        for (WebDavClient.Entry entry : entries) {
            fire(entry.path);
        }
        fire(null);
        return added;
    }

    /** Stops the book being fetched and drops those waiting. */
    public void cancelAll() {
        final List<String> paths = new ArrayList<>();
        synchronized (this) {
            for (Iterator<Map.Entry<String, Job>> it = jobs.entrySet().iterator(); it.hasNext(); ) {
                final Job job = it.next().getValue();
                job.cancelled = true;
                if (!job.active) {
                    paths.add(job.entry.path);
                    it.remove();
                }
            }
            totalInRun = doneInRun + failedInRun + countActive();
        }
        for (String p : paths) {
            fire(p);
        }
        fire(null);
    }

    private int countActive() {
        int n = 0;
        for (Job job : jobs.values()) {
            if (job.active) {
                n++;
            }
        }
        return n;
    }

    /**
     * Fetches one book now on the calling thread (a book the reader tapped), with the same state
     * and progress as a queued one. A book waiting in the queue is taken out of it first.
     *
     * @return false when the book is already being fetched (nothing was done)
     */
    public boolean fetchNow(WebDavClient.Entry entry, Fetcher fetcher) throws IOException {
        final Job job;
        synchronized (this) {
            final Job known = jobs.get(entry.path);
            if (known != null && known.active) {
                return false;
            }
            job = new Job(entry, fetcher);
            job.active = true;
            jobs.put(entry.path, job);
            if (known != null) {
                known.cancelled = true;
            }
        }
        fire(entry.path);
        try {
            run(job);
        } finally {
            synchronized (this) {
                if (jobs.get(entry.path) == job) {
                    jobs.remove(entry.path);
                }
            }
            fire(entry.path);
            fire(null);
        }
        return true;
    }

    private void work() {
        while (true) {
            final Job job;
            synchronized (this) {
                Job next = null;
                for (Job j : jobs.values()) {
                    if (!j.active && !j.cancelled) {
                        next = j;
                        break;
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
            boolean ok = false;
            String error = null;
            try {
                run(job);
                ok = true;
            } catch (IOException | RuntimeException e) {
                error = e.getMessage();
            }
            synchronized (this) {
                if (jobs.get(job.entry.path) == job) {
                    jobs.remove(job.entry.path);
                }
                if (ok) {
                    doneInRun++;
                } else if (!job.cancelled) {
                    failedInRun++;
                    lastError = error;
                }
            }
            fire(job.entry.path);
            fire(null);
        }
        fire(null);
    }

    private void run(final Job job) throws IOException {
        job.fetcher.fetch(job.entry, (read, total) -> {
            job.read = read;
            job.total = total;
            final long now = System.currentTimeMillis();
            if (now - job.lastTick >= TICK_MS) {
                job.lastTick = now;
                fire(job.entry.path);
            }
        }, () -> job.cancelled);
    }
}
