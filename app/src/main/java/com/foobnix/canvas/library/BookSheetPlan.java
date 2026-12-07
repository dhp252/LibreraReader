package com.foobnix.canvas.library;

import java.util.ArrayList;
import java.util.List;

/**
 * Which actions the book sheet shows, and in which group (library idea 7): every action the old
 * book menu (ShareDialog) offered for a library book, sorted into quick actions, two groups of
 * rows and the destructive group last; plus the WebDAV tab's own (Open, Remove download, Delete
 * from server).
 * <p>
 * Pure (no Android types), so it is tested on the JVM. {@link BookSheet} reads the flags off the
 * book and draws the plan.
 */
public final class BookSheetPlan {

    // quick actions (the round buttons under the header)
    public static final int OPEN = 1;
    public static final int FAVOURITE = 2;
    public static final int SHARE = 3;
    public static final int OPEN_WITH = 4;
    public static final int INFO = 5;
    // organise
    public static final int EDIT = 10;
    public static final int TAGS = 11;
    public static final int PLAYLIST = 12;
    public static final int ADD_TO_LIBRARY = 13;
    public static final int COPY = 14;
    public static final int SYNC = 15;
    public static final int UPLOAD = 16;
    public static final int REMOVE_FROM_RECENT = 17;
    // notes and text
    public static final int EXPORT_NOTES = 20;
    public static final int REFLOW = 21;
    // destructive, last, in red
    public static final int RESET_PROGRESS = 30;
    public static final int ERASE_MARKS = 31;
    public static final int REMOVE_DOWNLOAD = 32;
    public static final int REMOVE_FROM_LIBRARY = 33;
    public static final int DELETE_FILE = 34;
    public static final int DELETE_SERVER = 35;
    public static final int CLEAR_AI = 36;

    /** What is known about the book; all false by default. */
    public static final class Flags {
        /** There is a file on this device (or a cached copy of a cloud book) to act on. */
        public boolean local;
        /** A WebDAV item: the tab offers Open (downloading first when it must). */
        public boolean webdavOpen;
        /** A WebDAV book downloaded to this device. */
        public boolean webdavRemoveDownload;
        /** A WebDAV book: it can be deleted on the server. */
        public boolean webdavDeleteServer;
        /** Opened from the Recent tab: the book can be taken out of that list (the file stays). */
        public boolean removeFromRecent;

        public boolean canStar;
        public boolean canSend;
        public boolean canOpenWith;
        public boolean showInfo;
        public boolean isTxt;
        public boolean canTag;
        public boolean isPlaylist;
        public boolean excluded;
        public boolean canCopy;
        public boolean syncOffered;
        public boolean cloudsEnabled;
        public boolean canExportNotes;
        public boolean isPdf;
        public boolean canDelete;
        /** The book has AI results stored on this device (summaries, key passages, skeleton...). */
        public boolean hasAiResults;
    }

    public final List<Integer> quick = new ArrayList<>();
    public final List<Integer> organise = new ArrayList<>();
    public final List<Integer> notes = new ArrayList<>();
    public final List<Integer> danger = new ArrayList<>();

    private BookSheetPlan() {
    }

    public static BookSheetPlan of(Flags f) {
        final BookSheetPlan p = new BookSheetPlan();
        add(p.quick, OPEN, f.webdavOpen);
        add(p.quick, FAVOURITE, f.local && f.canStar);
        add(p.quick, SHARE, f.local && f.canSend);
        add(p.quick, OPEN_WITH, f.canOpenWith);
        add(p.quick, INFO, f.local && f.showInfo);

        add(p.organise, EDIT, f.local && f.isTxt);
        add(p.organise, TAGS, f.local && f.canTag);
        add(p.organise, PLAYLIST, f.local && !f.isPlaylist);
        add(p.organise, ADD_TO_LIBRARY, f.local && f.excluded);
        add(p.organise, COPY, f.local && f.canCopy);
        add(p.organise, SYNC, f.local && f.syncOffered);
        add(p.organise, UPLOAD, f.local && f.cloudsEnabled);
        // only the list entry goes, so it is not with the destructive rows; offered for a file that has gone too
        add(p.organise, REMOVE_FROM_RECENT, f.removeFromRecent);

        add(p.notes, EXPORT_NOTES, f.local && f.canExportNotes);
        add(p.notes, REFLOW, f.local && f.isPdf);

        add(p.danger, RESET_PROGRESS, f.local);
        add(p.danger, ERASE_MARKS, f.local);
        // only where there is something to clear; it asks first, and goes for the server's copies too
        add(p.danger, CLEAR_AI, f.local && f.hasAiResults);
        add(p.danger, REMOVE_DOWNLOAD, f.local && f.webdavRemoveDownload);
        add(p.danger, REMOVE_FROM_LIBRARY, f.local && !f.excluded);
        // a downloaded WebDAV book is deleted from this device by Remove download (with Undo)
        add(p.danger, DELETE_FILE, f.local && f.canDelete && !f.webdavRemoveDownload);
        add(p.danger, DELETE_SERVER, f.webdavDeleteServer);
        return p;
    }

    /** Every action of the plan, in the order shown. */
    public List<Integer> all() {
        final List<Integer> all = new ArrayList<>(quick);
        all.addAll(organise);
        all.addAll(notes);
        all.addAll(danger);
        return all;
    }

    /** Remove download, Remove from library and Reset reading progress act at once with an Undo bar. */
    public static boolean undoable(int action) {
        return action == RESET_PROGRESS || action == REMOVE_DOWNLOAD || action == REMOVE_FROM_LIBRARY;
    }

    /** Delete file, Delete from server and Clear all AI results keep their confirm. */
    public static boolean confirms(int action) {
        return action == DELETE_FILE || action == DELETE_SERVER || action == CLEAR_AI;
    }

    private static void add(List<Integer> list, int action, boolean when) {
        if (when) {
            list.add(action);
        }
    }
}
