package com.foobnix.model;

import java.io.File;
import java.util.List;

/**
 * Pure rules of the app's folders on the device (no Android types, tested on the JVM):
 * the rename of the default folders from "Librera" to "Yggdrasil" and the path rewriting that
 * goes with it, the choice of a profile on a first run, the device-only paths no sync carries,
 * and the names of cover thumbnails.
 * <p>
 * The folders: the root ({@code <storage>/Yggdrasil}, before {@code <storage>/Librera}) holds
 * {@code profile.<name>/}, {@code Books/}, {@code Fonts/}, {@code thumbnails/}; the downloads
 * folder ({@code Download/Yggdrasil}, before {@code Download/Librera}) holds Cache, TTS, Backup,
 * the books downloaded from catalogues and the {@code Librera.Cloud-*} folders (those keep their
 * names: Dropbox and Google Drive sync use them).
 */
public final class StoragePaths {

    /** The default folder name before the rebrand. */
    public static final String OLD_NAME = "Librera";
    /** The default folder name, for root and downloads. */
    public static final String NEW_NAME = "Yggdrasil";
    /** In a profile folder: files of this device only (secrets), never synced or zipped. */
    public static final String LOCAL_FOLDER = ".local";
    /** In the root, beside the profiles: one cover thumbnail per book, never synced. */
    public static final String THUMBNAILS = "thumbnails";

    /** What to do with an old default folder. */
    public enum Move {
        /** The old folder is there and the new one is not: rename it, then rewrite the paths. */
        RENAME,
        /** No old folder: nothing to move, the saved paths are rewritten to the new folder. */
        REWRITE_ONLY,
        /** Both are there: keep using the old one, nothing is rewritten (never merge or copy). */
        KEEP_OLD
    }

    private StoragePaths() {
    }

    public static Move decide(boolean oldExists, boolean newExists) {
        if (!oldExists) {
            return Move.REWRITE_ONLY;
        }
        return newExists ? Move.KEEP_OLD : Move.RENAME;
    }

    /**
     * The path moved from {@code oldRoot} to {@code newRoot}, when it is that folder or below it;
     * any other path (one the user chose elsewhere, "/x/LibreraBooks") as it is.
     */
    public static String rewrite(String path, String oldRoot, String newRoot) {
        if (path == null || oldRoot == null || newRoot == null || oldRoot.isEmpty()) {
            return path;
        }
        if (path.equals(oldRoot)) {
            return newRoot;
        }
        if (path.startsWith(oldRoot + "/")) {
            return newRoot + path.substring(oldRoot.length());
        }
        return path;
    }

    /**
     * Every path inside a text (a settings or list JSON file) that is {@code oldRoot} or below it,
     * moved to {@code newRoot}. A path only starting like it ("/x/Librera2", "/x/Librera.txt")
     * stays. JSON may write "/" as "\/": both spellings are found.
     */
    public static String rewriteText(String text, String oldRoot, String newRoot) {
        if (text == null || oldRoot == null || newRoot == null || oldRoot.isEmpty()) {
            return text;
        }
        String out = replaceBounded(text, oldRoot, newRoot);
        final String oldEscaped = oldRoot.replace("/", "\\/");
        if (!oldEscaped.equals(oldRoot)) {
            out = replaceBounded(out, oldEscaped, newRoot.replace("/", "\\/"));
        }
        return out;
    }

    private static String replaceBounded(String text, String from, String to) {
        final StringBuilder out = new StringBuilder(text.length());
        int start = 0;
        while (true) {
            final int at = text.indexOf(from, start);
            if (at < 0) {
                out.append(text, start, text.length());
                return out.toString();
            }
            final int end = at + from.length();
            if (isBoundary(text, end)) {
                out.append(text, start, at).append(to);
            } else {
                out.append(text, start, end);
            }
            start = end;
        }
    }

    /** The end of a folder name: the text ends, or a separator, quote or line follows. */
    private static boolean isBoundary(String text, int index) {
        if (index >= text.length()) {
            return true;
        }
        final char c = text.charAt(index);
        return c == '/' || c == '\\' || c == '"' || c == '\'' || c == '\n' || c == '\r' || c == ','
                || c == ']' || c == '}' || c == ' ' || c == '\t';
    }

    /** A profile found on the device, for {@link #pick}. */
    public static final class Found {
        public final String root;
        public final String name;
        /** When this device used it last: its device-only files' time, 0 when never. */
        public final long lastUsed;
        /** How much of the reader's own data it holds ({@link #userData}). */
        public final int data;

        public Found(String root, String name, long lastUsed, int data) {
            this.root = root;
            this.name = name;
            this.lastUsed = lastUsed;
            this.data = data;
        }
    }

    /**
     * The profile to open on a first run, among the profiles of every default root (listed new
     * root first): a profile that holds data beats an empty one, so a reinstall never opens a
     * fresh empty profile while the AI results, progress and bookmarks sit in another; then the
     * one this device used last, then the one with more data, then the first root, then the first by name. Null when
     * there is none.
     */
    public static Found pick(List<Found> found) {
        Found best = null;
        for (Found f : found) {
            if (f == null || f.name == null || f.name.isEmpty()) {
                continue;
            }
            if (best == null || better(f, best)) {
                best = f;
            }
        }
        return best;
    }

    private static boolean better(Found a, Found b) {
        if ((a.data > 0) != (b.data > 0)) {
            return a.data > 0;
        }
        if (a.lastUsed != b.lastUsed) {
            return a.lastUsed > b.lastUsed;
        }
        if (a.data != b.data) {
            return a.data > b.data;
        }
        // the earlier root keeps its place; in one root, the first by name
        final boolean sameRoot = a.root == null ? b.root == null : a.root.equals(b.root);
        return sameRoot && a.name.compareToIgnoreCase(b.name) < 0;
    }

    /**
     * The profile to offer in place of the one in use, once a sync brought other profiles to the
     * device: the one that holds the most data, when that is more than the profile in use holds.
     * A new device starts in an empty default profile ("Yggdrasil") while the reader's AI results,
     * positions and bookmarks arrive in the profile the other devices use ("Librera"); when this
     * device last used a profile says nothing then (it only ever used the one it started in), so
     * unlike {@link #pick} only the data counts. Null when the profile in use holds as much as
     * any other, or there is no other.
     *
     * @param found   the profiles of the root in use
     * @param current the name of the profile in use
     */
    public static Found fuller(List<Found> found, String current) {
        int own = 0;
        Found best = null;
        for (Found f : found) {
            if (f == null || f.name == null || f.name.isEmpty()) {
                continue;
            }
            if (f.name.equals(current)) {
                own = f.data;
            } else if (best == null || f.data > best.data
                    || (f.data == best.data && f.name.compareToIgnoreCase(best.name) < 0)) {
                best = f;
            }
        }
        return best != null && best.data > own ? best : null;
    }

    /**
     * The profile to offer in place of the one in use ({@link #fuller}), unless the reader chose
     * the profile in use themself (made it, or switched to it, in Preferences &gt; Profile: an
     * emptier profile picked on purpose is not a mistake to offer a way out of) or already said
     * no to that one. Null for no offer.
     *
     * @param chosen   the profile the reader last chose themself, "" when the app picked it
     * @param declined the profile the reader was offered before and kept away from, "" for none
     */
    public static Found offer(List<Found> found, String current, String chosen, String declined) {
        if (current == null || current.isEmpty() || current.equals(chosen)) {
            return null;
        }
        final Found fuller = fuller(found, current);
        return fuller == null || fuller.name.equals(declined) ? null : fuller;
    }

    /**
     * The folders of a profile that hold the AI and assisted-reading results (F-004, F-009, F-013,
     * F-015); "assist", "study" and "map" are where a profile not opened since 2026-12-07 still
     * keeps the last three kinds.
     */
    static final String[] DATA_FOLDERS = {"ai", "ai/assist", "ai/study", "ai/map", "assist", "study", "map"};
    /** The files of a profile that hold the reading state. */
    static final String[] DATA_FILES = {"app-Progress.json", "app-Bookmarks.json", "app-Recent.json"};
    /** A JSON file this small holds nothing ("{}", "[ ]", "{\n}"); one real entry is longer. */
    static final int EMPTY_BYTES = 8;

    /**
     * How much of the reader's own data a profile folder holds: one per file of AI or assisted
     * reading results, one per non-empty progress, bookmarks or recent list. 0 for a profile that
     * was only created (settings and empty lists alone).
     */
    public static int userData(File profile) {
        int count = 0;
        for (String name : DATA_FOLDERS) {
            final File[] files = new File(profile, name).listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile() && f.getName().endsWith(".json") && f.length() > EMPTY_BYTES) {
                        count++;
                    }
                }
            }
        }
        for (String name : DATA_FILES) {
            final File f = new File(profile, name);
            if (f.isFile() && f.length() > EMPTY_BYTES) {
                count++;
            }
        }
        return count;
    }

    /**
     * True for a path, relative to the root ("/profile.A/.local/secrets.json" or without the
     * leading "/"), that stays on this device: the profile's {@link #LOCAL_FOLDER} and the root's
     * {@link #THUMBNAILS}. No sync uploads or downloads it, no backup zips it.
     */
    public static boolean isDeviceOnly(String relativePath) {
        if (relativePath == null) {
            return false;
        }
        String p = relativePath.replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        if (p.equals(THUMBNAILS) || p.startsWith(THUMBNAILS + "/")) {
            return true;
        }
        return p.equals(LOCAL_FOLDER) || p.startsWith(LOCAL_FOLDER + "/")
                || p.contains("/" + LOCAL_FOLDER + "/") || p.endsWith("/" + LOCAL_FOLDER);
    }

    /**
     * The file name of a book's thumbnail: the book's file name ("b.pdf" or a path to it) and
     * ".jpg", as the server's covers are named, so a book on the server and its downloaded copy
     * share one. Names too long for a file system are cut and told apart by a hash. Null for none.
     */
    public static String thumbnailName(String bookKey) {
        if (bookKey == null) {
            return null;
        }
        String name = bookKey.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return null;
        }
        name = name.replace(':', '_').replace('*', '_').replace('?', '_').replace('"', '_')
                .replace('<', '_').replace('>', '_').replace('|', '_');
        if (name.startsWith(".")) {
            // a hidden file would be skipped by file managers and listings
            name = "_" + name.substring(1);
        }
        if (name.length() > 180) {
            name = name.substring(0, 160) + "-" + Integer.toHexString(bookKey.hashCode());
        }
        return name + ".jpg";
    }
}
