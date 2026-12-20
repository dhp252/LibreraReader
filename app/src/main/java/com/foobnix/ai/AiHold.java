package com.foobnix.ai;

import android.content.Context;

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
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The long AI task that holds the AI turn, kept on this device only ({@code files/ai-work/hold.json},
 * like {@link AiParts}). A task takes the turn when its run starts and keeps it while it is paused:
 * offline, the AI server out of reach, backing off after a busy server, stopped by Android, the app
 * killed (a battery saver). It lets go when it ends: done, failed for good, cancelled, cleared, or
 * waiting for its batch (a batch may take hours, and the provider works on it meanwhile). While a
 * paused task holds the turn no other task of the queue starts ({@link AiWork}).
 * <p>
 * DHP 2026-12-17: "When the one AI progress is being held, then don't switch to other AI tasks in
 * the queue, because it has not done yet."
 * <p>
 * Also kept: the tasks that gave their thread back while the holder was paused (run again when it
 * lets go, {@link AiWork#kickWaiters}), and per task the runs of its WorkManager work that were not
 * failures, because they found no server or waited for a paused task ({@link AiRetry#failedRuns}). A
 * task queued again (a new work) starts from none, as WorkManager's own run count does.
 * <p>
 * Pure file state, tested on the JVM: no {@code LOG} here (it cannot start on the JVM); what needs
 * WorkManager is in {@link AiWork}.
 */
public final class AiHold {

    static final String FILE = "hold.json";

    private static final Object LOCK = new Object();

    private AiHold() {
    }

    /** What is kept: the holder, the tasks waiting for it, the runs per task that were not failures. */
    static final class State {
        /** The holder's key, or null. */
        String key;
        /** The holder's spec ({@link AiTask#toMap}). */
        final Map<String, Object> task = new HashMap<>();
        /** The holder's last run failed and counted (a busy or failing server): it backs off. */
        boolean failing;
        /** Tasks that gave their thread back while the holder was paused, by key: their specs. */
        final Map<String, Map<String, Object>> waiters = new LinkedHashMap<>();
        /** Per task key: the work its waits were counted for, and how many. */
        final Map<String, String> waitWork = new HashMap<>();
        final Map<String, Integer> waitRuns = new HashMap<>();

        boolean isEmpty() {
            return key == null && waiters.isEmpty() && waitRuns.isEmpty();
        }

        JSONObject toJson() throws JSONException {
            final JSONObject o = new JSONObject();
            if (key != null) {
                o.put("key", key);
                o.put("task", map(task));
                o.put("failing", failing);
            }
            final JSONObject w = new JSONObject();
            for (Map.Entry<String, Map<String, Object>> e : waiters.entrySet()) {
                w.put(e.getKey(), map(e.getValue()));
            }
            o.put("waiters", w);
            final JSONObject runs = new JSONObject();
            for (Map.Entry<String, Integer> e : waitRuns.entrySet()) {
                runs.put(e.getKey(), new JSONObject().put("work", waitWork.get(e.getKey())).put("n", e.getValue()));
            }
            o.put("waits", runs);
            return o;
        }

        static State fromJson(JSONObject o) {
            final State s = new State();
            s.key = o.optString("key", "");
            if (s.key.isEmpty()) {
                s.key = null;
            } else {
                s.task.putAll(map(o.optJSONObject("task")));
                s.failing = o.optBoolean("failing", false);
            }
            final JSONObject w = o.optJSONObject("waiters");
            if (w != null) {
                for (Iterator<String> it = w.keys(); it.hasNext(); ) {
                    final String k = it.next();
                    s.waiters.put(k, map(w.optJSONObject(k)));
                }
            }
            final JSONObject runs = o.optJSONObject("waits");
            if (runs != null) {
                for (Iterator<String> it = runs.keys(); it.hasNext(); ) {
                    final String k = it.next();
                    final JSONObject r = runs.optJSONObject(k);
                    if (r != null) {
                        s.waitWork.put(k, r.optString("work", ""));
                        s.waitRuns.put(k, r.optInt("n", 0));
                    }
                }
            }
            return s;
        }

        private static JSONObject map(Map<String, Object> m) throws JSONException {
            final JSONObject t = new JSONObject();
            for (Map.Entry<String, Object> e : m.entrySet()) {
                t.put(e.getKey(), e.getValue());
            }
            return t;
        }

        private static Map<String, Object> map(JSONObject t) {
            final Map<String, Object> m = new HashMap<>();
            if (t != null) {
                for (Iterator<String> it = t.keys(); it.hasNext(); ) {
                    final String k = it.next();
                    m.put(k, t.opt(k));
                }
            }
            return m;
        }
    }

    public static File folder(Context c) {
        return AiParts.folder(c.getApplicationContext());
    }

    /** The key of the task holding the turn, or null. */
    public static String holder(File folder) {
        synchronized (LOCK) {
            return load(folder).key;
        }
    }

    /** The spec of the task holding the turn, or null. */
    public static AiTask task(File folder) {
        synchronized (LOCK) {
            final State s = load(folder);
            return s.key == null ? null : AiTask.fromMap(s.task);
        }
    }

    /** The task's run starts: it holds the turn (and no longer waits for it). */
    public static void take(File folder, AiTask task) {
        synchronized (LOCK) {
            final State s = load(folder);
            s.key = task.key();
            s.task.clear();
            s.task.putAll(task.toMap());
            s.failing = false;
            s.waiters.remove(s.key);
            save(folder, s);
        }
    }

    /**
     * The task lets go of the turn, if it held it, and no longer waits for it.
     *
     * @param ended it ended for good (done, failed, cancelled): its count of waits goes too. A task
     *              waiting for its batch has not ended: its work runs again.
     */
    public static void release(File folder, String key, boolean ended) {
        synchronized (LOCK) {
            final State s = load(folder);
            boolean changed = s.waiters.remove(key) != null;
            if (key.equals(s.key)) {
                s.key = null;
                s.task.clear();
                s.failing = false;
                changed = true;
            }
            if (ended && s.waitRuns.remove(key) != null) {
                s.waitWork.remove(key);
                changed = true;
            }
            if (changed) {
                save(folder, s);
            }
        }
    }

    /** Every task of a book lets go and is forgotten (the book's AI results were cleared). */
    public static void releaseBook(File folder, String book) {
        synchronized (LOCK) {
            final State s = load(folder);
            if (s.key != null && book.equals(AiRunning.bookOf(s.key))) {
                s.key = null;
                s.task.clear();
                s.failing = false;
            }
            s.waiters.keySet().removeIf(k -> book.equals(AiRunning.bookOf(k)));
            s.waitRuns.keySet().removeIf(k -> book.equals(AiRunning.bookOf(k)));
            s.waitWork.keySet().removeIf(k -> book.equals(AiRunning.bookOf(k)));
            save(folder, s);
        }
    }

    /**
     * The holder's run failed and counted as one of its tries (a busy or failing server): it backs
     * off, and nothing runs it sooner, which would start its tries from none ({@link #backingOff}).
     */
    public static void failed(File folder, String key) {
        synchronized (LOCK) {
            final State s = load(folder);
            if (key.equals(s.key) && !s.failing) {
                s.failing = true;
                save(folder, s);
            }
        }
    }

    /** Whether the holder backs off after a failed run that counted, until its next run starts. */
    public static boolean backingOff(File folder) {
        synchronized (LOCK) {
            final State s = load(folder);
            return s.key != null && s.failing;
        }
    }

    /** The task gave its thread back while the holder was paused: it runs again when that one lets go. */
    public static void waitFor(File folder, AiTask task) {
        synchronized (LOCK) {
            final State s = load(folder);
            s.waiters.put(task.key(), new HashMap<>(task.toMap()));
            save(folder, s);
        }
    }

    /** The tasks waiting for the holder, taken off the list (they are queued again now). */
    public static List<AiTask> takeWaiters(File folder) {
        synchronized (LOCK) {
            final State s = load(folder);
            final List<AiTask> out = new ArrayList<>();
            if (s.waiters.isEmpty()) {
                return out;
            }
            for (Map<String, Object> m : s.waiters.values()) {
                final AiTask t = AiTask.fromMap(m);
                if (t != null) {
                    out.add(t);
                }
            }
            s.waiters.clear();
            save(folder, s);
            return out;
        }
    }

    /** Runs of this work of the task that were not failures: no server, or a paused task waited for. */
    public static int waits(File folder, String key, String work) {
        synchronized (LOCK) {
            final State s = load(folder);
            final Integer n = s.waitRuns.get(key);
            return n != null && work != null && work.equals(s.waitWork.get(key)) ? n : 0;
        }
    }

    /** One more run of this work of the task was not a failure. */
    public static void countWait(File folder, String key, String work) {
        synchronized (LOCK) {
            final State s = load(folder);
            final String w = work == null ? "" : work;
            final Integer n = s.waitRuns.get(key);
            s.waitRuns.put(key, n != null && w.equals(s.waitWork.get(key)) ? n + 1 : 1);
            s.waitWork.put(key, w);
            save(folder, s);
        }
    }

    // --- the file ---

    private static File file(File folder) {
        return new File(folder, FILE);
    }

    private static State load(File folder) {
        final File f = file(folder);
        if (!f.isFile()) {
            return new State();
        }
        try {
            return State.fromJson(new JSONObject(read(f)));
        } catch (Exception e) {
            // half written (the app killed while writing): as if nothing held the turn
            return new State();
        }
    }

    /**
     * Writes the state through a temporary file, or deletes the file once nothing is kept. A failed
     * write is let go: the running task goes on, and only a kill before the next write would forget
     * the turn (the queue then simply moves on).
     */
    private static void save(File folder, State s) {
        final File f = file(folder);
        if (s.isEmpty()) {
            if (f.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            return;
        }
        try {
            if (!folder.isDirectory() && !folder.mkdirs()) {
                return;
            }
            final File temp = new File(folder, FILE + ".tmp");
            try (OutputStream out = new FileOutputStream(temp)) {
                out.write(s.toJson().toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!temp.renameTo(f)) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                //noinspection ResultOfMethodCallIgnored
                temp.renameTo(f);
            }
        } catch (IOException | JSONException ignored) {
            // see above
        }
    }

    private static String read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
