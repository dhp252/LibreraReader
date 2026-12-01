package com.foobnix.android.utils;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CrashReportTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void theReportHasTheThreadTheAppAndTheWholeTrace() {
        final Exception e = new IllegalStateException("boom", new NullPointerException("inner"));
        final String text = CrashReport.text(0, "@T AI", "app 1.0, API 34", e);
        assertTrue(text.startsWith("Crash "));
        assertTrue(text.contains("Thread: @T AI"));
        assertTrue(text.contains("App: app 1.0, API 34"));
        assertTrue(text.contains("java.lang.IllegalStateException: boom"));
        assertTrue(text.contains("Caused by: java.lang.NullPointerException: inner"));
        assertTrue(text.contains("CrashReportTest"));
    }

    @Test
    public void aHugeTraceIsCut() {
        final StringBuilder b = new StringBuilder();
        while (b.length() <= CrashReport.MAX_CHARS) {
            b.append("at frame\n");
        }
        final String cut = CrashReport.cut(b.toString());
        assertTrue(cut.length() < CrashReport.MAX_CHARS + 100);
        assertTrue(cut.contains("(cut, "));
        assertEquals("short", CrashReport.cut("short"));
    }

    @Test
    public void theLastReportIsKeptAndTheOneBeforeBecomesPrevious() throws Exception {
        final File folder = new File(tmp.getRoot(), "crash");
        assertTrue(CrashReport.write(folder, "first"));
        assertEquals("first", read(new File(folder, CrashReport.LAST)));
        assertFalse(new File(folder, CrashReport.PREVIOUS).exists());
        assertTrue(CrashReport.write(folder, "second"));
        assertTrue(CrashReport.write(folder, "third"));
        assertEquals("third", read(new File(folder, CrashReport.LAST)));
        assertEquals("second", read(new File(folder, CrashReport.PREVIOUS)));
    }

    @Test
    public void writingNeverThrows() throws Exception {
        // a file where the folder should be
        final File blocked = tmp.newFile("crash");
        assertFalse(CrashReport.write(blocked, "text"));
    }

    @Test
    public void appendStartsAgainPastTheCap() throws Exception {
        final File f = new File(tmp.getRoot(), "exits.txt");
        CrashReport.append(f, "aaaa", 10);
        CrashReport.append(f, "bbbb", 10);
        assertEquals("aaaabbbb", read(f));
        CrashReport.append(f, "cccc", 10);
        assertEquals("cccc", read(f));
    }

    @Test
    public void exitLinesNameTheReason() {
        assertTrue(CrashReport.exitLine(0, 5, 11, "signal 11", 100).contains("crash (native) | status 11 | importance 100 | signal 11"));
        assertTrue(CrashReport.exitLine(0, 6, 0, null, 400).contains("ANR"));
        assertTrue(CrashReport.exitLine(0, 99, 0, "", 0).contains("reason 99"));
    }
}
