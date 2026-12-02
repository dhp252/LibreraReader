package com.foobnix.android.utils;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The last crash's stack trace, kept on this device only (never synced): {@code
 * Android/data/<package>/files/crash/last.txt} (reachable over USB), the one before as {@code
 * prev.txt}, and in {@code exits.txt} how the app's process ended the last times as Android
 * recorded it (Android 11+: also crashes in native code and "not responding", which no Java
 * handler sees). Installed after the app's other handlers, and hands every crash on to them.
 */
public final class CrashLog {

    /** exits.txt starts again past this size. */
    private static final long MAX_EXITS = 256 * 1024;
    /** An ANR's thread dump kept in exits.txt, at most. */
    private static final int MAX_TRACE = 64 * 1024;

    /** Set by {@link #install}: where and for which app non-fatal entries are written. */
    private static volatile File installedFolder;
    private static volatile String installedVersion = "";

    private CrashLog() {
    }

    /**
     * An exception caught so the app goes on (background work, a screen update): logged, and
     * added to {@code crash/nonfatal.txt} (device only, starts again past 256 KB). Never throws.
     */
    public static void nonFatal(Throwable e) {
        try {
            LOG.e(e);
            final File folder = installedFolder;
            if (folder == null) {
                return;
            }
            final String text = CrashReport.nonFatal(System.currentTimeMillis(), Thread.currentThread().getName(),
                    installedVersion, e);
            synchronized (CrashLog.class) {
                if (!folder.isDirectory() && !folder.mkdirs()) {
                    return;
                }
                CrashReport.append(new File(folder, CrashReport.NON_FATAL), text, CrashReport.MAX_NON_FATAL);
            }
        } catch (Throwable ignored) {
            // a log must not fail the work it records
        }
    }

    public static File folder(Context c) {
        File base = null;
        try {
            base = c.getExternalFilesDir(null);
        } catch (Exception e) {
            // no shared storage now: the app's private folder
        }
        if (base == null) {
            base = c.getFilesDir();
        }
        return new File(base, CrashReport.FOLDER);
    }

    /** Records each uncaught exception, then lets the handler that was there before do its work. */
    public static void install(Context context) {
        final Context app = context.getApplicationContext();
        final File folder = folder(app);
        final String version = version(app);
        installedFolder = folder;
        installedVersion = version;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            try {
                CrashReport.write(folder, CrashReport.text(System.currentTimeMillis(), thread.getName(), version, e));
            } catch (Throwable ignored) {
                // nothing may stop the crash from going on to the system
            }
            if (previous != null) {
                previous.uncaughtException(thread, e);
            } else {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
        new Thread(() -> recordExits(app, folder), "@T crash exits").start();
    }

    private static String version(Context c) {
        try {
            return c.getPackageName() + " " + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName
                    + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), "
                    + Build.MANUFACTURER + " " + Build.MODEL;
        } catch (Exception e) {
            return c.getPackageName() + ", API " + Build.VERSION.SDK_INT;
        }
    }

    /** The process exits Android recorded since the last look go into exits.txt (Android 11+). */
    private static void recordExits(Context c, File folder) {
        if (Build.VERSION.SDK_INT < 30) {
            return;
        }
        try {
            final ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return;
            }
            final List<ApplicationExitInfo> exits = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 10);
            if (exits == null || exits.isEmpty()) {
                return;
            }
            if (!folder.isDirectory() && !folder.mkdirs()) {
                return;
            }
            final File seenFile = new File(folder, "exits.seen");
            long seen = 0;
            try {
                seen = Long.parseLong(read(seenFile, 64).trim());
            } catch (Exception e) {
                seen = 0;
            }
            final StringBuilder out = new StringBuilder();
            long newest = seen;
            // oldest first, as a log reads
            for (int i = exits.size() - 1; i >= 0; i--) {
                final ApplicationExitInfo x = exits.get(i);
                if (x.getTimestamp() <= seen) {
                    continue;
                }
                newest = Math.max(newest, x.getTimestamp());
                out.append(CrashReport.exitLine(x.getTimestamp(), x.getReason(), x.getStatus(), x.getDescription(),
                        x.getImportance()));
                if (x.getReason() == ApplicationExitInfo.REASON_ANR) {
                    try (InputStream trace = x.getTraceInputStream()) {
                        if (trace != null) {
                            out.append(read(trace, MAX_TRACE)).append("\n");
                        }
                    } catch (Exception e) {
                        // no thread dump kept
                    }
                }
            }
            if (out.length() > 0) {
                CrashReport.append(new File(folder, CrashReport.EXITS), out.toString(), MAX_EXITS);
                CrashReport.append(seenFile, String.valueOf(newest), 0);
            }
        } catch (Throwable e) {
            LOG.e(e);
        }
    }

    private static String read(File file, int max) throws java.io.IOException {
        try (InputStream in = new java.io.FileInputStream(file)) {
            return read(in, max);
        }
    }

    private static String read(InputStream in, int max) throws java.io.IOException {
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        int n;
        while (out.size() < max && (n = in.read(buffer)) > 0) {
            out.write(buffer, 0, Math.min(n, max - out.size()));
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
