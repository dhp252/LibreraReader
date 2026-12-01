package com.foobnix.model;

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

    /**
     * The profile to open on a first run, among the profiles found in a root: the one this device
     * used last ({@code lastUsed}: the time of its device-only files, 0 when none); on a tie the
     * first by name. Null when there is none.
     */
    public static String pickProfile(List<String> names, List<Long> lastUsed) {
        String best = null;
        long bestTime = Long.MIN_VALUE;
        for (int i = 0; i < names.size(); i++) {
            final String name = names.get(i);
            if (name == null || name.isEmpty()) {
                continue;
            }
            final long time = lastUsed != null && i < lastUsed.size() && lastUsed.get(i) != null ? lastUsed.get(i) : 0;
            if (best == null || time > bestTime || (time == bestTime && name.compareToIgnoreCase(best) < 0)) {
                best = name;
                bestTime = time;
            }
        }
        return best;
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
