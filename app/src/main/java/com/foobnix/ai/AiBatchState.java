package com.foobnix.ai;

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
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The batch a long AI task sent (its id, the requests in it, how often the task waited for it),
 * kept on this device only ({@code files/ai-work/batch/<task key>.json}, like {@link AiParts}): a
 * task that runs again, also after the app was killed, picks the same batch up instead of paying
 * again. Also holds the task, so opening the app can look at a batch that is due.
 */
public final class AiBatchState {

    private final File file;
    public String batchId;
    public final Set<String> ids = new LinkedHashSet<>();
    /** Runs of the task that ended waiting for the batch (they do not count as failures). */
    public int waits;
    /** When the batch was last asked about (ms). */
    public long polled;
    /** The batch could not be used (refused, unknown, gone): the task asks normally. */
    public boolean failed;
    /** The task ({@link AiTask#toMap}), to run it again when the batch is due. */
    public final Map<String, Object> task = new HashMap<>();

    private AiBatchState(File file) {
        this.file = file;
    }

    public static File folder(File aiWork) {
        return new File(aiWork, "batch");
    }

    public static File file(File folder, String taskKey) {
        String name = taskKey.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() > 100) {
            name = name.substring(0, 80) + "-" + Integer.toHexString(taskKey.hashCode());
        }
        return new File(folder, name + ".json");
    }

    /** What is kept in {@code file}, or an empty state (also for a damaged file). */
    public static AiBatchState load(File file) {
        final AiBatchState s = new AiBatchState(file);
        if (!file.isFile()) {
            return s;
        }
        try {
            final JSONObject o = new JSONObject(read(file));
            s.batchId = o.isNull("batch") ? null : o.optString("batch", null);
            if (s.batchId != null && s.batchId.isEmpty()) {
                s.batchId = null;
            }
            final JSONArray a = o.optJSONArray("ids");
            for (int i = 0; a != null && i < a.length(); i++) {
                s.ids.add(a.optString(i));
            }
            s.waits = o.optInt("waits", 0);
            s.polled = o.optLong("polled", 0);
            s.failed = o.optBoolean("failed", false);
            final JSONObject t = o.optJSONObject("task");
            if (t != null) {
                for (Iterator<String> k = t.keys(); k.hasNext(); ) {
                    final String key = k.next();
                    s.task.put(key, t.opt(key));
                }
            }
        } catch (Exception e) {
            // half written (the app killed while writing): as if nothing was kept
            return new AiBatchState(file);
        }
        return s;
    }

    /** Whether this batch holds any of the requests the job asks now (else it is for other text: dropped). */
    public boolean covers(Collection<String> wanted) {
        if (batchId == null) {
            return false;
        }
        for (String id : wanted) {
            if (ids.contains(id)) {
                return true;
            }
        }
        return false;
    }

    /** A batch is out and not given up on. */
    public boolean pending() {
        return batchId != null && !failed;
    }

    /** Starts over: no batch. */
    public void reset() {
        batchId = null;
        ids.clear();
        waits = 0;
        polled = 0;
        failed = false;
    }

    public void save() throws IOException {
        final JSONObject o = new JSONObject();
        try {
            o.put("batch", batchId == null ? JSONObject.NULL : batchId);
            final JSONArray a = new JSONArray();
            for (String id : ids) {
                a.put(id);
            }
            o.put("ids", a);
            o.put("waits", waits);
            o.put("polled", polled);
            o.put("failed", failed);
            final JSONObject t = new JSONObject();
            for (Map.Entry<String, Object> e : task.entrySet()) {
                t.put(e.getKey(), e.getValue());
            }
            o.put("task", t);
        } catch (JSONException e) {
            throw new IOException(e.getMessage());
        }
        final File folder = file.getParentFile();
        if (folder != null && !folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("cannot create " + folder);
        }
        final File temp = new File(file.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (!temp.renameTo(file)) {
            file.delete();
            if (!temp.renameTo(file)) {
                throw new IOException("cannot write " + file);
            }
        }
    }

    public void delete() {
        file.delete();
    }

    private static String read(File file) throws IOException {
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
