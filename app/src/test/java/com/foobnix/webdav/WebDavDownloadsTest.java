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
import static org.junit.Assert.fail;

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

    // ---- one book: cancel, download, just arrived (DHP 2026-12-05) -----------------------------

    /** A fetcher that, like WebDavClient.download, stops with an IOException between chunks once cancelled. */
    private static WebDavDownloads.Fetcher untilCancelledOr(CountDownLatch release, List<String> started, List<String> arrived) {
        return (entry, progress, cancel) -> {
            started.add(entry.path);
            try {
                while (!release.await(5, TimeUnit.MILLISECONDS)) {
                    if (cancel.isCancelled()) {
                        throw new IOException("GET " + entry.path + ": cancelled");
                    }
                }
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            if (cancel.isCancelled()) {
                throw new IOException("GET " + entry.path + ": cancelled");
            }
            arrived.add(entry.path);
        };
    }

    private static List<String> list() {
        return Collections.synchronizedList(new ArrayList<String>());
    }

    /**
     * A fetcher on a server that stopped answering: it sits in one read, never reaching the
     * question between chunks, until the request is broken off (as OkHttp's Call.cancel does).
     */
    private static WebDavDownloads.Fetcher stalled(final CountDownLatch started, final CountDownLatch aborted) {
        return (entry, progress, cancel) -> {
            cancel.onAbortable(aborted::countDown);
            started.countDown();
            try {
                if (!aborted.await(20, TimeUnit.SECONDS)) {
                    throw new IOException("GET " + entry.path + ": timeout");
                }
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            throw new IOException("Canceled");
        };
    }

    @Test
    public void cancellingABookWhoseServerStalledStopsItAtOnce() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch aborted = new CountDownLatch(1);
        final List<String> ended = Collections.synchronizedList(new ArrayList<String>());
        downloads.download(book("big.pdf"), stalled(started, aborted),
                (entry, arrived, error) -> ended.add(arrived + " " + error));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        assertEquals(WebDavDownloads.ACTIVE, downloads.stateOf("Books/big.pdf"));

        final long before = System.currentTimeMillis();
        assertTrue(downloads.cancel("Books/big.pdf"));
        waitFor(() -> downloads.stateOf("Books/big.pdf") == WebDavDownloads.NONE);

        // well before the 20 s the stalled read would have taken, and not counted as a failure
        assertTrue(System.currentTimeMillis() - before < 3000);
        waitFor(() -> ended.size() == 1);
        assertEquals("false null", ended.get(0));
        assertEquals(0, downloads.pending());
    }

    @Test
    public void stoppingTheRunBreaksOffItsStalledBook() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch aborted = new CountDownLatch(1);
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), stalled(started, aborted));
        assertTrue(started.await(5, TimeUnit.SECONDS));

        final long before = System.currentTimeMillis();
        downloads.cancelAll();
        waitFor(() -> downloads.pending() == 0);

        assertTrue(System.currentTimeMillis() - before < 3000);
        assertEquals(0, downloads.failedInRun());
    }

    @Test
    public void aBookCancelledWhileItsRequestIsSetUpIsBrokenOffWhenItStarts() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch active = new CountDownLatch(1);
        final CountDownLatch cancelled = new CountDownLatch(1);
        final CountDownLatch aborted = new CountDownLatch(1);
        downloads.download(book("big.pdf"), (entry, progress, cancel) -> {
            active.countDown();
            try {
                // the cancel comes before the request exists
                assertTrue(cancelled.await(5, TimeUnit.SECONDS));
                cancel.onAbortable(aborted::countDown);
                assertTrue(aborted.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            throw new IOException("Canceled");
        }, null);
        assertTrue(active.await(5, TimeUnit.SECONDS));
        waitFor(() -> downloads.stateOf("Books/big.pdf") == WebDavDownloads.ACTIVE);
        assertTrue(downloads.cancel("Books/big.pdf"));
        cancelled.countDown();
        waitFor(() -> downloads.stateOf("Books/big.pdf") == WebDavDownloads.NONE);
        assertEquals(0, aborted.getCount());
    }

    @Test
    public void cancellingAWaitingBookDropsItAtOnceAndKeepsTheRunRight() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf"), book("c.pdf")), untilCancelledOr(release, started, arrived));
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);

        assertTrue(downloads.cancel("Books/b.pdf"));
        assertEquals(WebDavDownloads.NONE, downloads.stateOf("Books/b.pdf"));
        assertEquals(2, downloads.queuePending());
        assertEquals(2, downloads.totalInRun());
        assertFalse(downloads.cancel("Books/b.pdf"));

        release.countDown();
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Arrays.asList("Books/a.pdf", "Books/c.pdf"), arrived);
        assertEquals(2, downloads.doneInRun());
        assertEquals(2, downloads.totalInRun());
        assertEquals(0, downloads.failedInRun());
    }

    @Test
    public void cancellingTheActiveBookStopsOnlyItWithoutAFailure() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), (entry, progress, cancel) -> {
            if (entry.path.endsWith("a.pdf")) {
                untilCancelledOr(release, started, arrived).fetch(entry, progress, cancel);
            } else {
                arrived.add(entry.path);
            }
        });
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);

        assertTrue(downloads.cancel("Books/a.pdf"));
        // the run no longer counts it at once; the fetch itself stops at its next chunk
        assertEquals(1, downloads.totalInRun());
        assertEquals(1, downloads.queuePending());
        waitFor(() -> downloads.pending() == 0);

        assertEquals(WebDavDownloads.NONE, downloads.stateOf("Books/a.pdf"));
        assertEquals(Collections.singletonList("Books/b.pdf"), arrived);
        assertEquals(1, downloads.doneInRun());
        assertEquals(1, downloads.totalInRun());
        assertEquals(0, downloads.failedInRun());
        assertEquals(-1, downloads.arrivedAgo("Books/a.pdf"));
        assertTrue(downloads.arrivedAgo("Books/b.pdf") >= 0);
    }

    @Test
    public void oneBookDownloadsOutsideTheRunAndBeforeItsWaitingBooks() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        final int[] running = {0};
        final int[] most = {0};
        final WebDavDownloads.Fetcher fetcher = (entry, progress, cancel) -> {
            synchronized (running) {
                running[0]++;
                most[0] = Math.max(most[0], running[0]);
            }
            try {
                untilCancelledOr(release, started, arrived).fetch(entry, progress, cancel);
            } finally {
                synchronized (running) {
                    running[0]--;
                }
            }
        };
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), fetcher);
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);

        final List<String> outcomes = list();
        assertTrue(downloads.download(book("x.pdf"), fetcher, (entry, ok, error) -> outcomes.add(entry.path + " " + ok + " " + error)));
        assertFalse(downloads.download(book("x.pdf"), fetcher, null));
        assertFalse(downloads.download(book("b.pdf"), fetcher, null));
        assertEquals(WebDavDownloads.QUEUED, downloads.stateOf("Books/x.pdf"));
        // the run's status line and Stop button are about the run only
        assertEquals(2, downloads.queuePending());
        assertEquals(2, downloads.totalInRun());
        assertEquals(3, downloads.pending());

        release.countDown();
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Arrays.asList("Books/a.pdf", "Books/x.pdf", "Books/b.pdf"), arrived);
        assertEquals(1, most[0]);
        assertEquals(2, downloads.doneInRun());
        assertEquals(2, downloads.totalInRun());
        assertEquals(Collections.singletonList("Books/x.pdf true null"), outcomes);
    }

    @Test
    public void aFailedOrCancelledSingleBookTellsItsOutcomeNotTheRun() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final List<String> outcomes = list();
        final WebDavDownloads.Outcome told = (entry, ok, error) -> outcomes.add(entry.getName() + " " + ok + " " + error);
        downloads.download(book("bad.pdf"), (entry, progress, cancel) -> {
            throw new IOException("boom");
        }, told);
        waitFor(() -> outcomes.size() == 1);
        assertEquals("bad.pdf false boom", outcomes.get(0));
        assertEquals(0, downloads.failedInRun());

        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        downloads.download(book("slow.pdf"), untilCancelledOr(release, started, arrived), told);
        downloads.download(book("next.pdf"), untilCancelledOr(release, started, arrived), told);
        waitFor(() -> downloads.stateOf("Books/slow.pdf") == WebDavDownloads.ACTIVE);
        downloads.cancel("Books/next.pdf");
        downloads.cancel("Books/slow.pdf");
        waitFor(() -> downloads.pending() == 0);
        assertTrue(outcomes.contains("next.pdf false null"));
        assertTrue(outcomes.contains("slow.pdf false null"));
        assertEquals(3, outcomes.size());
        assertEquals(Collections.singletonList("Books/slow.pdf"), started);
        assertTrue(arrived.isEmpty());
    }

    @Test
    public void stopTheRunLeavesSingleBooksGoing() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        final WebDavDownloads.Fetcher fetcher = untilCancelledOr(release, started, arrived);
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), fetcher);
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);
        downloads.download(book("x.pdf"), fetcher, null);

        downloads.cancelAll();
        assertEquals(WebDavDownloads.NONE, downloads.stateOf("Books/b.pdf"));
        assertEquals(WebDavDownloads.QUEUED, downloads.stateOf("Books/x.pdf"));
        waitFor(() -> downloads.stateOf("Books/x.pdf") == WebDavDownloads.ACTIVE);
        release.countDown();
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Collections.singletonList("Books/x.pdf"), arrived);
        assertEquals(0, downloads.doneInRun());
        assertEquals(1, downloads.totalInRun());
    }

    @Test
    public void aRunStoppedWhileASingleBookIsFetchedStillCountsAsStopped() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        final WebDavDownloads.Fetcher fetcher = untilCancelledOr(release, started, arrived);
        // the worker is on a book from its badge; the run only waits behind it
        downloads.download(book("x.pdf"), fetcher, null);
        waitFor(() -> downloads.stateOf("Books/x.pdf") == WebDavDownloads.ACTIVE);
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), fetcher);

        downloads.cancelAll();
        assertEquals(0, downloads.queuePending());
        // the status line says "stopped" when the total is above what came
        assertTrue(downloads.totalInRun() > downloads.doneInRun());
        release.countDown();
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Collections.singletonList("Books/x.pdf"), arrived);
        assertEquals(0, downloads.doneInRun());
    }

    @Test
    public void aTappedBookWaitingInTheRunGoesFirst() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf"), book("c.pdf")), untilCancelledOr(release, started, arrived));
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);
        assertTrue(downloads.hurry("Books/c.pdf"));
        assertFalse(downloads.hurry("Books/a.pdf"));
        assertFalse(downloads.hurry("Books/z.pdf"));
        release.countDown();
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Arrays.asList("Books/a.pdf", "Books/c.pdf", "Books/b.pdf"), arrived);
        assertEquals(3, downloads.doneInRun());
    }

    @Test
    public void aCancelledTapOpensNothingAndReportsNothing() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        assertFalse(downloads.fetchNow(book("a.pdf"), (entry, progress, cancel) -> {
            progress.onProgress(10, 100);
            assertTrue(downloads.cancel(entry.path));
            // still being fetched until the fetch has stopped
            assertEquals(WebDavDownloads.ACTIVE, downloads.stateOf(entry.path));
            if (cancel.isCancelled()) {
                throw new IOException("GET " + entry.path + ": cancelled");
            }
        }));
        assertEquals(WebDavDownloads.NONE, downloads.stateOf("Books/a.pdf"));
        assertEquals(-1, downloads.arrivedAgo("Books/a.pdf"));

        try {
            downloads.fetchNow(book("b.pdf"), (entry, progress, cancel) -> {
                throw new IOException("boom");
            });
            fail("a failure is still thrown");
        } catch (IOException e) {
            assertEquals("boom", e.getMessage());
        }
        assertEquals(WebDavDownloads.NONE, downloads.stateOf("Books/b.pdf"));
    }

    @Test
    public void aTapTakesABookOutOfTheRun() throws Exception {
        final WebDavDownloads downloads = new WebDavDownloads();
        final CountDownLatch release = new CountDownLatch(1);
        final List<String> started = list(), arrived = list();
        downloads.enqueue(Arrays.asList(book("a.pdf"), book("b.pdf")), untilCancelledOr(release, started, arrived));
        waitFor(() -> downloads.stateOf("Books/a.pdf") == WebDavDownloads.ACTIVE);
        assertTrue(downloads.fetchNow(book("b.pdf"), (entry, progress, cancel) -> {
        }));
        assertEquals(1, downloads.totalInRun());
        release.countDown();
        waitFor(() -> downloads.pending() == 0);
        assertEquals(Collections.singletonList("Books/a.pdf"), arrived);
        assertEquals(1, downloads.doneInRun());
        assertEquals(1, downloads.totalInRun());
    }

    @Test
    public void anArrivalIsJustArrivedForAMomentByServerAndLocalPath() throws Exception {
        final long[] now = {1_000_000};
        final WebDavDownloads downloads = new WebDavDownloads(() -> now[0]);
        final WebDavDownloads.Fetcher fetcher = new WebDavDownloads.Fetcher() {
            @Override
            public void fetch(WebDavClient.Entry entry, WebDavClient.Progress progress, WebDavClient.Cancel cancel) {
            }

            @Override
            public String localPathOf(WebDavClient.Entry entry) {
                return "/sdcard/" + entry.path;
            }
        };
        assertFalse(downloads.justArrived("Books/a.pdf"));
        assertTrue(downloads.fetchNow(book("a.pdf"), fetcher));
        assertTrue(downloads.justArrived("Books/a.pdf"));
        assertTrue(downloads.justArrived("/sdcard/Books/a.pdf"));
        assertEquals(0, downloads.arrivedAgo("/sdcard/Books/a.pdf"));

        now[0] += WebDavDownloads.JUST_ARRIVED_MS - 1;
        assertTrue(downloads.justArrived("/sdcard/Books/a.pdf"));
        now[0] += 1;
        assertFalse(downloads.justArrived("/sdcard/Books/a.pdf"));
        // still known as here: the server-only item must not offer it again before the list is read again
        assertEquals(WebDavDownloads.JUST_ARRIVED_MS, downloads.arrivedAgo("Books/a.pdf"));

        now[0] += WebDavDownloads.ARRIVED_KEEP_MS;
        assertEquals(-1, downloads.arrivedAgo("Books/a.pdf"));
        assertEquals(-1, downloads.arrivedAgo("/sdcard/Books/a.pdf"));
        assertEquals(-1, downloads.arrivedAgo(null));

        // forgotten by either path (the local copy removed), and when fetched again
        assertTrue(downloads.fetchNow(book("b.pdf"), fetcher));
        downloads.forget("/sdcard/Books/b.pdf");
        assertEquals(-1, downloads.arrivedAgo("Books/b.pdf"));
        assertTrue(downloads.fetchNow(book("c.pdf"), fetcher));
        downloads.download(book("c.pdf"), (entry, progress, cancel) -> {
            throw new IOException("offline");
        }, null);
        assertEquals(-1, downloads.arrivedAgo("/sdcard/Books/c.pdf"));
        waitFor(() -> downloads.pending() == 0);
    }
}
