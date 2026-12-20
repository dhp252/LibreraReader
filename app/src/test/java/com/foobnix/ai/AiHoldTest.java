package com.foobnix.ai;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AiHoldTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private static AiTask task(String kind, String path) {
        final Map<String, Object> m = new HashMap<>();
        m.put("kind", kind);
        m.put("path", path);
        m.put("title", "The Prince");
        m.put("width", 1080);
        m.put("height", 2340);
        m.put("fontSize", 18);
        m.put("page", 41);
        m.put("wholeBook", true);
        return AiTask.fromMap(m);
    }

    @Test
    public void aTaskHoldsTheTurnUntilItLetsGo() throws Exception {
        final File folder = temp.newFolder("ai-work");
        assertNull(AiHold.holder(folder));
        final AiTask marks = task(AiTask.HIGHLIGHTS, "/sdcard/Books/The Prince.epub");
        AiHold.take(folder, marks);
        assertEquals("highlights:The Prince.epub", AiHold.holder(folder));
        // the spec comes back, so opening the app can run it again
        final AiTask back = AiHold.task(folder);
        assertNotNull(back);
        assertEquals(marks.key(), back.key());
        assertTrue(back.wholeBook);
        assertEquals(1080, back.width);

        AiHold.release(folder, "map:Other.pdf", true);
        assertEquals("another task does not let go of it", marks.key(), AiHold.holder(folder));
        AiHold.release(folder, marks.key(), true);
        assertNull(AiHold.holder(folder));
        assertNull(AiHold.task(folder));
        assertFalse("nothing kept: no file", new File(folder, AiHold.FILE).exists());
    }

    @Test
    public void runsThatWereNotFailuresAreCountedPerWork() throws Exception {
        final File folder = temp.newFolder("ai-work");
        final AiTask marks = task(AiTask.HIGHLIGHTS, "/b/One.pdf");
        AiHold.take(folder, marks);
        AiHold.countWait(folder, marks.key(), "w1");
        AiHold.countWait(folder, marks.key(), "w1");
        assertEquals(2, AiHold.waits(folder, marks.key(), "w1"));
        // the same work's next run keeps its count
        AiHold.take(folder, marks);
        assertEquals(2, AiHold.waits(folder, marks.key(), "w1"));
        // queued again (a new work): WorkManager counts from none, and so does the hold
        assertEquals(0, AiHold.waits(folder, marks.key(), "w2"));
        AiHold.countWait(folder, marks.key(), "w2");
        assertEquals(1, AiHold.waits(folder, marks.key(), "w2"));
        // a task that only waited for the paused holder is counted too
        AiHold.countWait(folder, "map:Other.pdf", "w9");
        assertEquals(1, AiHold.waits(folder, "map:Other.pdf", "w9"));
        // waiting for its batch it lets go of the turn, but its work runs again: the count stays
        AiHold.release(folder, marks.key(), false);
        assertNull(AiHold.holder(folder));
        assertEquals(1, AiHold.waits(folder, marks.key(), "w2"));
        // ended for good: forgotten
        AiHold.release(folder, marks.key(), true);
        assertEquals(0, AiHold.waits(folder, marks.key(), "w2"));
        assertEquals(1, AiHold.waits(folder, "map:Other.pdf", "w9"));
    }

    @Test
    public void tasksThatGaveTheirThreadBackRunWhenTheHolderLetsGo() throws Exception {
        final File folder = temp.newFolder("ai-work");
        final AiTask marks = task(AiTask.HIGHLIGHTS, "/b/One.pdf");
        final AiTask map = task(AiTask.MAP, "/b/One.pdf");
        final AiTask summary = task(AiTask.BOOK_SUMMARY, "/b/Two.pdf");
        AiHold.take(folder, marks);
        AiHold.waitFor(folder, map);
        AiHold.waitFor(folder, summary);
        AiHold.waitFor(folder, map);
        // one that takes the turn no longer waits
        AiHold.take(folder, summary);
        AiHold.take(folder, marks);
        final List<AiTask> waiting = AiHold.takeWaiters(folder);
        assertEquals(1, waiting.size());
        assertEquals(map.key(), waiting.get(0).key());
        assertTrue("taken off the list", AiHold.takeWaiters(folder).isEmpty());
        // a cancelled waiter is no longer queued again
        AiHold.waitFor(folder, map);
        AiHold.release(folder, map.key(), true);
        assertTrue(AiHold.takeWaiters(folder).isEmpty());
    }

    @Test
    public void clearingABookLetsItsTasksGo() throws Exception {
        final File folder = temp.newFolder("ai-work");
        AiHold.take(folder, task(AiTask.MAP, "/b/One.pdf"));
        AiHold.waitFor(folder, task(AiTask.HIGHLIGHTS, "/b/One.pdf"));
        AiHold.countWait(folder, "map:One.pdf", "w1");
        AiHold.releaseBook(folder, "Two.pdf");
        assertEquals("map:One.pdf", AiHold.holder(folder));
        AiHold.waitFor(folder, task(AiTask.HIGHLIGHTS, "/b/Two.pdf"));
        AiHold.releaseBook(folder, "One.pdf");
        assertNull(AiHold.holder(folder));
        assertEquals(0, AiHold.waits(folder, "map:One.pdf", "w1"));
        final List<AiTask> waiting = AiHold.takeWaiters(folder);
        assertEquals(1, waiting.size());
        assertEquals("highlights:Two.pdf", waiting.get(0).key());
    }

    @Test
    public void aHolderThatFailedBacksOffUntilItsNextRun() throws Exception {
        // opening the app must not queue it anew: its five tries would start from none each time
        final File folder = temp.newFolder("ai-work");
        final AiTask marks = task(AiTask.HIGHLIGHTS, "/b/One.pdf");
        assertFalse(AiHold.backingOff(folder));
        AiHold.take(folder, marks);
        assertFalse("paused without a failed run (offline, killed)", AiHold.backingOff(folder));
        AiHold.failed(folder, "map:Other.pdf");
        assertFalse("not the holder", AiHold.backingOff(folder));
        AiHold.failed(folder, marks.key());
        assertTrue(AiHold.backingOff(folder));
        assertEquals("it still holds the turn", marks.key(), AiHold.holder(folder));
        // its next run starts: a pause from here on is resumed again
        AiHold.take(folder, marks);
        assertFalse(AiHold.backingOff(folder));
        AiHold.failed(folder, marks.key());
        AiHold.release(folder, marks.key(), true);
        assertFalse(AiHold.backingOff(folder));
    }

    @Test
    public void aHalfWrittenFileHoldsNothing() throws Exception {
        final File folder = temp.newFolder("ai-work");
        try (FileOutputStream out = new FileOutputStream(new File(folder, AiHold.FILE))) {
            out.write("{\"key\":\"highlights:x".getBytes("UTF-8"));
        }
        assertNull(AiHold.holder(folder));
        AiHold.take(folder, task(AiTask.HIGHLIGHTS, "/b/x"));
        assertEquals("highlights:x", AiHold.holder(folder));
    }
}
