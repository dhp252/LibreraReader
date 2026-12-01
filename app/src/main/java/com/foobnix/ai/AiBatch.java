package com.foobnix.ai;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The Claude Message Batches API (POST /v1/messages/batches) for the heavy whole-book jobs: the
 * requests of a job sent as one batch at half the price, answered within minutes to 24 hours.
 * Pure: the request body, the batch's state and its result lines (JSONL). A request is known by a
 * hash of its system prompt and text, so the job asks exactly as it would without a batch and
 * finds its answer by the same request ({@link AiJobs.Job#batch}).
 */
public final class AiBatch {

    private AiBatch() {
    }

    /** One request of the batch. */
    public static final class Item {
        public final String id;
        public final String system;
        public final String user;

        public Item(String system, String user) {
            this.system = system == null ? "" : system;
            this.user = user == null ? "" : user;
            this.id = customId(this.system, this.user);
        }
    }

    /** The answer to one request, read from a result line. */
    public static final class Answer {
        public final String id;
        /** succeeded, errored, canceled or expired. */
        public final String type;
        public final String text;
        public final String stopReason;

        Answer(String id, String type, String text, String stopReason) {
            this.id = id;
            this.type = type;
            this.text = text;
            this.stopReason = stopReason;
        }

        /** An answer the job can use as if it came from a normal request; else it asks normally. */
        public boolean usable() {
            return "succeeded".equals(type) && text != null && !"refusal".equals(stopReason);
        }
    }

    /** Where a batch stands. */
    public static final class Status {
        public final String id;
        /** in_progress, canceling or ended. */
        public final String processing;
        public final int processingCount;
        public final int done;
        public final int total;
        public final String resultsUrl;

        Status(String id, String processing, int processingCount, int done, int total, String resultsUrl) {
            this.id = id;
            this.processing = processing;
            this.processingCount = processingCount;
            this.done = done;
            this.total = total;
            this.resultsUrl = resultsUrl;
        }

        public boolean ended() {
            return "ended".equals(processing);
        }
    }

    /** custom_id: 1 to 64 of [a-zA-Z0-9_-]; the same request gives the same id. */
    public static String customId(String system, String user) {
        try {
            final MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(system.getBytes(StandardCharsets.UTF_8));
            sha.update((byte) 0);
            sha.update(user.getBytes(StandardCharsets.UTF_8));
            final byte[] hash = sha.digest();
            final StringBuilder out = new StringBuilder("r");
            for (int i = 0; i < 20; i++) {
                out.append(String.format("%02x", hash[i] & 0xff));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            // every Java has SHA-256
            throw new IllegalStateException(e);
        }
    }

    /** The ids of the requests, each once. */
    public static Set<String> ids(List<Item> items) {
        final Set<String> out = new LinkedHashSet<>();
        for (Item i : items) {
            out.add(i.id);
        }
        return out;
    }

    /**
     * The body of POST /v1/messages/batches: each request as the normal one ({@code AiClient}),
     * without streaming and without the server-side fallback (a batch takes neither); the same
     * request twice goes once.
     */
    public static String createBody(List<Item> items, String model, int maxTokens) throws JSONException {
        final JSONArray requests = new JSONArray();
        final Set<String> seen = new LinkedHashSet<>();
        for (Item item : items) {
            if (!seen.add(item.id)) {
                continue;
            }
            final JSONObject params = new JSONObject();
            params.put("model", model.trim());
            params.put("max_tokens", maxTokens);
            if (!item.system.isEmpty()) {
                params.put("system", new JSONArray().put(new JSONObject()
                        .put("type", "text")
                        .put("text", item.system)
                        .put("cache_control", new JSONObject().put("type", "ephemeral"))));
            }
            params.put("messages", new JSONArray().put(new JSONObject().put("role", "user").put("content", item.user)));
            requests.put(new JSONObject().put("custom_id", item.id).put("params", params));
        }
        return new JSONObject().put("requests", requests).toString();
    }

    /** A batch object (create, retrieve, cancel answers); null when it is not one. */
    public static Status status(String json) {
        try {
            final JSONObject o = new JSONObject(json);
            final String id = o.optString("id", "");
            if (id.isEmpty()) {
                return null;
            }
            final JSONObject counts = o.optJSONObject("request_counts");
            int processing = 0;
            int done = 0;
            if (counts != null) {
                processing = counts.optInt("processing", 0);
                done = counts.optInt("succeeded", 0) + counts.optInt("errored", 0) + counts.optInt("canceled", 0)
                        + counts.optInt("expired", 0);
            }
            final String url = o.isNull("results_url") ? null : o.optString("results_url", null);
            return new Status(id, o.optString("processing_status", ""), processing, done, processing + done, url);
        } catch (JSONException e) {
            return null;
        }
    }

    /** One line of the results file; null for an empty or unreadable line. */
    public static Answer answer(String line) {
        if (line == null || line.trim().isEmpty()) {
            return null;
        }
        try {
            final JSONObject o = new JSONObject(line);
            final String id = o.optString("custom_id", "");
            final JSONObject result = o.optJSONObject("result");
            if (id.isEmpty() || result == null) {
                return null;
            }
            final String type = result.optString("type", "");
            final JSONObject message = result.optJSONObject("message");
            if (!"succeeded".equals(type) || message == null) {
                return new Answer(id, type, null, null);
            }
            // only text: thinking and other blocks are not part of the answer (as when streamed)
            final StringBuilder text = new StringBuilder();
            final JSONArray content = message.optJSONArray("content");
            for (int i = 0; content != null && i < content.length(); i++) {
                final JSONObject block = content.optJSONObject(i);
                if (block != null && "text".equals(block.optString("type"))) {
                    text.append(block.optString("text", ""));
                }
            }
            final String stop = message.isNull("stop_reason") ? null : message.optString("stop_reason", null);
            return new Answer(id, type, text.toString(), stop);
        } catch (JSONException e) {
            return null;
        }
    }

    /** The answers of {@code lines} that the job asked for and can use. */
    public static List<Answer> usable(List<String> lines, Set<String> wanted) {
        final List<Answer> out = new ArrayList<>();
        for (String line : lines) {
            final Answer a = answer(line);
            if (a != null && a.usable() && wanted.contains(a.id)) {
                out.add(a);
            }
        }
        return out;
    }
}
