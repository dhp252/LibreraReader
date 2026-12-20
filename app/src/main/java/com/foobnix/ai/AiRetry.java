package com.foobnix.ai;

import java.io.IOException;

/**
 * When a long AI task asks again (design-2026-10-25.md): a request that failed for a passing
 * reason (the network, a busy server) is asked twice more inside the task; then the task itself is
 * run again by WorkManager, a few times; then it stops and the reader is asked to continue it.
 */
public final class AiRetry {

    /** Waits before asking again inside a task: after the first failure, after the second. */
    static final long[] IN_TASK_WAITS = {5000, 15000};
    /** Runs of a task before it stops and asks to be continued. */
    public static final int TASK_ATTEMPTS = 5;

    private AiRetry() {
    }

    /** Whether the failure may pass: the network or a busy server, not a refused key or request. */
    public static boolean retryable(Throwable e) {
        if (e instanceof AiClient.AiException) {
            return ((AiClient.AiException) e).retryable;
        }
        return e instanceof IOException;
    }

    /**
     * @param failures how often this request failed so far (1: the first failure)
     * @return milliseconds to wait before asking again, or -1 to give up inside the task
     */
    public static long inTaskWait(Throwable e, int failures) {
        return retryable(e) && failures >= 1 && failures <= IN_TASK_WAITS.length ? IN_TASK_WAITS[failures - 1] : -1;
    }

    /** @param attempt the task's run so far, 0 for its first run */
    public static boolean retryTask(boolean retryable, int attempt) {
        return retryable && attempt + 1 < TASK_ATTEMPTS;
    }

    /**
     * Whether the server gave no answer at all: offline, out of reach, or the connection broke.
     * Such a task is held until the server can be reached (AiHold): it never uses up its tries,
     * which only a failing answer does (a busy server, 5xx).
     * <p>
     * DHP 2026-12-17: when the phone loses the server, "Mark the whole book" must wait and go on,
     * not stop.
     */
    public static boolean connectionLost(Throwable e) {
        // only what an HTTP call marked ({@link #notReached}, in AiJobs.askOnce and AiBatchClient):
        // a local failure (storage full, a file that cannot be written) is a plain IOException too,
        // and fails as before, never held forever
        for (int depth = 0; e != null && depth < 5; depth++, e = e.getCause()) {
            if (e instanceof AiClient.AiException) {
                return ((AiClient.AiException) e).connection;
            }
        }
        return false;
    }

    /**
     * Whether an HTTP call that failed without an answer may get one later: the server was not
     * reached (offline, no host, refused, timed out) or the connection broke. Not a set-up that can
     * never work, which would hold the task and the queue behind it for good: a certificate the
     * device does not trust, another host's certificate, plain http the system refuses. Those count
     * as failures, as before.
     */
    public static boolean notReached(IOException e) {
        Throwable t = e;
        for (int depth = 0; t != null && depth < 8; depth++, t = t.getCause()) {
            if (t instanceof java.security.cert.CertificateException
                    || t instanceof javax.net.ssl.SSLPeerUnverifiedException
                    || t instanceof java.net.UnknownServiceException) {
                return false;
            }
        }
        return e != null;
    }

    /**
     * The runs of a task that count as failures: not those that only waited for a batch, nor those
     * that could not reach the server or waited for a paused task ({@link AiHold#waits}).
     *
     * @param attempts WorkManager's run attempts so far
     */
    public static int failedRuns(int attempts, int batchWaits, int holdWaits) {
        return Math.max(0, attempts - Math.max(0, batchWaits) - Math.max(0, holdWaits));
    }

    /**
     * Whether a task must wait for the task that holds the AI turn: another task, still queued, holds
     * it (paused by the network, Android or a kill). DHP 2026-12-17: "When the one AI progress is
     * being held, then don't switch to other AI tasks in the queue, because it has not done yet."
     *
     * @param holder       key of the task holding the turn, or null
     * @param key          this task's key
     * @param holderQueued WorkManager still has the holder's work
     */
    public static boolean waitsForHolder(String holder, String key, boolean holderQueued) {
        return holder != null && !holder.equals(key) && holderQueued;
    }
}
