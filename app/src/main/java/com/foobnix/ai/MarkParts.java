package com.foobnix.ai;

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
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The answers a key passages run got inside the chapter it is in (each part's ideas, each part's
 * repair), kept on this device only ({@code files/ai-work/marks/<book>.json}, like {@link AiParts}):
 * a run broken off inside a long chapter (the network gone, the app killed by a battery saver) asks
 * again only what it has no answer for. Chapters already stored are skipped as before
 * ({@code AiStore.Book#isDone}); this keeps the steps inside one chapter. An answer is found by its
 * request ({@link AiBatch#customId} of the system prompt and the text sent) and the model, so another
 * layout, goal or model asks again. Cleared once the chapter is stored. Never synced: another device
 * lays the book out differently.
 * <p>
 * DHP 2026-12-17: "I want the app to remember or save constantly the state was done in AI tools,
 * temporarily on the device only."
 */
public final class MarkParts {

    /** A kept answer: its text, why it stopped (a cut-off answer stays cut off) and when it came. */
    public static final class Answer {
        public final String text;
        public final String stopReason;
        public final long time;

        Answer(String text, String stopReason, long time) {
            this.text = text;
            this.stopReason = stopReason;
            this.time = time;
        }
    }

    private final File file;
    private final Map<String, Answer> answers = new LinkedHashMap<>();

    private MarkParts(File file) {
        this.file = file;
    }

    /** The folder under {@code files/ai-work}. */
    public static File folder(File work) {
        return new File(work, "marks");
    }

    public static File file(File folder, String book) {
        return new File(folder, AiStore.fileName(book));
    }

    /** What is kept for the book; nothing when the file is missing or half written. */
    public static MarkParts open(File folder, String book) {
        final MarkParts out = new MarkParts(file(folder, book));
        if (!out.file.isFile()) {
            return out;
        }
        try {
            final JSONObject o = new JSONObject(read(out.file)).optJSONObject("answers");
            if (o != null) {
                for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                    final String id = it.next();
                    final JSONObject a = o.optJSONObject(id);
                    if (a != null && a.has("text")) {
                        out.answers.put(id, new Answer(a.optString("text", ""),
                                a.isNull("stop") ? null : a.optString("stop", null), a.optLong("t", 0)));
                    }
                }
            }
        } catch (Exception e) {
            // half written (the app killed while writing): as if none were kept
            out.answers.clear();
        }
        return out;
    }

    static String id(String system, String user, String model) {
        return AiBatch.customId(system, user) + "|" + (model == null ? "" : model);
    }

    /**
     * The kept answer to this request, or null.
     *
     * @param notBefore a redo's time: answers from before it are asked again (0: any)
     */
    public Answer get(String system, String user, String model, long notBefore) {
        final Answer a = answers.get(id(system, user, model));
        return a == null || a.time < notBefore ? null : a;
    }

    /** Keeps an answer at once, so a kill right after it does not lose it. */
    public void put(String system, String user, String model, String text, String stopReason, long time)
            throws IOException {
        answers.put(id(system, user, model), new Answer(text == null ? "" : text, stopReason, time));
        write();
    }

    public int size() {
        return answers.size();
    }

    /** The chapter is stored (or left): its answers go. */
    public void clear() {
        answers.clear();
        if (file.isFile()) {
            file.delete();
        }
    }

    private void write() throws IOException {
        final JSONObject all = new JSONObject();
        try {
            final JSONObject o = new JSONObject();
            for (Map.Entry<String, Answer> e : answers.entrySet()) {
                final JSONObject a = new JSONObject();
                a.put("text", e.getValue().text);
                a.put("stop", e.getValue().stopReason == null ? JSONObject.NULL : e.getValue().stopReason);
                a.put("t", e.getValue().time);
                o.put(e.getKey(), a);
            }
            all.put("answers", o);
        } catch (JSONException e) {
            throw new IOException(e.getMessage());
        }
        final File folder = file.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("cannot create " + folder);
        }
        final File temp = new File(folder, file.getName() + ".tmp");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(all.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (!temp.renameTo(file)) {
            file.delete();
            if (!temp.renameTo(file)) {
                throw new IOException("cannot write " + file);
            }
        }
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
