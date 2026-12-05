package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UndoNameTest {

    @Test
    public void roundTrip() {
        final String hidden = UndoName.hide("My Book.v2.epub", 1733400000000L);
        assertEquals(".My Book.v2.epub.1733400000000.undo.tmp", hidden);
        assertTrue(UndoName.isHidden(hidden));
        assertEquals("My Book.v2.epub", UndoName.original(hidden));
        assertEquals(1733400000000L, UndoName.stamp(hidden));
    }

    @Test
    public void hiddenNameIsSkippedBySyncRules() {
        // FolderSync.accept skips names starting with "." and ending in ".tmp"
        final String hidden = UndoName.hide("a.pdf", 1L);
        assertTrue(hidden.startsWith("."));
        assertTrue(hidden.endsWith(".tmp"));
    }

    @Test
    public void otherNamesAreNotHidden() {
        assertFalse(UndoName.isHidden("a.epub"));
        assertFalse(UndoName.isHidden(".a.epub.part"));
        assertFalse(UndoName.isHidden(".undo.tmp"));
        assertFalse(UndoName.isHidden(null));
        assertNull(UndoName.original("a.epub"));
        assertEquals(-1, UndoName.stamp("a.epub"));
        assertEquals(-1, UndoName.stamp(".a.epub.x.undo.tmp"));
    }

    @Test
    public void staleAfterTenMinutes() {
        final String hidden = UndoName.hide("a.epub", 1000L);
        assertFalse(UndoName.isStale(hidden, 1000L + 5000L));
        assertTrue(UndoName.isStale(hidden, 1000L + UndoName.STALE_MS + 1));
        assertFalse(UndoName.isStale("a.epub", Long.MAX_VALUE));
    }

    @Test
    public void sweepDeletesOnlyTheStaleHiddenCopies() throws Exception {
        final java.io.File folder = java.nio.file.Files.createTempDirectory("undo-name").toFile();
        final long now = 1733400000000L;
        final java.io.File book = new java.io.File(folder, "a.epub");
        final java.io.File fresh = new java.io.File(folder, UndoName.hide("b.epub", now - 5000L));
        final java.io.File stale = new java.io.File(folder, UndoName.hide("c.epub", now - UndoName.STALE_MS - 1));
        assertTrue(book.createNewFile() && fresh.createNewFile() && stale.createNewFile());
        assertEquals(1, UndoName.sweep(folder, now));
        assertTrue(book.exists());
        assertTrue(fresh.exists());
        assertFalse(stale.exists());
        assertEquals(0, UndoName.sweep(null, now));
        assertTrue(book.delete() && fresh.delete() && folder.delete());
    }
}
