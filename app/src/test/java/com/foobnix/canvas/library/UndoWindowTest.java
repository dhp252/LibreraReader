package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

public class UndoWindowTest {

    @Test
    public void undoRunsOnceAndCommitNever() {
        final AtomicInteger undone = new AtomicInteger();
        final AtomicInteger committed = new AtomicInteger();
        final UndoWindow w = new UndoWindow(undone::incrementAndGet, committed::incrementAndGet);
        assertTrue(w.isOpen());
        assertTrue(w.undo());
        assertFalse(w.undo());
        assertFalse(w.commit());
        assertEquals(1, undone.get());
        assertEquals(0, committed.get());
        assertEquals(UndoWindow.UNDONE, w.state());
    }

    @Test
    public void commitRunsOnceAndUndoNever() {
        final AtomicInteger undone = new AtomicInteger();
        final AtomicInteger committed = new AtomicInteger();
        final UndoWindow w = new UndoWindow(undone::incrementAndGet, committed::incrementAndGet);
        assertTrue(w.commit());
        assertFalse(w.commit());
        assertFalse(w.undo());
        assertEquals(0, undone.get());
        assertEquals(1, committed.get());
        assertEquals(UndoWindow.COMMITTED, w.state());
        assertFalse(w.isOpen());
    }

    @Test
    public void nullActionsAreFine() {
        assertTrue(new UndoWindow(null, null).undo());
        assertTrue(new UndoWindow(null, null).commit());
    }
}
