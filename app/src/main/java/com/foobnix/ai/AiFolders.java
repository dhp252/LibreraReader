package com.foobnix.ai;

import com.foobnix.assist.AssistStore;
import com.foobnix.bookmap.MapStore;
import com.foobnix.study.StudyStore;
import com.foobnix.webdav.FolderSync;
import com.foobnix.webdav.ProfileMerge;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * One folder for every AI result of a profile (DHP 2026-12-07: "all AI results in AI, not many
 * folders like now"): {@code ai/<book>.json} stays, and what the profile kept beside it in
 * {@code assist/}, {@code study/} and {@code map/} lives in {@code ai/assist/}, {@code ai/study/}
 * and {@code ai/map/}.
 * <p>
 * {@link #migrate} moves what the old folders hold and is safe to run any number of times: when
 * the profile opens, and before and after each full sync, because a device on an older version,
 * or an outside agent with the older skill, may still put a file into an old folder. Such a file
 * is merged item by item into the new one ({@link ProfileMerge}, the newer item winning), never
 * dropped. The sync then deletes the old copies on the server ({@link FolderSync#withRetired}).
 */
public final class AiFolders {

    /** {old folder, new folder}, both relative to the profile folder. */
    public static final String[][] MOVED = {
            {"assist", AssistStore.FOLDER},
            {"study", StudyStore.FOLDER},
            {"map", MapStore.FOLDER},
    };

    private AiFolders() {
    }

    /** The old folders as path prefixes ({@code "assist/"}), for the sync. */
    public static String[] retired() {
        final String[] out = new String[MOVED.length];
        for (int i = 0; i < MOVED.length; i++) {
            out[i] = MOVED[i][0] + "/";
        }
        return out;
    }

    /** The old folder names, for the server's empty folders. */
    public static String[] oldFolders() {
        final String[] out = new String[MOVED.length];
        for (int i = 0; i < MOVED.length; i++) {
            out[i] = MOVED[i][0];
        }
        return out;
    }

    /**
     * Moves every file of the old folders to its new place and removes the old folders left empty.
     * One file that cannot be moved stays where it is and does not stop the others.
     *
     * @return the files moved, as paths relative to the profile in the old layout
     */
    public static List<String> migrate(File profile) {
        final List<String> moved = new ArrayList<>();
        if (profile == null) {
            return moved;
        }
        synchronized (FolderSync.LOCAL_FILES) {
            for (String[] pair : MOVED) {
                final File from = new File(profile, pair[0]);
                final File[] files = from.listFiles();
                if (files == null) {
                    continue;
                }
                final File to = new File(profile, pair[1]);
                for (File file : files) {
                    final String name = file.getName();
                    if (!file.isFile()) {
                        continue;
                    }
                    if (!FolderSync.acceptsName(name)) {
                        // a half-written temporary file of the old version: nothing reads it
                        file.delete();
                        continue;
                    }
                    try {
                        move(file, new File(to, name), pair[1] + "/" + name);
                        moved.add(pair[0] + "/" + name);
                    } catch (Exception e) {
                        // kept in the old folder: the next run tries again
                    }
                }
                // only when empty
                from.delete();
            }
        }
        return moved;
    }

    private static void move(File file, File target, String targetPath) throws IOException {
        final File folder = target.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("cannot create " + folder);
        }
        if (!target.exists()) {
            if (!file.renameTo(target)) {
                // copied beside its place and put there whole: a copy that stops halfway must not
                // stand as the file (the next run would take the cut-off copy for the newer one
                // and delete the old)
                copyWhole(file, target);
                delete(file);
            }
            return;
        }
        // both layouts hold the book: another device or an older version wrote the old one since
        String merged = null;
        final String mine = read(target);
        try {
            merged = ProfileMerge.merge(targetPath, null, mine, read(file));
        } catch (Exception e) {
            // one of the two is damaged: the newer file stands, below
        }
        if (merged == null) {
            if (file.lastModified() > target.lastModified()) {
                copyWhole(file, target);
            }
        } else if (!sameJson(merged, mine)) {
            final File temp = new File(folder, target.getName() + ".tmp");
            write(temp, merged);
            FolderSync.replace(temp, target);
        }
        delete(file);
    }

    /** Whether the merge changed nothing: the file is then left alone, so it is not sent again. */
    static boolean sameJson(String a, String b) {
        try {
            return same(new JSONObject(a), new JSONObject(b));
        } catch (Exception e) {
            return a.equals(b);
        }
    }

    /** Android's org.json has no deep comparison; the order of an object's keys does not count. */
    private static boolean same(Object a, Object b) throws JSONException {
        if (a instanceof JSONObject && b instanceof JSONObject) {
            final JSONObject x = (JSONObject) a;
            final JSONObject y = (JSONObject) b;
            if (x.length() != y.length()) {
                return false;
            }
            for (Iterator<String> keys = x.keys(); keys.hasNext(); ) {
                final String key = keys.next();
                if (!y.has(key) || !same(x.get(key), y.get(key))) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof JSONArray && b instanceof JSONArray) {
            final JSONArray x = (JSONArray) a;
            final JSONArray y = (JSONArray) b;
            if (x.length() != y.length()) {
                return false;
            }
            for (int i = 0; i < x.length(); i++) {
                if (!same(x.get(i), y.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return String.valueOf(a).equals(String.valueOf(b));
    }

    private static void delete(File file) throws IOException {
        if (!file.delete() && file.exists()) {
            throw new IOException("cannot delete " + file);
        }
    }

    /** Copies {@code from} to a temporary file beside {@code target}, then puts it in its place in one step. */
    private static void copyWhole(File from, File target) throws IOException {
        final File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            copy(from, temp);
            FolderSync.replace(temp, target);
        } catch (IOException e) {
            temp.delete();
            throw e;
        }
    }

    private static void copy(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            final byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
        }
        to.setLastModified(from.lastModified());
    }

    private static String read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void write(File file, String text) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
