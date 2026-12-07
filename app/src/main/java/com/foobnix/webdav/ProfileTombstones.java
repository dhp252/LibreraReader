package com.foobnix.webdav;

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
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The profiles the reader deleted, kept on the server so that a deleted profile stays deleted
 * (DHP 2026-12-07: "profile.Demo keeps coming back after delete on cloud").
 * <p>
 * Every device mirrors every {@code profile.*} folder. A folder that vanishes from the server
 * looks like an accident to the guard against mass deletion, so the next device uploads its copy
 * again; a folder deleted on one device alone comes back from the server. Neither side could
 * tell a deletion from a loss. The list here says it: {@code .deleted-profiles.json} in the
 * server's root, {@code {"profile.Demo": <when>}}. A device that finds a profile on it deletes
 * its own copy and the server's, and no longer syncs it.
 * <p>
 * Two things take a profile off the list again: the reader makes a profile of that name, or a
 * device still uses it (the profile in use is never deleted from under the reader).
 * <p>
 * Pure (no Android types), so it is tested on the JVM. {@link WebDav} holds what waits for the
 * server ({@code profileDeleted}, {@code profileCreated}) and calls {@link #settle}.
 */
public final class ProfileTombstones {

    /** In the server's root; hidden, so no folder sync takes it for a file of its own. */
    public static final String FILE = ".deleted-profiles.json";

    static final String PREFIX = "profile.";

    private ProfileTombstones() {
    }

    /** What the device and the server do for {@link #settle}, beyond reading and writing the list. */
    public interface Folders {
        /** The server has a folder of this name ("profile.Demo") in its root. */
        boolean onServer(String folder);

        void deleteOnServer(String folder) throws IOException;

        /** Deletes the folder here with its sync state. @return there was one */
        boolean deleteHere(String folder);
    }

    /** What one {@link #settle} did. */
    public static final class Result {
        /** The deleted profiles, as folder names: not to be synced. */
        public final Set<String> deleted = new TreeSet<>();
        public int deletedLocal;
        public int deletedRemote;
    }

    /**
     * Brings the server's list up to date with what this device did since, then makes this
     * device and the server match the list.
     *
     * @param known   the list file as the server's root listing showed it, null when there is none
     * @param temp    a scratch file
     * @param deleted profiles deleted here since the last call, as folder names
     * @param revived profiles made here since the last call
     * @param current the profile in use, as a folder name: never deleted, and taken off the list
     */
    public static Result settle(FolderSync.Remote remote, WebDavClient.Entry known, File temp,
                                Collection<String> deleted, Collection<String> revived, String current,
                                long now, Folders folders) throws IOException {
        Map<String, Long> list;
        for (int attempt = 0; ; attempt++) {
            final Map<String, Long> server = known == null ? new TreeMap<>() : read(remote, temp);
            list = merge(server, deleted, revived, current, now);
            if (list.equals(server)) {
                break;
            }
            try {
                write(temp, toJson(list));
                FolderSync.sendIfUnchanged(remote, temp, FILE, known);
                break;
            } catch (FolderSync.ServerCopyChanged e) {
                // another device wrote the list in between: once more, with its copy
                if (attempt >= 2) {
                    throw e;
                }
                known = e.now;
            } finally {
                temp.delete();
            }
        }
        final Result result = new Result();
        result.deleted.addAll(list.keySet());
        for (String folder : list.keySet()) {
            if (folders.deleteHere(folder)) {
                result.deletedLocal++;
            }
            if (folders.onServer(folder)) {
                // a device on an older version, or one that had not seen the list, sent it again
                folders.deleteOnServer(folder);
                result.deletedRemote++;
            }
        }
        return result;
    }

    private static Map<String, Long> read(FolderSync.Remote remote, File temp) throws IOException {
        try {
            remote.download(FILE, temp);
            return parse(readText(temp));
        } finally {
            temp.delete();
        }
    }

    /**
     * The server's list after this device's news: what it deleted is added (the first deletion's
     * time stays), what it made again or still uses is taken off.
     */
    static Map<String, Long> merge(Map<String, Long> server, Collection<String> deleted, Collection<String> revived,
                                   String current, long now) {
        final Map<String, Long> out = new TreeMap<>(server);
        if (deleted != null) {
            for (String folder : deleted) {
                if (isProfileFolder(folder) && !out.containsKey(folder)) {
                    out.put(folder, now);
                }
            }
        }
        if (revived != null) {
            for (String folder : revived) {
                out.remove(folder);
            }
        }
        if (current != null) {
            out.remove(current);
        }
        return out;
    }

    /** The list from its file; an empty or damaged file is an empty list, a bad entry is skipped. */
    static Map<String, Long> parse(String json) {
        final Map<String, Long> out = new TreeMap<>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        try {
            final JSONObject o = new JSONObject(json);
            for (Iterator<String> keys = o.keys(); keys.hasNext(); ) {
                final String folder = keys.next();
                if (isProfileFolder(folder)) {
                    out.put(folder, o.optLong(folder, 0));
                }
            }
        } catch (JSONException e) {
            // damaged: nothing is deleted on its word
            out.clear();
        }
        return out;
    }

    static String toJson(Map<String, Long> list) {
        final JSONObject o = new JSONObject();
        try {
            for (Map.Entry<String, Long> e : list.entrySet()) {
                o.put(e.getKey(), e.getValue().longValue());
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o.toString();
    }

    /** "profile.Demo": a folder in the root and nothing else, whatever the list file says. */
    static boolean isProfileFolder(String name) {
        return name != null && name.startsWith(PREFIX) && name.length() > PREFIX.length()
                && name.indexOf('/') < 0 && name.indexOf('\\') < 0 && !name.contains("..");
    }

    private static String readText(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void write(File file, String text) throws IOException {
        final File parent = file.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
