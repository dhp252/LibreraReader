package com.foobnix.ai;

import android.content.Context;

import com.foobnix.android.utils.LOG;

import java.io.File;

/**
 * The batches of long AI tasks on this device ({@link AiBatchState}, one per task): found again by
 * a task's next run, dropped when the task is done, cancelled with it, and looked at when the app
 * starts or a book opens, so an answered batch does not wait for the task's next scheduled look.
 */
public final class AiBatches {

    /** A batch looked at less than this ago is not looked at again on opening the app. */
    static final long LOOK_AGAIN_MS = 2 * 60_000;

    private AiBatches() {
    }

    static File folder(Context c) {
        return AiBatchState.folder(AiParts.folder(c.getApplicationContext()));
    }

    public static AiBatchState state(Context c, String taskKey) {
        return AiBatchState.load(AiBatchState.file(folder(c), taskKey));
    }

    /** Runs of the task that only waited for its batch (not failures). */
    public static int waits(Context c, String taskKey) {
        return state(c, taskKey).waits;
    }

    /** The task is done: its batch is no longer needed. */
    public static void clear(Context c, String taskKey) {
        AiBatchState.file(folder(c), taskKey).delete();
    }

    /** The reader cancelled the task: its batch is cancelled too (requests not run yet are not paid). */
    public static void cancel(Context c, String taskKey) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                final AiBatchState s = state(app, taskKey);
                if (s.batchId != null && !s.failed) {
                    cancelQuietly(new AiBatchClient(AiSettings.load(app)), s.batchId);
                }
                s.delete();
            } catch (Throwable e) {
                LOG.e(e);
            }
        }, "@T AI batch cancel").start();
    }

    static void cancelQuietly(AiBatchClient client, String batchId) {
        try {
            client.cancel(batchId);
        } catch (Exception e) {
            // ended already, or gone: nothing left to stop
            LOG.d("AI batch cancel", batchId, e.getMessage());
        }
    }

    /**
     * On opening the app or a book: a task waiting between two looks at its batch looks now (its
     * next look may be hours away when the batch took long). Off the main thread; never throws.
     */
    public static void lookSoon(Context c) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                final File[] files = folder(app).listFiles();
                if (files == null) {
                    return;
                }
                final long now = System.currentTimeMillis();
                // the task that holds the AI turn is looked after by AiWork.resumeSoon, which knows
                // whether it may run sooner (not while it backs off after a failed run)
                final String holder = AiHold.holder(AiHold.folder(app));
                for (File f : files) {
                    if (!f.getName().endsWith(".json")) {
                        continue;
                    }
                    final AiBatchState s = AiBatchState.load(f);
                    final AiTask task = AiTask.fromMap(s.task);
                    if (!s.pending() || task == null || now - s.polled < LOOK_AGAIN_MS || task.key().equals(holder)) {
                        continue;
                    }
                    // only a task waiting for its next run, never one that runs now or is about to
                    // start (queuing it anew would stop it); one caller at a time
                    AiWork.runSooner(app, task);
                }
            } catch (Throwable e) {
                LOG.e(e);
            }
        }, "@T AI batch look").start();
    }
}
