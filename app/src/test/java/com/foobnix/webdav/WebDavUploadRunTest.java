package com.foobnix.webdav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class WebDavUploadRunTest {

    private static List<WebDavUploadPlan.Target> targets(String... names) {
        return WebDavUploadPlan.targets(WebDavUploadPlan.plan(Arrays.asList(names), Collections.<String>emptyList()),
                WebDavUploadPlan.SKIP, Collections.<String>emptyList());
    }

    @Test
    public void everyFileIsSentInOrderAndAnnouncedFirst() {
        final List<String> log = new ArrayList<>();
        final WebDavUploadRun.Summary s = new WebDavUploadRun().run(targets("a.pdf", "b.pdf"),
                (target, cancel) -> log.add("send " + target.name),
                (number, total, name) -> log.add(number + "/" + total + " " + name));

        assertEquals(Arrays.asList("1/2 a.pdf", "send a.pdf", "2/2 b.pdf", "send b.pdf"), log);
        assertEquals(2, s.total);
        assertEquals(2, s.done);
        assertEquals(0, s.failed);
        assertFalse(s.stopped);
        assertNull(s.lastError);
    }

    @Test
    public void aFileThatFailsDoesNotStopTheRest() {
        final WebDavUploadRun.Summary s = new WebDavUploadRun().run(targets("a.pdf", "b.pdf", "c.pdf"), (target, cancel) -> {
            if (target.name.equals("b.pdf")) {
                throw new IOException("connection lost");
            }
        }, null);

        assertEquals(2, s.done);
        assertEquals(1, s.failed);
        assertEquals("connection lost", s.lastError);
        assertFalse(s.stopped);
    }

    @Test
    public void aNameTakenMeanwhileIsCountedApartFromFailures() {
        final WebDavUploadRun.Summary s = new WebDavUploadRun().run(targets("a.pdf", "b.pdf"), (target, cancel) -> {
            if (target.name.equals("a.pdf")) {
                throw new FolderSync.NameTaken("a.pdf");
            }
        }, null);

        assertEquals(1, s.done);
        assertEquals(1, s.taken);
        assertEquals(0, s.failed);
        assertNull(s.lastError);
    }

    @Test
    public void stopDropsTheFileBeingCopiedAndStartsNoOther() {
        final WebDavUploadRun run = new WebDavUploadRun();
        final List<String> sent = new ArrayList<>();
        final WebDavUploadRun.Summary s = run.run(targets("a.pdf", "b.pdf", "c.pdf"), (target, cancel) -> {
            sent.add(target.name);
            if (target.name.equals("b.pdf")) {
                // the reader taps Stop during the copy, which then gives up
                run.cancel();
                assertTrue(cancel.isCancelled());
                throw new IOException("cancelled");
            }
        }, null);

        assertEquals(Arrays.asList("a.pdf", "b.pdf"), sent);
        assertEquals(1, s.done);
        assertEquals(0, s.failed);
        assertTrue(s.stopped);
    }

    @Test
    public void anExceptionWithoutWordsStillSaysWhatItWas() {
        final WebDavUploadRun.Summary s = new WebDavUploadRun().run(targets("a.pdf"), (target, cancel) -> {
            throw new SecurityException();
        }, null);

        assertEquals(1, s.failed);
        assertEquals("SecurityException", s.lastError);
    }
}
