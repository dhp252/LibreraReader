package com.foobnix.canvas.library;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.foobnix.model.AppState;

import org.junit.Test;

public class LibraryViewTest {

    @Test
    public void layoutsAndGroupsAreDisjoint() {
        for (int m = 0; m <= 13; m++) {
            assertFalse(LibraryView.isLayout(m) && LibraryView.isGroup(m));
        }
        assertTrue(LibraryView.isLayout(AppState.MODE_COVERS));
        assertTrue(LibraryView.isGroup(AppState.MODE_PUBLISHER));
        assertFalse(LibraryView.isGroup(LibraryView.NO_GROUP));
    }

    @Test
    public void effectiveModeIsTheGroupElseTheLayout() {
        assertEquals(AppState.MODE_SERIES, LibraryView.effective(AppState.MODE_LIST, AppState.MODE_SERIES));
        assertEquals(AppState.MODE_LIST, LibraryView.effective(AppState.MODE_LIST, LibraryView.NO_GROUP));
        assertEquals(AppState.MODE_GRID, LibraryView.effective(AppState.MODE_AUTHORS, LibraryView.NO_GROUP));
    }

    @Test
    public void oldModeSplitsIntoLayoutAndGroup() {
        assertArrayEquals(new int[]{AppState.MODE_LIST_COMPACT, 0},
                LibraryView.split(AppState.MODE_LIST_COMPACT, AppState.MODE_GRID));
        assertArrayEquals(new int[]{AppState.MODE_LIST, AppState.MODE_AUTHORS},
                LibraryView.split(AppState.MODE_AUTHORS, AppState.MODE_LIST));
        // a previous mode that is itself a group falls back to Grid
        assertArrayEquals(new int[]{AppState.MODE_GRID, AppState.MODE_GENRE},
                LibraryView.split(AppState.MODE_GENRE, AppState.MODE_AUTHORS));
    }

    @Test
    public void pickingGridOnCoversKeepsTitlesOff() {
        assertEquals(AppState.MODE_COVERS, LibraryView.pickLayout(AppState.MODE_COVERS, AppState.MODE_GRID));
        assertEquals(AppState.MODE_GRID, LibraryView.pickLayout(AppState.MODE_LIST, AppState.MODE_GRID));
        assertEquals(AppState.MODE_LIST, LibraryView.pickLayout(AppState.MODE_COVERS, AppState.MODE_LIST));
    }
}
