package com.foobnix.ai;

import com.foobnix.webdav.FolderSync;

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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The AI results the reader cleared, so that a clear stays a clear on every device (DHP
 * 2026-12-14: "do not sync back from other device"). Before this, a device that still had a
 * cleared book's files, or wrote to them while away, put them back on the server, and a clear of
 * many books looked to the other devices' guard against mass deletion like a server that lost its
 * files, so they uploaded everything again.
 * <p>
 * {@link #FILE} in the profile folder, synced like the other profile files and merged by key, the
 * later time winning: {@code {"<book file name>": {"t": <when>}, "*": {"t": <when>}}}. A book's
 * key is its AI file's name ({@link AiStore#fileName}); {@link #ALL} is every book and the
 * library-wide assist file. It says: every AI result of that book written before that time is
 * gone. What was written after it is new and stays: a result made again after a clear syncs
 * like any other.
 * <p>
 * The sync asks it for every file ({@link #forFolder}, {@link FolderSync#withCleared}): a copy
 * here or on the server written before the clear is deleted wherever it is, whatever the guard
 * against mass deletion would say, and a file that holds newer results too loses the older ones
 * ({@link #keep}: items by their {@code t}, a book's summaries and key passages by their
 * {@code time}). {@link AiStore#load} reads a book's AI file the same way, so no new result is
 * written on top of cleared ones. It needs no list of what was deleted, so a device that never saw the
 * clear, one on an older version that uploads its old copy, or a copy in an old folder, all end
 * the same way at the next sync of a device on this version.
 * <p>
 * Times: the clearing device's clock against the writers' (an AI file's {@code updated}, an
 * item's {@code t}) and the server's (a file's modified time). A device whose clock runs minutes
 * behind may lose a result it made within those minutes after a clear.
 * <p>
 * Pure but for reading and writing the file; tested on the JVM.
 */
public final class AiClears {

    /** In the profile folder, beside the app's lists (not under {@code ai/}: nothing takes it for a book). */
    public static final String FILE = "ai-cleared.json";
    /** The key of a clear of every book. */
    public static final String ALL = "*";
    static final String T = "t";

    /** Library-wide items that are the reader's settings, not AI results: never cleared. */
    static final Set<String> SETTINGS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "lens:profile", "xray:style")));

    /**
     * The folders under the profile that hold one file per book of AI results, now and before
     * 2026-12-07; {@code ai/} itself last, after the folders in it.
     */
    private static final String[] BOOK_FOLDERS = {
            "ai/assist/", "ai/study/", "ai/map/", "assist/", "study/", "map/", AiStore.FOLDER + "/"};

    private AiClears() {
    }

    /** The clears, by key; an empty, damaged or missing file is no clear at all. */
    public static Map<String, Long> parse(String json) {
        final Map<String, Long> out = new TreeMap<>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        try {
            final JSONObject o = new JSONObject(json);
            for (Iterator<String> keys = o.keys(); keys.hasNext(); ) {
                final String key = keys.next();
                final JSONObject entry = o.optJSONObject(key);
                final long t = entry == null ? 0 : entry.optLong(T, 0);
                if (t > 0 && !key.isEmpty()) {
                    out.put(key, t);
                }
            }
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    /** The file with one more clear; an older time for the key never replaces a later one. */
    public static String add(String json, String key, long t) {
        JSONObject o;
        try {
            o = json == null || json.trim().isEmpty() ? new JSONObject() : new JSONObject(json);
        } catch (JSONException e) {
            // damaged: rebuilt from what can still be read
            o = new JSONObject();
            for (Map.Entry<String, Long> e2 : parse(json).entrySet()) {
                put(o, e2.getKey(), e2.getValue());
            }
        }
        final JSONObject old = o.optJSONObject(key);
        if (old == null || old.optLong(T, 0) < t) {
            put(o, key, t);
        }
        return o.toString();
    }

    private static void put(JSONObject o, String key, long t) {
        try {
            o.put(key, new JSONObject().put(T, t));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The key of the book whose AI results a profile file (relative path) holds, its file name:
     * {@code ai/<name>}, {@code ai/assist|study|map/<name>}, the old {@code assist|study|map/<name>},
     * and the per-device {@code device.<model>/ai/<name>} of older versions. Null for any other
     * file (marks, the app's lists, this list itself).
     */
    public static String keyOf(String path) {
        if (path == null) {
            return null;
        }
        String p = path.replace('\\', '/');
        if (p.startsWith(com.foobnix.model.AppProfile.DEVICE_PREFIX)) {
            final int slash = p.indexOf('/');
            if (slash < 0 || !p.startsWith(AiStore.FOLDER + "/", slash + 1)) {
                return null;
            }
            p = p.substring(slash + 1);
        }
        for (String folder : BOOK_FOLDERS) {
            if (p.startsWith(folder)) {
                final String name = p.substring(folder.length());
                return name.endsWith(".json") && name.indexOf('/') < 0 && name.length() > ".json".length() ? name : null;
            }
        }
        return null;
    }

    /** Whether the file is a book's main AI file ({@link AiStore}: one {@code updated} for all of it). */
    static boolean isAiFile(String path) {
        String p = path.replace('\\', '/');
        if (p.startsWith(com.foobnix.model.AppProfile.DEVICE_PREFIX)) {
            p = p.substring(p.indexOf('/') + 1);
        }
        return p.startsWith(AiStore.FOLDER + "/") && p.indexOf('/', AiStore.FOLDER.length() + 1) < 0;
    }

    /** When the AI results in the file were last cleared, 0 for never (or not a file of AI results). */
    public static long clearedAt(Map<String, Long> clears, String path) {
        if (clears == null || clears.isEmpty()) {
            return 0;
        }
        final String key = keyOf(path);
        if (key == null) {
            return 0;
        }
        final Long all = clears.get(ALL);
        // the library-wide file ("@library.json") is no book's: only a clear of everything reaches it
        final Long book = key.startsWith("@") ? null : clears.get(key);
        return Math.max(all == null ? 0 : all, book == null ? 0 : book);
    }

    /**
     * What of a file of AI results is left after a clear at {@code clearedAt}: null when nothing
     * written since is in it (the file goes), else the file without what is older (the same
     * string when nothing is). A book's AI file is one piece, as new as its {@code updated}; the
     * other files are {@code {key: item}}, each item as new as its {@code t} (an item without one
     * is old). Text that is not a JSON object is left as it is: a copy half written is no reason
     * to delete anything.
     */
    public static String keep(String path, String text, long clearedAt) {
        if (clearedAt <= 0 || text == null) {
            return text;
        }
        final JSONObject o;
        try {
            o = new JSONObject(text);
        } catch (JSONException e) {
            return text;
        }
        if (isAiFile(path)) {
            return keepAiFile(o, text, clearedAt);
        }
        final boolean library = keyOf(path).startsWith("@");
        final JSONObject out = new JSONObject();
        boolean dropped = false;
        for (Iterator<String> keys = o.keys(); keys.hasNext(); ) {
            final String key = keys.next();
            final Object value = o.opt(key);
            final boolean recent = value instanceof JSONObject && ((JSONObject) value).optLong(T, 0) >= clearedAt;
            if (recent || (library && SETTINGS.contains(key))) {
                try {
                    out.put(key, value);
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
            } else {
                dropped = true;
            }
        }
        if (out.length() == 0) {
            return null;
        }
        return dropped ? out.toString() : text;
    }

    /**
     * Whether a copy written before a clear is old as a whole: not the library-wide file, whose
     * settings ({@link #SETTINGS}) outlive a clear however old they are.
     */
    public static boolean goneByTime(String path) {
        final String key = keyOf(path);
        return key == null || !key.startsWith("@");
    }

    /**
     * A book's AI file ({@link AiStore}): gone when it was last written before the clear; else
     * without the summaries and key passage chapters made before it (each has its {@code time}):
     * a device that had not heard of the clear and added a result rewrote the old ones with a new
     * {@code updated}. Gone when nothing at all is left.
     */
    private static String keepAiFile(JSONObject o, String text, long clearedAt) {
        if (o.optLong("updated", 0) < clearedAt) {
            return null;
        }
        boolean dropped = false;
        // anything beside the results (the reading goal, the chapters known or left out) was
        // written after the clear too: it stays, and with it the file
        boolean left = false;
        for (java.util.Iterator<String> keys = o.keys(); keys.hasNext(); ) {
            final String key = keys.next();
            if (!"version".equals(key) && !"updated".equals(key) && !"summaries".equals(key) && !"highlights".equals(key)) {
                left = true;
                break;
            }
        }
        for (String list : new String[]{"summaries", "highlights"}) {
            final org.json.JSONArray entries = o.optJSONArray(list);
            if (entries == null) {
                continue;
            }
            final org.json.JSONArray kept = new org.json.JSONArray();
            for (int i = 0; i < entries.length(); i++) {
                final JSONObject entry = entries.optJSONObject(i);
                if (entry != null && entry.optLong("time", 0) >= clearedAt) {
                    kept.put(entry);
                } else {
                    dropped = true;
                }
            }
            left |= kept.length() > 0;
            try {
                o.put(list, kept);
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }
        if (!left) {
            return null;
        }
        return dropped ? o.toString() : text;
    }

    /** What the sync asks of the clears in a profile folder ({@link FolderSync#withCleared}). */
    public static FolderSync.Cleared forFolder(File profile) {
        final Map<String, Long> clears = read(profile);
        if (clears.isEmpty()) {
            return null;
        }
        return new FolderSync.Cleared() {
            @Override
            public long clearedAt(String relativePath) {
                return AiClears.clearedAt(clears, relativePath);
            }

            @Override
            public String keep(String relativePath, String text, long clearedAt) {
                return AiClears.keep(relativePath, text, clearedAt);
            }

            @Override
            public boolean goneByTime(String relativePath) {
                return AiClears.goneByTime(relativePath);
            }

            @Override
            public String signature() {
                return clears.toString();
            }
        };
    }

    // ---- the file ------------------------------------------------------------------------------

    private static File cachedFile;
    private static long cachedModified = -1;
    private static long cachedSize = -1;
    private static Map<String, Long> cached = Collections.emptyMap();

    /** The clears of a profile folder (read again only when the file changed). */
    public static Map<String, Long> read(File profile) {
        if (profile == null) {
            return Collections.emptyMap();
        }
        final File file = new File(profile, FILE);
        synchronized (AiClears.class) {
            long modified = file.lastModified();
            final long size = file.length();
            if (file.equals(cachedFile) && modified == cachedModified && size == cachedSize) {
                return cached;
            }
            Map<String, Long> clears;
            try {
                clears = file.isFile() ? Collections.unmodifiableMap(parse(readText(file))) : Collections.<String, Long>emptyMap();
            } catch (IOException e) {
                com.foobnix.android.utils.LOG.d("AiClears", "unreadable", file, e.getMessage());
                clears = Collections.emptyMap();
                // read again next time
                modified = -1;
            }
            cachedFile = file;
            cachedModified = modified;
            cachedSize = size;
            cached = clears;
            return clears;
        }
    }

    /** When the AI results in a profile file were last cleared, from the profile's list; 0 for never. */
    public static long clearedAt(File profile, String relativePath) {
        return clearedAt(read(profile), relativePath);
    }

    /** Notes a clear of {@code key} (a book's file name, or {@link #ALL}) at {@code t} in the profile's list. */
    public static void note(File profile, String key, long t) throws IOException {
        synchronized (FolderSync.LOCAL_FILES) {
            final File file = new File(profile, FILE);
            final String text = file.isFile() ? readText(file) : "";
            final File temp = new File(profile, FILE + ".tmp");
            profile.mkdirs();
            try (OutputStream out = new FileOutputStream(temp)) {
                out.write(add(text, key, t).getBytes(StandardCharsets.UTF_8));
            }
            FolderSync.replace(temp, file);
        }
    }

    private static String readText(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
