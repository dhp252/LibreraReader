package com.foobnix.webdav;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WebDavDownloadsTest {

    private static WebDavClient.Entry book(String name) {
        return new WebDavClient.Entry("Books/" + name, false, 100, 0, null);
    }

    private static void waitFor(java.util.function.BooleanSupplier ok) throws Exception {
        final long end = System.currentTimeMillis() + 5000;
        while (!ok.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(5);
        }
        assertTrue(ok.getAsBoolean());
    }

    @Test
    public void fractionIsUnknownWithoutALength() {
        assertEquals(-1f, WebDavDownloads.fraction(10, -1), 0);
        assertEquals(-1f, WebDavDownloads.fraction(10, 0), 0);
        assertEquals(0.25f, WebDavDownloads.fraction(25, 100), 0.0001f);
        assertEquals(1f, WebDavDownloads.fraction(150, 100), 0);
    }

    @Test
    public void booksAreFetchedOneAtATimeInOrder() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final List<String> order = Collections.synchronizedList(new ArrayList<String>());
        final int[] running = {0};
        final int[] most = {0};
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf"), book("c.pdf")), (entry, progress, cancel) -> {
            synchronized (running) {
                running[0]++;
                most[0] = Math.max(most[0], running[0]);
            }
            progress.onProgress(50, 100);
            order.add(entry.path);
            synchronized (running) {
                running[0]--;
            }
        });
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Arrays.asList("Books/a.pdf", "Books/b.pdf", "Books/c.pdf"), order);
        assertEquals(1, most[0]);
        assertEquals(3, downloads.doneInRun());
        assertEquals(0, downloads.failedInRun());
    }

    @Test
    public void aBookAlreadyQueuedIsNotAddedTwice() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final WebDavDownloads.Fetcher wait = (entry, progress, cancel) -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        };
        assertEquals(2, downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), wait));
        assertEquals(1, downloads.enqueue(Arrays.asList(book("b.pdf"), book("c.pdf")), wait));
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);
        assertEquals(WebDavDownloads.QUEUED, downloads.stateOf("Books/b.pdf"));
        assertEquals(WebDavDownloads.NONE, downloads.stateOf("Books/z.pdf"));
        release.countDown();
        waitFor(() -> downloads.pending() == 0);
    }

    @Test
    public void cancelDropsTheWaitingAndStopsTheActive() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final List<String> started = Collections.synchronizedList(new ArrayList<String>());
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), (entry, progress, cancel) -> {
            started.add(entry.path);
            while (!cancel.isCancelled()) {
                try {
                    Thread.sleep(5);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
            throw new IOException("cancelled");
        });
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);
        downloads.cancelAll();
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Collections.singletonList("Books/a.pdf"), started);
        assertEquals(0, downloads.failedInRun());
    }

    @Test
    public void aFailedBookIsCountedAndTheQueueGoesOn() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final List<String> done = Collections.synchronizedList(new ArrayList<String>());
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), (entry, progress, cancel) -> {
            if (entry.path.endsWith("a.pdf")) {
                throw new IOException("boom");
            }
            done.add(entry.path);
        });
        waitFor(() -> downloads.pending() == 0);
        assertEquals(1, downloads.failedInRun());
        assertEquals("boom", downloads.lastError());
        assertEquals(Collections.singletonList("Books/b.pdf"), done);
    }

    @Test
    public void fetchNowReportsProgressAndRefusesABookBeingFetched() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final float[] seen = {-2};
        assertTrue(downloads.fetchNow(book("a.pdf"), (entry, progress, cancel) -> {
            progress.onProgress(40, 100);
            seen[0] = downloads.fractionOf(entry.path);
            assertFalse(downloads.fetchNow(entry, (e, p, c) -> {
            }));
        }));
        assertEquals(0.4f, seen[0], 0.0001f);
        assertEquals(WebDavDownloads.NONE, downloads.stateOf("Books/a.pdf"));
    }
}
