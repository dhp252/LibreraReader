package com.foobnix.ai;

import android.app.Activity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AiProgressTest {

    private static final String KEY = AiTask.key("Book.epub", AiTask.HIGHLIGHTS);

    /** A job: what screens it was handed. */
    private static final class Job implements AiProgress.Attachable {
        final List<Object> screens = new ArrayList<>();

        @Override
        public void attach(Object screen, Activity owner) {
            screens.add(screen);
        }
    }

    /** A screen that hears waits and ends. */
    private static final class Screen implements AiProgress.TaskScreen {
        final List<String> heard = new ArrayList<>();

        @Override
        public void onWaiting(String status) {
            heard.add("waiting: " + status);
        }

        @Override
        public void onEnded(int state, String message) {
            heard.add("ended " + state + ": " + message);
        }
    }

    @Before
    public void setUp() {
        AiProgress.main = Runnable::run;
        AiProgress.clear();
    }

    @After
    public void tearDown() {
        AiProgress.clear();
    }

    @Test
    public void aScreenOpenedBeforeTheJobStartsGetsItWhenItStarts() {
        final Screen screen = new Screen();
        AiProgress.attach(KEY, null, screen);
        assertEquals(AiProgress.WAITING, AiProgress.state(KEY));
        assertFalse(AiProgress.isRunning(KEY));

        final Job job = new Job();
        AiProgress.started(KEY, job);
        assertEquals(1, job.screens.size());
        assertSame(screen, job.screens.get(0));
        assertTrue(AiProgress.isRunning(KEY));
        assertEquals(KEY, AiProgress.running());
    }

    @Test
    public void aScreenOpenedWhileItRunsGetsItAtOnceAndLeavesItWhenClosed() {
        final Job job = new Job();
        AiProgress.started(KEY, job);
        final Screen screen = new Screen();
        AiProgress.attach(KEY, null, screen);
        assertSame(screen, job.screens.get(0));

        AiProgress.detach(KEY, new Screen());
        assertEquals("another screen leaving changes nothing", 1, job.screens.size());
        AiProgress.detach(KEY, screen);
        assertNull(job.screens.get(1));
    }

    @Test
    public void theScreenHearsWaitsBetweenRunsAndTheEnd() {
        final Screen screen = new Screen();
        AiProgress.attach(KEY, null, screen);
        final Job first = new Job();
        AiProgress.started(KEY, first);
        AiProgress.waiting(KEY, "Waiting for the network");
        assertEquals(AiProgress.WAITING, AiProgress.state(KEY));
        assertEquals("Waiting for the network", AiProgress.status(KEY));
        assertNull(AiProgress.running());

        // the next run is a new job: the screen goes to it
        final Job second = new Job();
        AiProgress.started(KEY, second);
        assertSame(screen, second.screens.get(0));
        AiProgress.ended(KEY, AiProgress.CANCELLED, "Cancelled");
        assertEquals(AiProgress.CANCELLED, AiProgress.state(KEY));
        assertFalse(AiProgress.isRunning(KEY));
        assertEquals("[waiting: Waiting for the network, ended 4: Cancelled]", screen.heard.toString());
    }

    @Test
    public void tasksOfOtherBooksAreApart() {
        AiProgress.started(KEY, new Job());
        final String other = AiTask.key("Other.epub", AiTask.HIGHLIGHTS);
        assertEquals(-1, AiProgress.state(other));
        assertFalse(AiProgress.isRunning(other));
    }

    @Test
    public void listenersHearEveryChangeAndBusyMeansQueuedOrRunning() {
        final List<String> heard = new ArrayList<>();
        final AiProgress.Listener l = (key, state) -> heard.add(key + "=" + state);
        AiProgress.listen(l);
        assertFalse(AiProgress.isBusy(KEY));
        AiProgress.queued(KEY);
        assertTrue(AiProgress.isBusy(KEY));
        AiProgress.started(KEY, new Job());
        assertTrue(AiProgress.isBusy(KEY));
        AiProgress.waiting(KEY, "network");
        AiProgress.ended(KEY, AiProgress.DONE, "done");
        assertFalse(AiProgress.isBusy(KEY));
        AiProgress.unlisten(l);
        AiProgress.queued(KEY);
        assertEquals("[" + KEY + "=0, " + KEY + "=1, " + KEY + "=0, " + KEY + "=2]", heard.toString());
    }

    @Test
    public void aScreenThatFailsOrALeftScreenDoesNotStopTheOthers() {
        // calls queued for the main thread run later, as on a device
        final List<Runnable> queued = new ArrayList<>();
        AiProgress.main = queued::add;
        final List<String> heard = new ArrayList<>();
        AiProgress.listen((key, state) -> {
            throw new IllegalStateException("a listener on a closed screen");
        });
        AiProgress.listen((key, state) -> heard.add("state " + state));
        final Screen left = new Screen();
        AiProgress.attach(KEY, null, left);
        AiProgress.started(KEY, new Job());
        AiProgress.ended(KEY, AiProgress.DONE, "done");
        // the screen closed after the task's thread asked, before the main thread ran the call
        AiProgress.detach(KEY, left);
        for (Runnable r : queued) {
            r.run();
        }
        assertTrue(left.heard.isEmpty());
        assertEquals("[state 2, state 2]", heard.toString());

        final AiProgress.TaskScreen failing = new AiProgress.TaskScreen() {
            @Override
            public void onWaiting(String status) {
                throw new IllegalArgumentException("View not attached to window manager");
            }

            @Override
            public void onEnded(int state, String message) {
                throw new IllegalArgumentException("View not attached to window manager");
            }
        };
        queued.clear();
        AiProgress.attach(KEY, null, failing);
        AiProgress.waiting(KEY, "network");
        for (Runnable r : queued) {
            r.run();
        }
        assertEquals(AiProgress.WAITING, AiProgress.state(KEY));
    }

    @Test
    public void aTaskSaysWhetherItIsTheWholeBookAndItsStep() {
        AiProgress.queued(KEY, false);
        assertEquals(Boolean.FALSE, AiProgress.wholeBook(KEY));
        assertEquals(0, AiProgress.stepOf(KEY)[1]);

        AiProgress.started(KEY, new Job(), false);
        AiProgress.step(KEY, "Chapter 2", 2, 5);
        assertEquals(Boolean.FALSE, AiProgress.wholeBook(KEY));
        assertEquals(2, AiProgress.stepOf(KEY)[0]);
        assertEquals(5, AiProgress.stepOf(KEY)[1]);
        assertEquals("Chapter 2", AiProgress.stepText(KEY));

        // waiting between two runs: no step shown
        AiProgress.waiting(KEY, "network");
        assertEquals(0, AiProgress.stepOf(KEY)[1]);
        assertEquals("", AiProgress.stepText(KEY));
    }

    @Test
    public void aTaskQueuedAgainWithTheWholeBookIsTheWholeBook() {
        AiProgress.queued(KEY, false);
        AiProgress.ended(KEY, AiProgress.DONE, null);
        AiProgress.queued(KEY, true);
        assertEquals(Boolean.TRUE, AiProgress.wholeBook(KEY));
    }

    @Test
    public void aRunningTaskKeepsItsScopeWhenQueuedAgain() {
        AiProgress.started(KEY, new Job(), true);
        AiProgress.queued(KEY, false);
        assertEquals(Boolean.TRUE, AiProgress.wholeBook(KEY));
    }

    @Test
    public void aTaskRecoveredAfterARestartTakesItsScopeWhenItStarts() {
        AiProgress.queued(KEY);
        assertNull(AiProgress.wholeBook(KEY));
        AiProgress.started(KEY, new Job(), true);
        assertEquals(Boolean.TRUE, AiProgress.wholeBook(KEY));
    }

    @Test
    public void aTaskSaidToWaitIsIdleBusyOnlyAfterAWhileAndWithNoJob() {
        final long[] now = {1_000};
        AiProgress.clock = () -> now[0];
        try {
            AiProgress.queued(KEY, true);
            assertFalse(AiProgress.idleBusy(KEY, 15_000));
            now[0] += 15_000;
            assertTrue(AiProgress.idleBusy(KEY, 15_000));

            // its job runs: not idle
            AiProgress.started(KEY, new Job(), true);
            now[0] += 60_000;
            assertFalse(AiProgress.idleBusy(KEY, 15_000));

            // waiting between two runs, long: idle again
            AiProgress.waiting(KEY, "network");
            now[0] += 15_000;
            assertTrue(AiProgress.idleBusy(KEY, 15_000));

            // ended: not busy at all
            AiProgress.ended(KEY, AiProgress.CANCELLED, "x");
            assertFalse(AiProgress.idleBusy(KEY, 0));
            assertFalse(AiProgress.isBusy(KEY));
        } finally {
            AiProgress.clock = System::currentTimeMillis;
        }
    }

    @Test
    public void anUnknownTaskIsNotIdleBusy() {
        assertFalse(AiProgress.idleBusy("map:Other.epub", 0));
    }
}
