package com.foobnix.canvas.library;

import com.foobnix.model.AppState;

/**
 * The Library's view is two choices (DHP 2026-12-05, library idea 6): a Layout (List, Compact,
 * Grid, or Grid without titles) and a Group by (none, Author, Series, ...). The tab still runs on
 * the one {@code AppState.libraryMode} it always had: this class turns the two choices into that
 * mode, and the old single mode into the two choices once, for readers who upgrade.
 * <p>
 * Pure (no Android types), so it is tested on the JVM.
 */
public final class LibraryView {

    /** "Group by: None" */
    public static final int NO_GROUP = 0;

    private LibraryView() {
    }

    /** A mode that lays books out (as opposed to a list of authors, series, ...). */
    public static boolean isLayout(int mode) {
        return mode == AppState.MODE_LIST || mode == AppState.MODE_LIST_COMPACT || mode == AppState.MODE_GRID
                || mode == AppState.MODE_COVERS;
    }

    /** A mode that groups books (authors, series, genres, ...). */
    public static boolean isGroup(int mode) {
        return mode == AppState.MODE_AUTHORS || mode == AppState.MODE_SERIES || mode == AppState.MODE_GENRE
                || mode == AppState.MODE_USER_TAGS || mode == AppState.MODE_KEYWORDS
                || mode == AppState.MODE_LANGUAGES || mode == AppState.MODE_PUBLICATION_DATE
                || mode == AppState.MODE_PUBLISHER;
    }

    /** A layout that is safe to use: anything that is not one becomes Grid. */
    public static int layoutOrDefault(int mode) {
        return isLayout(mode) ? mode : AppState.MODE_GRID;
    }

    /** The one mode the tab runs on: the group when there is one, else the layout. */
    public static int effective(int layout, int group) {
        return isGroup(group) ? group : layoutOrDefault(layout);
    }

    /**
     * Splits the old single mode in two. {@code previousMode} is the layout the tab came from
     * when it was on a group; returns {layout, group}.
     */
    public static int[] split(int libraryMode, int previousMode) {
        if (isGroup(libraryMode)) {
            return new int[]{layoutOrDefault(previousMode), libraryMode};
        }
        return new int[]{layoutOrDefault(libraryMode), NO_GROUP};
    }

    /** Moves an old install to the two choices, once; its Library looks as it did. */
    public static void migrate(AppState s) {
        if (s.libraryViewMigrated) {
            return;
        }
        int[] lg = split(s.libraryMode, s.previousLibraryMode);
        s.libraryLayout = lg[0];
        s.libraryGroup = lg[1];
        s.libraryViewMigrated = true;
    }

    /**
     * Keeps the two choices true to the mode the tab is on: Back, a tap on an author, or settings
     * that came from another device change {@code libraryMode} alone.
     */
    public static void reconcile(AppState s) {
        if (isGroup(s.libraryMode)) {
            s.libraryGroup = s.libraryMode;
        } else if (isLayout(s.libraryMode)) {
            s.libraryLayout = s.libraryMode;
        }
    }

    /** Layout picked: Grid picked on Grid-without-titles keeps the titles off. */
    public static int pickLayout(int current, int picked) {
        if (picked == AppState.MODE_GRID && current == AppState.MODE_COVERS) {
            return AppState.MODE_COVERS;
        }
        return layoutOrDefault(picked);
    }
}
