package com.foobnix.android.utils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The text of a crash report and where it goes on the device: {@code crash/last.txt}, the one
 * before it kept as {@code crash/prev.txt}. Pure (no Android types), so it is tested on the JVM;
 * {@link CrashLog} installs it.
 */
public final class CrashReport {

    public static final String FOLDER = "crash";
    public static final String LAST = "last.txt";
    public static final String PREVIOUS = "prev.txt";
    public static final String EXITS = "exits.txt";
    /** Exceptions caught in background work and screen updates (SafeRun): the app went on. */
    public static final String NON_FATAL = "nonfatal.txt";
    /** nonfatal.txt starts again past this size. */
    public static final long MAX_NON_FATAL = 256 * 1024;
    /** One non-fatal entry, at most. */
    static final int MAX_NON_FATAL_ENTRY = 16_000;
    /** A report longer than this is cut (a stack overflow repeats one frame thousands of times). */
    static final int MAX_CHARS = 200_000;

    private CrashReport() {
    }

    /** The report of an uncaught exception: when, where, which app and Android, the stack trace. */
    public static String text(long time, String thread, String app, Throwable e) {
        final StringWriter trace = new StringWriter();
        try (PrintWriter out = new PrintWriter(trace)) {
            e.printStackTrace(out);
        }
        final String report = "Crash " + date(time) + "\n"
                + "Thread: " + thread + "\n"
                + "App: " + app + "\n\n"
                + trace;
        return cut(report);
    }

    /** An exception that was caught so the app went on: one entry of nonfatal.txt. */
    public static String nonFatal(long time, String thread, String app, Throwable e) {
        final StringWriter trace = new StringWriter();
        try (PrintWriter out = new PrintWriter(trace)) {
            e.printStackTrace(out);
        }
        return cut("Non-fatal " + date(time) + " | " + thread + " | " + app + "\n" + trace, MAX_NON_FATAL_ENTRY) + "\n";
    }

    /** {@code text} cut to {@link #MAX_CHARS}, with a note. */
    static String cut(String text) {
        return cut(text, MAX_CHARS);
    }

    static String cut(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max) + "\n... (cut, " + (text.length() - max) + " more characters)\n";
    }

    public static String date(long time) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date(time));
    }

    /**
     * Writes {@code text} as {@code folder/last.txt}; the report that was there becomes
     * {@code prev.txt} (the older one goes). Never throws: a crash report must not crash.
     */
    public static boolean write(File folder, String text) {
        try {
            if (!folder.isDirectory() && !folder.mkdirs()) {
                return false;
            }
            final File last = new File(folder, LAST);
            final File previous = new File(folder, PREVIOUS);
            if (last.isFile()) {
                previous.delete();
                last.renameTo(previous);
            }
            write(last, text, false);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Names of {@code ApplicationExitInfo.REASON_*} (Android 11+), by value. */
    private static final String[] REASONS = {"unknown", "exit self", "signaled", "low memory", "crash (Java)",
            "crash (native)", "ANR (not responding)", "initialization failure", "permission change",
            "excessive resource use", "user requested", "user stopped", "dependency died", "other", "freezer",
            "package state change", "package updated"};

    public static String reasonName(int reason) {
        return reason >= 0 && reason < REASONS.length ? REASONS[reason] : "reason " + reason;
    }

    /** One line about how the app's process ended before (Android's own record, crashes in native code too). */
    public static String exitLine(long time, int reason, int status, String description, int importance) {
        return date(time) + " | " + reasonName(reason) + " | status " + status + " | importance " + importance
                + (description == null || description.isEmpty() ? "" : " | " + description) + "\n";
    }

    /** Adds {@code text} to the end of {@code file}; a file over {@code max} bytes starts again. */
    public static void append(File file, String text, long max) throws IOException {
        final boolean keep = file.isFile() && file.length() + text.length() <= max;
        write(file, text, keep);
    }

    private static void write(File file, String text, boolean append) throws IOException {
        try (OutputStream out = new FileOutputStream(file, append)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
