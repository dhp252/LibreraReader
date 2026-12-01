package com.foobnix.ai;

import android.app.Activity;

import com.foobnix.android.utils.Apps;
import com.foobnix.android.utils.CrashLog;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Background work and the screen updates it posts, kept from taking the app down: an exception
 * no one caught in a plain thread or an executor's thread ends the whole app. Here it is written
 * to the device's crash log as non-fatal ({@code crash/nonfatal.txt}, {@link CrashLog#nonFatal})
 * and the app goes on. Used by the assist screens and stores.
 */
public final class SafeRun {

    private SafeRun() {
    }

    /** {@code new Thread(r)}, not started, whose exceptions are logged instead of ending the app. */
    public static Thread thread(Runnable r) {
        return new Thread(wrap(r));
    }

    /** {@code new Thread(r, name)}, not started, whose exceptions are logged instead of ending the app. */
    public static Thread thread(Runnable r, String name) {
        return new Thread(wrap(r), name);
    }

    public static Runnable wrap(Runnable r) {
        return () -> {
            try {
                r.run();
            } catch (Throwable e) {
                CrashLog.nonFatal(e);
            }
        };
    }

    /**
     * {@code a.runOnUiThread(r)} for a screen: skipped when the activity is finishing or gone by
     * then (its views and windows are), and an exception is logged instead of ending the app.
     */
    public static void ui(Activity a, Runnable r) {
        if (a == null) {
            return;
        }
        a.runOnUiThread(() -> {
            if (Apps.isDestroyedActivity(a)) {
                return;
            }
            try {
                r.run();
            } catch (Throwable e) {
                CrashLog.nonFatal(e);
            }
        });
    }

    /** {@code Executors.newSingleThreadExecutor()} whose tasks' exceptions are logged instead of ending the app. */
    public static ExecutorService singleThread() {
        return new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>()) {
            @Override
            public void execute(Runnable command) {
                super.execute(wrap(command));
            }
        };
    }
}
