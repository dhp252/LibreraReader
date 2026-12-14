package com.foobnix.ai;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AiClearsTest {

    @Test
    public void keyOfEveryPlaceABookHasAiResults() {
        assertEquals("Book.epub.json", AiClears.keyOf("ai/Book.epub.json"));
        assertEquals("Book.epub.json", AiClears.keyOf("ai/assist/Book.epub.json"));
        assertEquals("Book.epub.json", AiClears.keyOf("ai/study/Book.epub.json"));
        assertEquals("Book.epub.json", AiClears.keyOf("ai/map/Book.epub.json"));
        assertEquals("before 2026-12-07", "Book.epub.json", AiClears.keyOf("assist/Book.epub.json"));
        assertEquals("Book.epub.json", AiClears.keyOf("study/Book.epub.json"));
        assertEquals("older per-device copy", "Book.epub.json", AiClears.keyOf("device.Pixel_8/ai/Book.epub.json"));
        assertEquals("@library.json", AiClears.keyOf("ai/assist/@library.json"));
    }

    @Test
    public void otherFilesAreNoBooks() {
        assertNull(AiClears.keyOf("marks/Book.epub.json"));
        assertNull(AiClears.keyOf("app-Progress.json"));
        assertNull(AiClears.keyOf(AiClears.FILE));
        assertNull(AiClears.keyOf("ai/assist/sub/Book.epub.json"));
        assertNull(AiClears.keyOf("ai/Book.epub.json.tmp"));
        assertNull(AiClears.keyOf("device.Pixel_8/marks/Book.epub.json"));
        assertNull(AiClears.keyOf("Books/ai/Book.epub.json"));
    }

    @Test
    public void addKeepsTheLaterTime() {
        String list = AiClears.add("", "Book.epub.json", 100);
        list = AiClears.add(list, "Book.epub.json", 50);
        list = AiClears.add(list, AiClears.ALL, 70);
        final Map<String, Long> clears = AiClears.parse(list);
        assertEquals(Long.valueOf(100), clears.get("Book.epub.json"));
        assertEquals(Long.valueOf(70), clears.get(AiClears.ALL));
        assertEquals(Long.valueOf(200), AiClears.parse(AiClears.add(list, "Book.epub.json", 200)).get("Book.epub.json"));
    }

    @Test
    public void damagedListClearsNothing() {
        assertTrue(AiClears.parse("{not json").isEmpty());
        assertTrue(AiClears.parse(null).isEmpty());
        assertEquals("rebuilt", Long.valueOf(9), AiClears.parse(AiClears.add("{oops", "a.json", 9)).get("a.json"));
    }

    @Test
    public void clearedAtTakesTheBookOrEverything() {
        final Map<String, Long> clears = AiClears.parse(AiClears.add(AiClears.add("", "A.epub.json", 100), AiClears.ALL, 60));
        assertEquals(100, AiClears.clearedAt(clears, "ai/assist/A.epub.json"));
        assertEquals(60, AiClears.clearedAt(clears, "ai/B.pdf.json"));
        assertEquals("not a book's file", 0, AiClears.clearedAt(clears, "marks/A.epub.json"));
        assertEquals(60, AiClears.clearedAt(clears, "ai/assist/@library.json"));
        final Map<String, Long> oneBook = AiClears.parse(AiClears.add("", "A.epub.json", 100));
        assertEquals("only a clear of everything reaches the library file", 0,
                AiClears.clearedAt(oneBook, "ai/assist/@library.json"));
        assertEquals(0, AiClears.clearedAt(oneBook, "ai/B.pdf.json"));
    }

    @Test
    public void aiFileGoesWholeByItsUpdatedTime() {
        final String old = "{\"updated\":90,\"summaries\":[]}";
        final String fresh = "{\"updated\":110,\"summaries\":[{\"key\":\"c1\",\"time\":105}]}";
        assertNull(AiClears.keep("ai/A.epub.json", old, 100));
        assertSame(fresh, AiClears.keep("ai/A.epub.json", fresh, 100));
        assertNull("written after, but nothing in it is", AiClears.keep("ai/A.epub.json", "{\"updated\":110,\"summaries\":[]}", 100));
        final String keys = "{\"updated\":110,\"chapterKeys\":[\"c1\"],\"summaries\":[],\"highlights\":[]}";
        assertSame("the chapters known, written after: kept", keys, AiClears.keep("ai/A.epub.json", keys, 100));
        assertNull("no time at all is old", AiClears.keep("ai/A.epub.json", "{\"summaries\":[]}", 100));
        assertNull(AiClears.keep("device.X/ai/A.epub.json", old, 100));
    }

    @Test
    public void aiFileRewrittenAfterTheClearLosesItsOlderSummariesAndPassages() throws Exception {
        // a device that had not heard of the clear added summary c2 to its old file
        final String text = "{\"version\":2,\"updated\":130,\"goal\":\"exam\","
                + "\"summaries\":[{\"key\":\"c1\",\"time\":50},{\"key\":\"c2\",\"time\":130}],"
                + "\"highlights\":[{\"key\":\"c1\",\"time\":60,\"quotes\":[]}]}";
        final JSONObject kept = new JSONObject(AiClears.keep("ai/A.epub.json", text, 100));
        assertEquals(1, kept.getJSONArray("summaries").length());
        assertEquals("c2", kept.getJSONArray("summaries").getJSONObject(0).getString("key"));
        assertEquals(0, kept.getJSONArray("highlights").length());
        assertEquals("exam", kept.getString("goal"));
        assertEquals(130, kept.getLong("updated"));
    }

    @Test
    public void itemFilesLoseOnlyTheOlderItems() throws Exception {
        final String text = "{\"xray:1\":{\"t\":90},\"xray:2\":{\"t\":120},\"preq:1\":{\"del\":true,\"t\":130},\"raw\":5}";
        final JSONObject kept = new JSONObject(AiClears.keep("ai/assist/A.epub.json", text, 100));
        assertFalse(kept.has("xray:1"));
        assertTrue(kept.has("xray:2"));
        assertTrue("a newer removal stays a removal", kept.has("preq:1"));
        assertFalse("not an item: old", kept.has("raw"));
        assertNull(AiClears.keep("ai/study/A.epub.json", "{\"@book\":{\"t\":10}}", 100));
        final String fresh = "{\"a\":{\"t\":120}}";
        assertSame("nothing old: the same text", fresh, AiClears.keep("ai/map/A.epub.json", fresh, 100));
    }

    @Test
    public void libraryKeepsTheReadersSettings() throws Exception {
        final String text = "{\"lens:profile\":{\"t\":5,\"job\":\"nurse\"},\"xray:style\":{\"t\":5},"
                + "\"review:link:a|b\":{\"t\":5},\"topic:x\":{\"t\":150}}";
        final JSONObject kept = new JSONObject(AiClears.keep("ai/assist/@library.json", text, 100));
        assertTrue(kept.has("lens:profile"));
        assertTrue(kept.has("xray:style"));
        assertTrue(kept.has("topic:x"));
        assertFalse(kept.has("review:link:a|b"));
        assertFalse(AiClears.goneByTime("ai/assist/@library.json"));
        assertTrue(AiClears.goneByTime("ai/assist/A.epub.json"));
        assertFalse("a book's file keeps no settings",
                new JSONObject("" + AiClears.keep("ai/assist/A.epub.json", "{\"lens:profile\":{\"t\":5},\"k\":{\"t\":200}}", 100))
                        .has("lens:profile"));
    }

    @Test
    public void unreadableTextIsLeftAlone() {
        assertEquals("{half", AiClears.keep("ai/assist/A.epub.json", "{half", 100));
        assertEquals("no clear", "{\"a\":{\"t\":1}}", AiClears.keep("ai/assist/A.epub.json", "{\"a\":{\"t\":1}}", 0));
    }
}
