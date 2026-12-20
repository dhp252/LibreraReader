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

import java.io.File;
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
        final File hold = AiHold.folder(app);
        final String work = getId().toString();
        try {
            // says which task it waits for (DHP 2026-12-10: "Waiting for another AI task to
            // finish…" without a name looked stuck); a task cancelled on its way in is not shown as
            // waiting again (AiWork.cancel ended it). Behind a running task it waits on the fair
            // TURN, so the queue keeps its order. A task paused while it holds the turn (offline,
            // the server out of reach, stopped, killed) goes first: the others wait for it (AiHold,
            // DHP 2026-12-17), and after PAUSED_WAIT_MS give their thread back.
            final HolderLook look = new HolderLook(key);
            String told = null;
            long pausedSince = 0;
            for (boolean first = true; ; first = false) {
                boolean paused = holderPaused(app, hold, look, key);
                if (!paused && TURN.tryAcquire(first ? 0 : 1, TimeUnit.SECONDS)) {
                    // the task before it may have paused, keeping the turn, while this one waited
                    if (!holderPaused(app, hold, look, key)) {
                        break;
                    }
                    TURN.release();
                    paused = true;
                }
                final String said = paused ? heldFor(app, AiHold.holder(hold), task) : waitingFor(app, task);
                if (!said.equals(told) && AiProgress.state(key) != AiProgress.CANCELLED) {
                    AiProgress.waiting(key, said);
                    told = said;
                }
                if (isStopped()) {
                    // stopped by Android while it waited (the network gone, its limits): WorkManager
                    // counts the run, but it was no failure
                    if (!cancelledByApp()) {
                        AiHold.countWait(hold, key, work);
                    }
                    return Result.failure();
                }
                if (!paused) {
                    pausedSince = 0;
                    continue;
                }
                final long now = System.currentTimeMillis();
                if (pausedSince == 0) {
                    pausedSince = now;
                } else if (now - pausedSince >= PAUSED_WAIT_MS) {
                    // the holder may stay paused for hours: no thread of WorkManager's few (nor the
                    // wake lock that comes with it) is kept for this one meanwhile. It runs again
                    // when the holder lets go (kickWaiters), after its backoff, or when the app opens;
                    // these runs are not failures.
                    AiHold.waitFor(hold, task);
                    if (holderPaused(app, hold, look, key)) {
                        AiHold.countWait(hold, key, work);
                        return Result.retry();
                    }
                    // the holder let go a moment ago, before this one was on its list: it goes on
                    AiHold.release(hold, key, false);
                    pausedSince = 0;
                    continue;
                }
                Thread.sleep(1000);
            }
        } catch (InterruptedException e) {
            return Result.failure();
        }
        try {
            return run(app, task, key, hold, work);
        } catch (Throwable e) {
            // a failure outside the job (a notification, the job's set-up): the task ends as
            // failed, so the screens, the turning ✦ and the next start do not wait for it forever
            LOG.e(e);
            letGo(app, hold, key, true);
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

    private Result run(Context app, AiTask task, String key, File hold, String work) {
        AiNotifications.running(app, task);
        foreground(app, task, app.getString(R.string.ai_task_starting), 0, 0);
        if (!AiSettings.load(app).isReady()) {
            final String message = app.getString(R.string.ai_task_needs_settings);
            letGo(app, hold, key, true);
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
        } else {
            // it holds the AI turn until it ends, also while paused (AiHold)
            AiHold.take(hold, task);
        }
        final AiJobs.Job.Outcome o = j.runNow();
        job = null;

        // the ends below change nothing once the reader cancelled this run (AiProgress.cancel)
        if (o.state == AiJobs.Job.Outcome.OK) {
            letGo(app, hold, key, true);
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
                letGo(app, hold, key, true);
                AiProgress.endRun(key, j, AiProgress.CANCELLED, app.getString(R.string.ai_task_cancelled));
            } else {
                // stopped by Android (its limits, the network gone): WorkManager runs it again; it
                // keeps the turn meanwhile, and the run, which WorkManager counts, is no failure
                AiHold.countWait(hold, key, work);
                final String message = app.getString(online(app) ? R.string.ai_task_paused : R.string.ai_task_held_offline);
                if (AiProgress.waitRun(key, j, message)) {
                    AiNotifications.waiting(app, task, message);
                }
            }
            // the result of a stopped work is not used
            return Result.failure();
        }
        if (o.state == AiJobs.Job.Outcome.WAITING) {
            // its batch is not answered yet: looked at again after WorkManager's growing backoff
            // (30 s, 1 min, 2 min ... at most 5 h), or when the app or a book opens (AiBatches);
            // the provider works on it meanwhile, so the other tasks may run
            letGo(app, hold, key, false);
            if (AiProgress.waitRun(key, j, o.message)) {
                AiNotifications.waiting(app, task, o.message);
            }
            return Result.retry();
        }
        if (o.connection) {
            // no answer at all: offline, or the server out of reach. Held, never given up: it goes
            // on when the network is back (WorkManager's constraint), after its backoff, or when the
            // app or a book opens (resumeSoon). DHP 2026-12-17.
            AiHold.countWait(hold, key, work);
            final String message = online(app) ? app.getString(R.string.ai_task_held_server, o.message)
                    : app.getString(R.string.ai_task_held_offline);
            if (AiProgress.waitRun(key, j, message)) {
                AiNotifications.waiting(app, task, message);
            }
            return Result.retry();
        }
        // runs that only waited for a batch, found no server or waited for a paused task are not failures
        final int failedRuns = AiRetry.failedRuns(getRunAttemptCount(), AiBatches.waits(app, key),
                AiHold.waits(hold, key, work));
        if (AiRetry.retryTask(o.retryable, failedRuns)) {
            // one of its few tries: nothing runs it sooner than its backoff (resumeSoon)
            AiHold.failed(hold, key);
            final String message = app.getString(R.string.ai_task_waiting_network);
            if (AiProgress.waitRun(key, j, message)) {
                AiNotifications.waiting(app, task, message);
            }
            return Result.retry();
        }
        if (!o.shown) {
            j.failed(o.message);
        }
        letGo(app, hold, key, true);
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
        queue(c, task);
    }

    private static androidx.work.Operation queue(Context c, AiTask task) {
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
        return WorkManager.getInstance(app).enqueueUniqueWork(task.key(), policy, request);
    }

    private static final Object SOONER = new Object();

    /**
     * Queues a waiting task anew, to run now, unless it runs, is due within
     * {@link #RESUME_MARGIN_MS} or is gone. One caller at a time, and WorkManager has taken the new
     * work in before the next one looks: two callers (the batch look, the hold, a holder letting
     * go) never both queue the same work anew, where the second would stop the run the first one
     * started. Off the main thread.
     *
     * @return whether it was queued anew
     */
    static boolean runSooner(Context app, AiTask task) {
        synchronized (SOONER) {
            if (runsIn(app, task.key()) <= RESUME_MARGIN_MS) {
                return false;
            }
            try {
                queue(app, task).getResult().get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                LOG.e(e);
            }
            return true;
        }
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
        cancel(c, key, true);
    }

    /**
     * {@link #cancel(Context, String)}.
     *
     * @param kickWaiters the tasks that waited for this one, if it was paused, go on now. False
     *                    when several tasks are cancelled at once (Clear AI results): one not
     *                    cancelled yet must not be queued again by the first one's let-go.
     */
    public static void cancel(Context c, String key, boolean kickWaiters) {
        final Context app = c.getApplicationContext();
        final AiProgress.Attachable job = AiProgress.cancel(key, app.getString(R.string.ai_task_cancelled));
        if (job instanceof AiJobs.Job) {
            ((AiJobs.Job) job).cancel();
        }
        // a "waiting" or "stopped" notice of the task would offer it again
        AiNotifications.clear(app, key);
        // a held task lets the others go on (off the main thread: a file and WorkManager)
        new Thread(() -> {
            try {
                final File hold = AiHold.folder(app);
                if (kickWaiters) {
                    letGo(app, hold, key, true);
                } else {
                    AiHold.release(hold, key, true);
                }
            } catch (Throwable e) {
                LOG.e(e);
            }
        }, "@T AI let go").start();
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

    /** What a task waiting for the task that holds the turn says: "paused" only while that one does not run. */
    private static String heldFor(Context app, String holder, AiTask task) {
        if (holder == null) {
            return app.getString(R.string.ai_task_waiting_turn);
        }
        final int said = AiProgress.isRunning(holder) ? R.string.ai_task_waiting_for : R.string.ai_task_waiting_held;
        return app.getString(said, AiNotifications.taskName(app, holder, task.book()));
    }

    /** How long a task waits in its thread for a paused holder before it gives the thread back. */
    static final long PAUSED_WAIT_MS = 60_000;

    /**
     * A queued task runs again now (queued anew) only when WorkManager would start it later than
     * this: one due sooner may be starting this very moment, and queuing it anew would stop it.
     */
    static final long RESUME_MARGIN_MS = 15_000;

    /** Whether another task holds the turn and is paused (queued, not running in this process). */
    private static boolean holderPaused(Context app, File hold, HolderLook look, String key) {
        final String holder = AiHold.holder(hold);
        return AiRetry.waitsForHolder(holder, key, look.queued(app, hold, holder)) && !AiProgress.isRunning(holder);
    }

    /**
     * The task lets go of the turn ({@link AiHold#release}), and the tasks that gave their thread
     * back while it was paused are queued again. In a worker thread or off the main thread.
     */
    static void letGo(Context app, File hold, String key, boolean ended) {
        AiHold.release(hold, key, ended);
        kickWaiters(app, hold);
    }

    /**
     * Queues again, to run now, the tasks that gave their thread back while a task was paused, unless
     * a task holds the turn again. Off the main thread.
     */
    static void kickWaiters(Context app, File hold) {
        kickWaiters(app, hold, true);
    }

    private static void kickWaiters(Context app, File hold, boolean lookAgain) {
        if (AiHold.holder(hold) != null) {
            return;
        }
        boolean handingOver = false;
        for (AiTask t : AiHold.takeWaiters(hold)) {
            final String key = t.key();
            if (AiProgress.state(key) == AiProgress.CANCELLED) {
                continue;
            }
            if (runSooner(app, t)) {
                LOG.d("AI task waited for a paused task: goes on now", key);
            } else if (runsIn(app, key) < 0 && lookAgain && isQueued(app, key)) {
                // its work still runs: it may be giving its thread back this very moment, before
                // WorkManager has queued its next run. Looked at once more in a few seconds.
                AiHold.waitFor(hold, t);
                handingOver = true;
            }
            // else due soon anyway, really running (it takes the turn), or gone
        }
        if (handingOver) {
            new Thread(() -> {
                try {
                    Thread.sleep(3000);
                    kickWaiters(app, hold, false);
                } catch (Throwable e) {
                    LOG.e(e);
                }
            }, "@T AI kick").start();
        }
    }

    /**
     * On opening the app or a book: the held task, waiting between two runs (after a kill, in
     * WorkManager's backoff), runs now from the steps it saved, instead of after its backoff; with
     * nothing held, the tasks that waited for it run now. One running now, due soon anyway, or
     * waiting only for the network is left alone. Off the main thread; never throws.
     */
    public static void resumeSoon(Context c) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                final File hold = AiHold.folder(app);
                final AiTask task = AiHold.task(hold);
                if (task == null) {
                    kickWaiters(app, hold);
                    return;
                }
                final String key = task.key();
                if (AiProgress.isRunning(key)) {
                    return;
                }
                if (runsIn(app, key) < 0 && !isQueued(app, key)) {
                    // its work ended without letting go (the app killed at its very end): nothing holds
                    letGo(app, hold, key, true);
                } else if (AiHold.backingOff(hold)) {
                    // its last run failed on a busy or failing server and counted: queued anew it
                    // would start its five tries from none at every opening, and never end
                    LOG.d("AI task held: backs off after a failed run, left to its backoff", key);
                } else if (runSooner(app, task)) {
                    LOG.d("AI task held: goes on now", key);
                }
            } catch (Throwable e) {
                LOG.e(e);
            }
        }, "@T AI hold").start();
    }

    /** How often a waiting task asks WorkManager whether the task holding the turn is still queued. */
    static final long HOLD_LOOK_MS = 5_000;

    /** Whether the holder is still queued, asked of WorkManager at most every {@link #HOLD_LOOK_MS}. */
    private static final class HolderLook {
        /** The waiting task's own key: its own hold never makes it wait. */
        private final String own;
        private String key;
        private boolean queued;
        private long at;

        HolderLook(String own) {
            this.own = own;
        }

        boolean queued(Context app, File hold, String holder) {
            if (holder == null || holder.equals(own)) {
                return false;
            }
            final long now = System.currentTimeMillis();
            if (!holder.equals(key) || now - at >= HOLD_LOOK_MS) {
                key = holder;
                at = now;
                queued = isQueued(app, holder);
                if (!queued) {
                    // its work ended without letting go (the app killed at its very end): nothing holds
                    AiHold.release(hold, holder, true);
                }
            }
            return queued;
        }
    }

    /** Whether the device has a network now (offline: the task says so while it waits). */
    @SuppressWarnings("deprecation")
    static boolean online(Context c) {
        try {
            final android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            final android.net.NetworkInfo info = cm == null ? null : cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return true;
        }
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

    /**
     * How long until the task's queued work, not running now, is due (its backoff or delay): 0 when
     * due already (it may be waiting only for the network), -1 when none waits. Off the main thread.
     */
    static long runsIn(Context c, String key) {
        try {
            for (WorkInfo w : WorkManager.getInstance(c.getApplicationContext()).getWorkInfosForUniqueWork(key).get()) {
                if (w.getState() == WorkInfo.State.ENQUEUED) {
                    return Math.max(0, w.getNextScheduleTimeMillis() - System.currentTimeMillis());
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return -1;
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
