package com.foobnix.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.foobnix.android.utils.IO;
import com.foobnix.android.utils.LOG;
import com.foobnix.webdav.FolderSync;

import org.ebookdroid.common.settings.books.SharedBooks;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.yggdrasil.LinkedJSONObject;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.io.File;
import java.util.concurrent.TimeUnit;

/** One book's record written into the progress file every device shares, which a sync writes too. */
public class ProgressFileTest {

    private static final long HOUR = 60L * 60 * 1000;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private MockedStatic<LOG> log;
    private File file;
    private long now;

    @Before
    public void setUp() throws Exception {
        log = Mockito.mockStatic(LOG.class, Mockito.withSettings().stubOnly());
        file = new File(tmp.getRoot(), "app-Progress.json");
        now = System.currentTimeMillis();
    }

    @After
    public void tearDown() {
        log.close();
    }

    private static LinkedJSONObject record(double page, long time, String device) {
        final LinkedJSONObject r = new LinkedJSONObject();
        r.put("p", page);
        r.put("t", time);
        r.put("dv", device);
        return r;
    }

    private LinkedJSONObject stored(String book) {
        return IO.readJsonObject(file).getJSONObject(book);
    }

    @Test
    public void aReadGoesInBesideTheOtherBooks() {
        SharedBooks.putRecord(file, "a.pdf", record(0.05, now - HOUR, "phone"), false);
        SharedBooks.putRecord(file, "b.pdf", record(0.5, now, "phone"), false);
        SharedBooks.putRecord(file, "a.pdf", record(0.06, now, "phone"), false);
        assertEquals(0.06, stored("a.pdf").getDouble("p"), 0);
        assertEquals(0.5, stored("b.pdf").getDouble("p"), 0);
    }

    @Test
    public void aPageJustOpenedDoesNotReplaceANewerRead() {
        // a sync brought the tablet's read while the book opened at the page known here
        SharedBooks.putRecord(file, "a.pdf", record(0.5, now - HOUR, "tablet"), false);
        SharedBooks.putRecord(file, "a.pdf", record(0.05, now - 24 * HOUR, "phone"), true);
        assertEquals(0.5, stored("a.pdf").getDouble("p"), 0);
        assertEquals(now - HOUR, stored("a.pdf").getLong("t"));
        assertEquals("tablet", stored("a.pdf").getString("dv"));
    }

    @Test
    public void aPageJustOpenedReplacesAnOlderRead() {
        SharedBooks.putRecord(file, "a.pdf", record(0.4, now - 48 * HOUR, "tablet"), false);
        SharedBooks.putRecord(file, "a.pdf", record(0.05, now - 24 * HOUR, "phone"), true);
        assertEquals("phone", stored("a.pdf").getString("dv"));
    }

    /** The file is read when it is written, not when the save was asked for: a sync may come in between. */
    @Test
    public void aSaveWaitsForTheSyncAndSeesWhatItWrote() throws Exception {
        SharedBooks.putRecord(file, "a.pdf", record(0.05, now - 24 * HOUR, "phone"), false);
        final Thread save;
        synchronized (FolderSync.LOCAL_FILES) {
            save = new Thread(() -> {
                try (MockedStatic<LOG> quiet = Mockito.mockStatic(LOG.class, Mockito.withSettings().stubOnly())) {
                    SharedBooks.putRecord(file, "a.pdf", record(0.05, now - 24 * HOUR, "phone"), true);
                }
            });
            save.start();
            save.join(200);
            assertTrue("the sync has the files", save.isAlive());
            final LinkedJSONObject synced = new LinkedJSONObject();
            synced.put("a.pdf", record(0.5, now - HOUR, "tablet"));
            synced.put("b.pdf", record(0.9, now - HOUR, "tablet"));
            IO.writeObjSync(file, synced);
        }
        save.join(TimeUnit.SECONDS.toMillis(5));
        assertFalse(save.isAlive());
        assertEquals("tablet", stored("a.pdf").getString("dv"));
        assertEquals("the other book the sync brought", 0.9, stored("b.pdf").getDouble("p"), 0);
    }
}
