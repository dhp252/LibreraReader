package com.foobnix.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.work.ForegroundInfo;

import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.R;

import java.io.File;
import java.util.Map;
import java.util.UUID;

/**
 * The notifications of long AI tasks (design-2026-10-25.md): the running one (what it does, how
 * far, Cancel), a waiting one between runs, and one when it is done or stopped (a tap opens the
 * book; a stopped task has Continue).
 */
public final class AiNotifications {

    static final String CHANNEL = "ai_work";
    static final String ACTION_CONTINUE = "com.foobnix.ai.CONTINUE";
    static final String ACTION_CANCEL = "com.foobnix.ai.CANCEL";
    static final String EXTRA_KEY = "taskKey";

    private AiNotifications() {
    }

    /** The running task's notification (WorkManager's foreground service shows it). */
    public static ForegroundInfo running(Context c, AiTask task, UUID work, String status, int step, int steps) {
        final NotificationCompat.Builder b = builder(c, task)
                .setContentText(status)
                .setOngoing(true)
                .setProgress(steps, Math.min(step, steps), steps <= 0)
                .addAction(0, c.getString(R.string.cancel), cancel(c, task));
        final Notification n = b.build();
        final int id = runningId(task);
        return Build.VERSION.SDK_INT >= 29
                ? new ForegroundInfo(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                : new ForegroundInfo(id, n);
    }

    /** Cancel on the notification: the task stops and its batch, if any, is cancelled ({@link AiWork#cancel}). */
    private static PendingIntent cancel(Context c, AiTask task) {
        final Intent stop = new Intent(ACTION_CANCEL).setClass(c, AiWork.Continue.class)
                .putExtra(EXTRA_KEY, task.key());
        return PendingIntent.getBroadcast(c, runningId(task), stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Between two runs: why it waits; it goes on by itself. */
    public static void waiting(Context c, AiTask task, String status) {
        notify(c, resultId(task), builder(c, task).setContentText(status).setOngoing(false).build());
    }

    /** It runs again: the waiting notice goes. */
    public static void running(Context c, AiTask task) {
        cancel(c, resultId(task));
    }

    public static void done(Context c, AiTask task, String message) {
        notify(c, resultId(task), builder(c, task).setContentText(message)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(message)).setAutoCancel(true).build());
    }

    /** Stopped for good: the reason, and Continue (a new run from the steps saved). */
    public static void stopped(Context c, AiTask task, String reason) {
        final String text = c.getString(R.string.ai_task_stopped, reason);
        final Intent again = new Intent(ACTION_CONTINUE).setClass(c, AiWork.Continue.class);
        for (Map.Entry<String, Object> e : task.toMap().entrySet()) {
            final Object v = e.getValue();
            if (v instanceof Integer) {
                again.putExtra(e.getKey(), (Integer) v);
            } else if (v instanceof Long) {
                again.putExtra(e.getKey(), (Long) v);
            } else if (v instanceof Boolean) {
                again.putExtra(e.getKey(), (Boolean) v);
            } else {
                again.putExtra(e.getKey(), String.valueOf(v));
            }
        }
        final PendingIntent cont = PendingIntent.getBroadcast(c, task.key().hashCode(), again,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        notify(c, resultId(task), builder(c, task).setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true)
                .addAction(0, c.getString(R.string.ai_task_continue), cont).build());
    }

    /**
     * The task of {@code key} by the name of the ✦ menu row that starts it ("Mark the whole book",
     * "Book map"), with its book when that is not {@code forBook}.
     */
    public static String taskName(Context c, String key, String forBook) {
        final String kind = AiRunning.kindOf(key);
        String name;
        if (AiTask.HIGHLIGHTS.equals(kind)) {
            final Boolean whole = AiProgress.wholeBook(key);
            name = c.getString(Boolean.TRUE.equals(whole) ? R.string.wp_ailayout_mark_book
                    : Boolean.FALSE.equals(whole) ? R.string.wp_ailayout_mark_chapter : R.string.ai_task_highlights);
        } else {
            name = kindName(c, kind);
        }
        final String book = AiRunning.bookOf(key);
        if (forBook == null || !forBook.equals(book)) {
            name = c.getString(R.string.ai_task_of_book, name, AiRunning.shownBook(book));
        }
        return name;
    }

    public static String kindName(Context c, String kind) {
        if (AiTask.MAP.equals(kind)) {
            return c.getString(R.string.book_map);
        }
        if (AiTask.BOOK_SUMMARY.equals(kind)) {
            return c.getString(R.string.ai_task_summary);
        }
        if (AiTask.STUDY_PREVIEW.equals(kind)) {
            return c.getString(R.string.ai_task_preview);
        }
        if (AiTask.SKELETON.equals(kind)) {
            return c.getString(R.string.canvas_t13_skeleton_first);
        }
        if (AiTask.FICTION_CAST.equals(kind)) {
            return c.getString(R.string.canvas_t29_whos_who);
        }
        if (AiTask.FICTION_TIMELINE.equals(kind)) {
            return c.getString(R.string.canvas_t30_task);
        }
        return c.getString(R.string.ai_task_highlights);
    }

    private static NotificationCompat.Builder builder(Context c, AiTask task) {
        channel(c);
        return new NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_yggdrasil)
                .setContentTitle(kindName(c, task.kind) + " · " + task.title)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setContentIntent(openBook(c, task));
    }

    /** A tap opens the book in the reader, as a recent book of the widget does. */
    private static PendingIntent openBook(Context c, AiTask task) {
        final Intent open = new Intent(Intent.ACTION_VIEW, Uri.fromFile(new File(task.path)));
        open.setClassName(c, ExtUtils.readerClass().getName());
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, task.key().hashCode(), open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static void channel(Context c) {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        final NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            final NotificationChannel channel = new NotificationChannel(CHANNEL, c.getString(R.string.ai_task_channel),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
    }

    /** Ids apart from the app's other notifications (TTS uses small fixed ones). */
    static int runningId(AiTask task) {
        return 0x40000000 | (task.key().hashCode() & 0x0fffffff);
    }

    static int resultId(AiTask task) {
        return resultId(task.key());
    }

    private static int resultId(String key) {
        return 0x50000000 | (key.hashCode() & 0x0fffffff);
    }

    /** The reader cancelled the task: its "waiting" or "stopped" notice goes (the running one goes with its work). */
    static void clear(Context c, String key) {
        try {
            cancel(c, resultId(key));
        } catch (RuntimeException e) {
            LOG.e(e);
        }
    }

    private static void notify(Context c, int id, Notification n) {
        try {
            final NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(id, n);
            }
        } catch (SecurityException e) {
            // notifications not allowed (Android 13+): the screens still show it
            LOG.e(e);
        }
    }

    private static void cancel(Context c, int id) {
        final NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(id);
        }
    }
}
