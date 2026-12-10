package com.foobnix.ai;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.R;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Runs a long AI task (design-2026-10-25.md): behind a foreground notification, with the app's
 * context, one task at a time. WorkManager keeps the task: it runs again after the app was killed
 * or the phone restarted, waits for the network, and backs off after a failure that may pass; the
 * job skips the steps it saved before. Each task is its own unique work (a chain would cancel or
 * fail the tasks queued behind one); a permit lets one run at a time.
 */
public final class AiWork extends Worker {

    public static final String TAG = "ai-long";

    /** One long AI task at a time; the others wait their turn. */
    private static final Semaphore TURN = new Semaphore(1, true);

    private volatile AiJobs.Job job;

    public AiWork(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        final AiTask task = AiTask.fromMap(getInputData().getKeyValueMap());
        if (task == null) {
            return Result.failure();
        }
        final Context app = getApplicationContext();
        final String key = task.key();
        try {
            if (!TURN.tryAcquire()) {
                // says which task it waits for (DHP 2026-12-10: "Waiting for another AI task to
                // finish…" without a name looked stuck); a task cancelled on its way in is not
                // shown as waiting again (AiWork.cancel ended it)
                String told = null;
                do {
                    final String said = waitingFor(app, task);
                    if (!said.equals(told) && AiProgress.state(key) != AiProgress.CANCELLED) {
                        AiProgress.waiting(key, said);
                        told = said;
                    }
                    if (isStopped()) {
                        return Result.failure();
                    }
                } while (!TURN.tryAcquire(1, TimeUnit.SECONDS));
            }
        } catch (InterruptedException e) {
            return Result.failure();
        }
        try {
            return run(app, task, key);
        } catch (Throwable e) {
            // a failure outside the job (a notification, the job's set-up): the task ends as
            // failed, so the screens, the turning ✦ and the next start do not wait for it forever
            LOG.e(e);
            final String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            AiProgress.ended(key, AiProgress.FAILED, message);
            try {
                AiNotifications.stopped(app, task, message);
            } catch (Throwable ignored) {
                // already logged above; nothing more to tell
            }
            return Result.failure();
        } finally {
            job = null;
            TURN.release();
        }
    }

    private Result run(Context app, AiTask task, String key) {
        AiNotifications.running(app, task);
        foreground(app, task, app.getString(R.string.ai_task_starting), 0, 0);
        if (!AiSettings.load(app).isReady()) {
            final String message = app.getString(R.string.ai_task_needs_settings);
            AiProgress.ended(key, AiProgress.FAILED, message);
            AiNotifications.stopped(app, task, message);
            return Result.failure();
        }
        final AiJobs.Job j = job(app, task);
        job = j;
        j.setSteps((status, step, steps) -> {
            AiProgress.step(key, status, step, steps);
            foreground(app, task, status, step, steps);
        });
        j.setTask(task);
        if (!AiProgress.startRun(key, j, task.wholeBook) || isStopped()) {
            // cancelled on its way in: it stops at its first look
            j.cancel();
        }
        final AiJobs.Job.Outcome o = j.runNow();
        job = null;

        // the ends below change nothing once the reader cancelled this run (AiProgress.cancel)
        if (o.state == AiJobs.Job.Outcome.OK) {
            if (j.batchUsed()) {
                AiBatches.clear(app, key);
            }
            AiProgress.endRun(key, j, AiProgress.DONE, o.message);
            if (o.message != null && !o.message.isEmpty()) {
                AiNotifications.done(app, task, o.message);
            }
            return Result.success();
        }
        if (o.state == AiJobs.Job.Outcome.CANCELLED || isStopped()) {
            if (o.state == AiJobs.Job.Outcome.CANCELLED && !isStopped() || cancelledByApp()) {
                AiProgress.endRun(key, j, AiProgress.CANCELLED, app.getString(R.string.ai_task_cancelled));
            } else {
                // stopped by Android (its limits, the network gone): WorkManager runs it again
                final String message = app.getString(R.string.ai_task_paused);
                if (AiProgress.waitRun(key, j, message)) {
                    AiNotifications.waiting(app, task, message);
                }
            }
            // the result of a stopped work is not used
            return Result.failure();
        }
        if (o.state == AiJobs.Job.Outcome.WAITING) {
            // its batch is not answered yet: looked at again after WorkManager's growing backoff
            // (30 s, 1 min, 2 min ... at most 5 h), or when the app or a book opens (AiBatches)
            if (AiProgress.waitRun(key, j, o.message)) {
                AiNotifications.waiting(app, task, o.message);
            }
            return Result.retry();
        }
        // runs that only waited for a batch are not failures
        final int failedRuns = Math.max(0, getRunAttemptCount() - AiBatches.waits(app, key));
        if (AiRetry.retryTask(o.retryable, failedRuns)) {
            final String message = app.getString(R.string.ai_task_waiting_network);
            if (AiProgress.waitRun(key, j, message)) {
                AiNotifications.waiting(app, task, message);
            }
            return Result.retry();
        }
        if (!o.shown) {
            j.failed(o.message);
        }
        if (AiProgress.endRun(key, j, AiProgress.FAILED, o.message)) {
            AiNotifications.stopped(app, task, o.message);
        }
        return Result.failure();
    }

    @Override
    public void onStopped() {
        final AiJobs.Job j = job;
        if (j != null) {
            j.cancel();
        }
    }

    /** The notification shows what the task does; Android 12+ may refuse it from the background. */
    private void foreground(Context app, AiTask task, String status, int step, int steps) {
        try {
            setForegroundAsync(AiNotifications.running(app, task, getId(), status, step, steps));
        } catch (Exception e) {
            // not in the foreground: the task still runs, in the job system's slices
            LOG.e(e);
        }
    }

    static AiJobs.Job job(Context app, AiTask task) {
        switch (task.kind) {
            case AiTask.MAP:
                return new com.foobnix.bookmap.MapJob(app, task.target(), task.bookOnly);
            case AiTask.BOOK_SUMMARY:
                return new AiJobs.SummaryJob(app, task.target(), task.regenerate);
            case AiTask.STUDY_PREVIEW:
                return new com.foobnix.study.StudyJobs.PreviewJob(app, task.target());
            case AiTask.SKELETON:
                return new com.foobnix.assist.skeleton.SkeletonJob(app, task.target());
            case AiTask.FICTION_CAST:
                return new com.foobnix.assist.fiction.FictionCastJob(app, task.target(), task.chapter, task.redoBefore);
            case AiTask.FICTION_TIMELINE:
                return new com.foobnix.assist.fiction.FictionTimelineJob(app, task.target(), task.chapter, task.redoBefore);
            default:
                return new AiJobs.HighlightJob(app, task.target(), task.wholeBook, task.chapter, task.redoBefore);
        }
    }

    // --- the queue ---

    /**
     * Queues the task. One task per book and kind: a request for one still queued (waiting for
     * the network, backing off, queued before the app restarted) replaces it, so the reader's
     * newest choice runs (a chapter instead of the whole book, a redo) instead of being dropped.
     * The steps the old one saved are kept and skipped. A task running in this process is never
     * replaced: the screens show its progress instead of offering a new one.
     */
    public static void enqueue(Context c, AiTask task) {
        final Context app = c.getApplicationContext();
        AiProgress.queued(task.key(), task.wholeBook);
        final Map<String, Object> values = task.toMap();
        final OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(AiWork.class)
                .setInputData(new Data.Builder().putAll(values).build())
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(TAG)
                .build();
        final ExistingWorkPolicy policy = AiProgress.isRunning(task.key()) ? ExistingWorkPolicy.KEEP : ExistingWorkPolicy.REPLACE;
        WorkManager.getInstance(app).enqueueUniqueWork(task.key(), policy, request);
    }

    /**
     * Whether the reader (the app) cancelled this work, as opposed to Android stopping it.
     * androidx marks {@code getStopReason()} for Android 12 and later because the system's own
     * reasons only exist there; the reason of a cancel by the app is set by WorkManager itself on
     * every version, and the call is androidx code, not the platform's, so it is there on Android
     * 7 too. On a version where it would not answer, a stop counts as Android's (the task waits
     * and runs again).
     */
    @android.annotation.SuppressLint("NewApi")
    private boolean cancelledByApp() {
        try {
            return getStopReason() == WorkInfo.STOP_REASON_CANCELLED_BY_APP;
        } catch (Throwable t) {
            LOG.e(t);
            return false;
        }
    }

    /**
     * Stops the task (its saved steps stay; its batch, if any, is cancelled). It ends at once for
     * the screens and the menu, queued, waiting or running, and a job running in this process is
     * stopped here, not when WorkManager gets round to telling it ({@link #onStopped}): its
     * request is broken off, so the next task's turn comes as soon as its thread lets go.
     * <p>
     * DHP 2026-12-10: "when I cancel the task, e.g. Mark the whole book, it still running and
     * block other task to run".
     */
    public static void cancel(Context c, String key) {
        final Context app = c.getApplicationContext();
        final AiProgress.Attachable job = AiProgress.cancel(key, app.getString(R.string.ai_task_cancelled));
        if (job instanceof AiJobs.Job) {
            ((AiJobs.Job) job).cancel();
        }
        // a "waiting" or "stopped" notice of the task would offer it again
        AiNotifications.clear(app, key);
        WorkManager.getInstance(app).cancelUniqueWork(key);
        AiBatches.cancel(app, key);
    }

    /** What a task waiting its turn says: the task it waits for, by name, when one runs. */
    private static String waitingFor(Context app, AiTask task) {
        final String holder = AiProgress.running();
        if (holder == null) {
            return app.getString(R.string.ai_task_waiting_turn);
        }
        if (holder.equals(task.key())) {
            // its own earlier run, stopped by Android, has not let go yet
            return app.getString(R.string.ai_task_waiting_self);
        }
        return app.getString(R.string.ai_task_waiting_for, AiNotifications.taskName(app, holder, task.book()));
    }

    /** A task said "waiting" this long before WorkManager is asked whether it is still there. */
    static final long STALE_AFTER_MS = 15_000;

    /** Whether a task of the book says it waits, with no job in this process, for a while ({@link #forgetStale}). */
    public static boolean maybeStale(String book) {
        for (String kind : AiTask.KINDS) {
            if (AiProgress.idleBusy(AiTask.key(book, kind), STALE_AFTER_MS)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ends the book's tasks that say they wait but whose work WorkManager no longer holds (stopped
     * before it could say so): the ✦ menu, its rows and their screens no longer wait for them, and
     * the task can be started again. Off the main thread.
     */
    public static void forgetStale(Context c, String book) {
        for (String kind : AiTask.KINDS) {
            final String key = AiTask.key(book, kind);
            if (AiProgress.idleBusy(key, STALE_AFTER_MS) && !isQueued(c, key)) {
                LOG.d("AI task gone from WorkManager, no longer shown as waiting", key);
                AiProgress.cancel(key, c.getString(R.string.ai_task_cancelled));
            }
        }
    }

    /** Whether the task is queued and not running (waiting for its turn, the network or a retry). Off the main thread. */
    static boolean isWaitingToRun(Context c, String key) {
        try {
            for (WorkInfo w : WorkManager.getInstance(c.getApplicationContext()).getWorkInfosForUniqueWork(key).get()) {
                if (w.getState() == WorkInfo.State.ENQUEUED) {
                    return true;
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return false;
    }

    /** Whether the task is queued, waiting or running. Off the main thread. */
    public static boolean isQueued(Context c, String key) {
        try {
            for (WorkInfo w : WorkManager.getInstance(c.getApplicationContext()).getWorkInfosForUniqueWork(key).get()) {
                if (!w.getState().isFinished()) {
                    return true;
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return false;
    }

    /** Continue on a stopped task's notification: a new run from the steps it saved. */
    public static final class Continue extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AiNotifications.ACTION_CANCEL.equals(intent.getAction())) {
                // Cancel on the running notification: as Cancel on the task's screen
                final String key = intent.getStringExtra(AiNotifications.EXTRA_KEY);
                if (key != null) {
                    cancel(context, key);
                }
                return;
            }
            final Bundle extras = intent.getExtras();
            if (extras == null) {
                return;
            }
            final Map<String, Object> values = new HashMap<>();
            for (String k : extras.keySet()) {
                values.put(k, extras.get(k));
            }
            final AiTask task = AiTask.fromMap(values);
            if (task != null) {
                AiNotifications.running(context, task);
                enqueue(context, task);
            }
        }
    }
}
