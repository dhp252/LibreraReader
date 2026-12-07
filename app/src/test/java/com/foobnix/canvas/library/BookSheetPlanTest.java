package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class BookSheetPlanTest {

    /** A local PDF in the library, with everything the old menu could offer switched on. */
    private static BookSheetPlan.Flags full() {
        final BookSheetPlan.Flags f = new BookSheetPlan.Flags();
        f.local = true;
        f.canStar = true;
        f.canSend = true;
        f.canOpenWith = true;
        f.showInfo = true;
        f.isTxt = true;
        f.canTag = true;
        f.canCopy = true;
        f.syncOffered = true;
        f.cloudsEnabled = true;
        f.canExportNotes = true;
        f.isPdf = true;
        f.canDelete = true;
        return f;
    }

    @Test
    public void everyLibraryActionOfTheOldMenuIsThere() {
        final List<Integer> all = BookSheetPlan.of(full()).all();
        for (int action : new int[]{BookSheetPlan.FAVOURITE, BookSheetPlan.SHARE, BookSheetPlan.OPEN_WITH,
                BookSheetPlan.INFO, BookSheetPlan.EDIT, BookSheetPlan.TAGS, BookSheetPlan.PLAYLIST,
                BookSheetPlan.COPY, BookSheetPlan.SYNC, BookSheetPlan.UPLOAD, BookSheetPlan.EXPORT_NOTES,
                BookSheetPlan.REFLOW, BookSheetPlan.RESET_PROGRESS, BookSheetPlan.ERASE_MARKS,
                BookSheetPlan.REMOVE_FROM_LIBRARY, BookSheetPlan.DELETE_FILE}) {
            assertTrue("missing " + action, all.contains(action));
        }
        assertFalse(all.contains(BookSheetPlan.OPEN));
        assertFalse(all.contains(BookSheetPlan.ADD_TO_LIBRARY));
    }

    @Test
    public void quickActionsInOrderAndDestructiveLast() {
        final BookSheetPlan p = BookSheetPlan.of(full());
        assertEquals(Arrays.asList(BookSheetPlan.FAVOURITE, BookSheetPlan.SHARE, BookSheetPlan.OPEN_WITH,
                BookSheetPlan.INFO), p.quick);
        final List<Integer> all = p.all();
        assertEquals(BookSheetPlan.DELETE_FILE, (int) all.get(all.size() - 1));
        assertEquals(Arrays.asList(BookSheetPlan.RESET_PROGRESS, BookSheetPlan.ERASE_MARKS,
                BookSheetPlan.REMOVE_FROM_LIBRARY, BookSheetPlan.DELETE_FILE), p.danger);
    }

    @Test
    public void excludedBookOffersAddBack() {
        final BookSheetPlan.Flags f = full();
        f.excluded = true;
        final BookSheetPlan p = BookSheetPlan.of(f);
        assertTrue(p.organise.contains(BookSheetPlan.ADD_TO_LIBRARY));
        assertFalse(p.danger.contains(BookSheetPlan.REMOVE_FROM_LIBRARY));
    }

    @Test
    public void recentAddsRemoveFromRecentOutsideTheDestructiveRows() {
        final BookSheetPlan.Flags f = full();
        assertFalse(BookSheetPlan.of(f).all().contains(BookSheetPlan.REMOVE_FROM_RECENT));
        f.removeFromRecent = true;
        final BookSheetPlan p = BookSheetPlan.of(f);
        assertEquals(BookSheetPlan.REMOVE_FROM_RECENT, (int) p.organise.get(p.organise.size() - 1));
        assertFalse(p.danger.contains(BookSheetPlan.REMOVE_FROM_RECENT));
    }

    @Test
    public void bookOfRecentWhoseFileHasGoneCanStillBeRemovedFromRecent() {
        final BookSheetPlan.Flags f = new BookSheetPlan.Flags();
        f.removeFromRecent = true;
        assertEquals(Arrays.asList(BookSheetPlan.REMOVE_FROM_RECENT), BookSheetPlan.of(f).all());
    }

    @Test
    public void playlistHasNoAddToPlaylist() {
        final BookSheetPlan.Flags f = full();
        f.isPlaylist = true;
        assertFalse(BookSheetPlan.of(f).all().contains(BookSheetPlan.PLAYLIST));
    }

    @Test
    public void webdavServerOnlyBook() {
        final BookSheetPlan.Flags f = new BookSheetPlan.Flags();
        f.webdavOpen = true;
        f.canOpenWith = true;
        f.webdavDeleteServer = true;
        final BookSheetPlan p = BookSheetPlan.of(f);
        assertEquals(Arrays.asList(BookSheetPlan.OPEN, BookSheetPlan.OPEN_WITH), p.quick);
        assertTrue(p.organise.isEmpty());
        assertTrue(p.notes.isEmpty());
        assertEquals(Arrays.asList(BookSheetPlan.DELETE_SERVER), p.danger);
    }

    @Test
    public void webdavDownloadedBookRemovesDownloadInsteadOfDeleteFile() {
        final BookSheetPlan.Flags f = full();
        f.webdavOpen = true;
        f.webdavRemoveDownload = true;
        f.webdavDeleteServer = true;
        final BookSheetPlan p = BookSheetPlan.of(f);
        assertEquals(BookSheetPlan.OPEN, (int) p.quick.get(0));
        assertTrue(p.danger.contains(BookSheetPlan.REMOVE_DOWNLOAD));
        assertFalse(p.danger.contains(BookSheetPlan.DELETE_FILE));
        assertEquals(BookSheetPlan.DELETE_SERVER, (int) p.danger.get(p.danger.size() - 1));
    }

    @Test
    public void clearAiResultsShowsOnlyForABookThatHasSome() {
        final BookSheetPlan.Flags f = full();
        assertFalse(BookSheetPlan.of(f).all().contains(BookSheetPlan.CLEAR_AI));
        f.hasAiResults = true;
        // with the destructive rows, after Erase my annotations
        assertEquals(Arrays.asList(BookSheetPlan.RESET_PROGRESS, BookSheetPlan.ERASE_MARKS, BookSheetPlan.CLEAR_AI,
                BookSheetPlan.REMOVE_FROM_LIBRARY, BookSheetPlan.DELETE_FILE), BookSheetPlan.of(f).danger);
        // not for a book that is only on the server
        f.local = false;
        assertFalse(BookSheetPlan.of(f).all().contains(BookSheetPlan.CLEAR_AI));
        assertTrue(BookSheetPlan.confirms(BookSheetPlan.CLEAR_AI));
        assertFalse(BookSheetPlan.undoable(BookSheetPlan.CLEAR_AI));
    }

    @Test
    public void undoAndConfirmRules() {
        assertTrue(BookSheetPlan.undoable(BookSheetPlan.RESET_PROGRESS));
        assertTrue(BookSheetPlan.undoable(BookSheetPlan.REMOVE_DOWNLOAD));
        assertTrue(BookSheetPlan.undoable(BookSheetPlan.REMOVE_FROM_LIBRARY));
        assertFalse(BookSheetPlan.undoable(BookSheetPlan.DELETE_FILE));
        assertTrue(BookSheetPlan.confirms(BookSheetPlan.DELETE_FILE));
        assertTrue(BookSheetPlan.confirms(BookSheetPlan.DELETE_SERVER));
        assertFalse(BookSheetPlan.confirms(BookSheetPlan.REMOVE_DOWNLOAD));
    }
}
