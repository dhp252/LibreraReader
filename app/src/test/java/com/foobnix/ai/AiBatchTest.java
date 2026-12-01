package com.foobnix.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class AiBatchTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void theSameRequestHasTheSameValidId() {
        final AiBatch.Item a = new AiBatch.Item("sys", "text");
        final AiBatch.Item b = new AiBatch.Item("sys", "text");
        assertEquals(a.id, b.id);
        assertTrue(a.id.matches("^[a-zA-Z0-9_-]{1,64}$"));
        assertNotEquals(a.id, new AiBatch.Item("sys", "text2").id);
        // the system prompt and the text do not run into each other
        assertNotEquals(new AiBatch.Item("ab", "c").id, new AiBatch.Item("a", "bc").id);
        assertEquals(new AiBatch.Item(null, null).id, new AiBatch.Item("", "").id);
    }

    @Test
    public void theBodyHoldsEachRequestOnceWithoutStreamOrFallbacks() throws Exception {
        final List<AiBatch.Item> items = Arrays.asList(
                new AiBatch.Item("sys", "one"), new AiBatch.Item("sys", "two"), new AiBatch.Item("sys", "one"),
                new AiBatch.Item("", "three"));
        final JSONObject body = new JSONObject(AiBatch.createBody(items, " claude-x ", 4000));
        final JSONArray requests = body.getJSONArray("requests");
        assertEquals(3, requests.length());
        assertEquals(3, AiBatch.ids(items).size());

        final JSONObject first = requests.getJSONObject(0);
        assertEquals(items.get(0).id, first.getString("custom_id"));
        final JSONObject params = first.getJSONObject("params");
        assertEquals("claude-x", params.getString("model"));
        assertEquals(4000, params.getInt("max_tokens"));
        assertFalse(params.has("stream"));
        assertFalse(params.has("fallbacks"));
        final JSONObject system = params.getJSONArray("system").getJSONObject(0);
        assertEquals("sys", system.getString("text"));
        assertEquals("ephemeral", system.getJSONObject("cache_control").getString("type"));
        final JSONObject message = params.getJSONArray("messages").getJSONObject(0);
        assertEquals("user", message.getString("role"));
        assertEquals("one", message.getString("content"));

        assertFalse(requests.getJSONObject(2).getJSONObject("params").has("system"));
    }

    @Test
    public void statusCountsWhatIsDone() {
        final AiBatch.Status s = AiBatch.status("{\"id\":\"msgbatch_1\",\"processing_status\":\"in_progress\","
                + "\"request_counts\":{\"processing\":3,\"succeeded\":4,\"errored\":1,\"canceled\":0,\"expired\":2},"
                + "\"results_url\":null}");
        assertEquals("msgbatch_1", s.id);
        assertFalse(s.ended());
        assertEquals(3, s.processingCount);
        assertEquals(7, s.done);
        assertEquals(10, s.total);
        assertNull(s.resultsUrl);

        final AiBatch.Status e = AiBatch.status("{\"id\":\"b\",\"processing_status\":\"ended\","
                + "\"results_url\":\"https://x/results\"}");
        assertTrue(e.ended());
        assertEquals(0, e.total);
        assertEquals("https://x/results", e.resultsUrl);
    }

    @Test
    public void notABatchIsNoStatus() {
        assertNull(AiBatch.status("{\"type\":\"error\",\"error\":{\"message\":\"x\"}}"));
        assertNull(AiBatch.status("<html>"));
        assertNull(AiBatch.status(""));
    }

    @Test
    public void answersReadTheTextBlocksOnly() {
        final AiBatch.Answer a = AiBatch.answer("{\"custom_id\":\"r1\",\"result\":{\"type\":\"succeeded\",\"message\":{"
                + "\"content\":[{\"type\":\"thinking\",\"thinking\":\"hm\"},{\"type\":\"text\",\"text\":\"Hello \"},"
                + "{\"type\":\"text\",\"text\":\"world\"}],\"stop_reason\":\"end_turn\"}}}");
        assertEquals("r1", a.id);
        assertEquals("Hello world", a.text);
        assertEquals("end_turn", a.stopReason);
        assertTrue(a.usable());
    }

    @Test
    public void failedOrRefusedAnswersAreNotUsed() {
        final AiBatch.Answer errored = AiBatch.answer("{\"custom_id\":\"r2\",\"result\":{\"type\":\"errored\","
                + "\"error\":{\"type\":\"invalid_request_error\"}}}");
        assertEquals("errored", errored.type);
        assertFalse(errored.usable());
        assertFalse(AiBatch.answer("{\"custom_id\":\"r3\",\"result\":{\"type\":\"expired\"}}").usable());
        final AiBatch.Answer refused = AiBatch.answer("{\"custom_id\":\"r4\",\"result\":{\"type\":\"succeeded\","
                + "\"message\":{\"content\":[],\"stop_reason\":\"refusal\"}}}");
        assertFalse(refused.usable());

        assertNull(AiBatch.answer(""));
        assertNull(AiBatch.answer(null));
        assertNull(AiBatch.answer("{broken"));
        assertNull(AiBatch.answer("{\"result\":{\"type\":\"succeeded\"}}"));
    }

    @Test
    public void onlyWantedUsableAnswersAreKept() {
        final List<String> lines = Arrays.asList(
                "{\"custom_id\":\"a\",\"result\":{\"type\":\"succeeded\",\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"A\"}]}}}",
                "{\"custom_id\":\"b\",\"result\":{\"type\":\"succeeded\",\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"B\"}]}}}",
                "{\"custom_id\":\"c\",\"result\":{\"type\":\"errored\"}}",
                "",
                "junk");
        final List<AiBatch.Answer> out = AiBatch.usable(lines, new HashSet<>(Arrays.asList("a", "c")));
        assertEquals(1, out.size());
        assertEquals("A", out.get(0).text);
    }

    @Test
    public void stateIsKeptAndReadBack() throws Exception {
        final File file = AiBatchState.file(AiBatchState.folder(tmp.getRoot()), "highlight:/books/a b.epub");
        assertTrue(file.getName().matches("[A-Za-z0-9._-]+\\.json"));
        final AiBatchState s = AiBatchState.load(file);
        assertFalse(s.pending());
        s.batchId = "msgbatch_9";
        s.ids.add("r1");
        s.ids.add("r2");
        s.waits = 2;
        s.polled = 1234L;
        s.task.put("kind", "highlight");
        s.task.put("wholeBook", true);
        s.save();

        final AiBatchState back = AiBatchState.load(file);
        assertEquals("msgbatch_9", back.batchId);
        assertEquals(Arrays.asList("r1", "r2"), new java.util.ArrayList<>(back.ids));
        assertEquals(2, back.waits);
        assertEquals(1234L, back.polled);
        assertFalse(back.failed);
        assertTrue(back.pending());
        assertEquals("highlight", back.task.get("kind"));
        assertEquals(Boolean.TRUE, back.task.get("wholeBook"));
        assertTrue(back.covers(Collections.singletonList("r2")));
        assertFalse(back.covers(Collections.singletonList("r3")));

        back.failed = true;
        assertFalse(back.pending());
        back.reset();
        assertNull(back.batchId);
        assertTrue(back.ids.isEmpty());
        assertFalse(back.covers(Collections.singletonList("r1")));

        back.delete();
        assertFalse(file.exists());
    }

    @Test
    public void aDamagedFileIsAnEmptyState() throws Exception {
        final File file = new File(tmp.getRoot(), "x.json");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write("{\"batch\":\"b1\",\"ids\":[".getBytes(StandardCharsets.UTF_8));
        }
        final AiBatchState s = AiBatchState.load(file);
        assertNull(s.batchId);
        assertTrue(s.ids.isEmpty());
        assertFalse(s.pending());
    }

    @Test
    public void longKeysGiveShortDistinctNames() {
        final StringBuilder a = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            a.append('x');
        }
        final File folder = tmp.getRoot();
        final String one = AiBatchState.file(folder, a + "1").getName();
        final String two = AiBatchState.file(folder, a + "2").getName();
        assertTrue(one.length() <= 110);
        assertNotEquals(one, two);
    }
}
