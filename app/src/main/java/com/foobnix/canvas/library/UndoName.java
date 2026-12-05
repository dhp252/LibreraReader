package com.foobnix.canvas.library;

/**
 * The name a downloaded book hides under while its removal can still be undone (library idea 11):
 * "Book.epub" becomes ".Book.epub.1733400000000.undo.tmp" in the same folder. It starts with a dot
 * and ends in ".tmp", so neither the WebDAV sync (FolderSync.accept) nor the library scan takes it
 * for a book; on Undo it gets its own name back, when the bar goes it is deleted.
 * <p>
 * Pure (no Android types), so it is tested on the JVM.
 */
public final class UndoName {

    public static final String SUFFIX = ".undo.tmp";

    /** A hidden copy older than this is left over from an app that was closed during the bar. */
    public static final long STALE_MS = 10 * 60 * 1000L;

    private UndoName() {
    }

    /** The hidden name of {@code name}, made unique by {@code stamp} (the time it was hidden). */
    public static String hide(String name, long stamp) {
        return "." + name + "." + stamp + SUFFIX;
    }

    /** The name a hidden copy had before, null when {@code hidden} is not one. */
    public static String original(String hidden) {
        if (!isHidden(hidden)) {
            return null;
        }
        final String inner = hidden.substring(1, hidden.length() - SUFFIX.length());
        final int dot = inner.lastIndexOf('.');
        if (dot <= 0) {
            return null;
        }
        return inner.substring(0, dot);
    }

    /** When a hidden copy was hidden, -1 when {@code hidden} is not one. */
    public static long stamp(String hidden) {
        if (!isHidden(hidden)) {
            return -1;
        }
        final String inner = hidden.substring(1, hidden.length() - SUFFIX.length());
        final int dot = inner.lastIndexOf('.');
        if (dot <= 0) {
            return -1;
        }
        try {
            return Long.parseLong(inner.substring(dot + 1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static boolean isHidden(String name) {
        return name != null && name.startsWith(".") && name.endsWith(SUFFIX)
                && name.length() > 1 + SUFFIX.length();
    }

    /** A hidden copy that no bar is waiting on any more: safe to delete. */
    public static boolean isStale(String name, long now) {
        final long stamp = stamp(name);
        return stamp > 0 && now - stamp > STALE_MS;
    }

    /**
     * Deletes the hidden copies in {@code folder} that an app closed during an earlier bar left
     * behind (not the ones a bar may still be waiting on).
     *
     * @return how many were deleted
     */
    public static int sweep(java.io.File folder, long now) {
        final java.io.File[] files = folder == null ? null : folder.listFiles();
        int gone = 0;
        if (files != null) {
            for (java.io.File f : files) {
                if (f.isFile() && isStale(f.getName(), now) && f.delete()) {
                    gone++;
                }
            }
        }
        return gone;
    }
}
