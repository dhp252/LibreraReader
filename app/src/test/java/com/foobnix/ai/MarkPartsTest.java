package com.foobnix.ai;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MarkPartsTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void anAnswerKeptIsFoundAgainAfterARestart() throws Exception {
        final File folder = MarkParts.folder(temp.newFolder("ai-work"));
        final MarkParts kept = MarkParts.open(folder, "Book.epub");
        assertNull(kept.get("sys", "part 1", "m", 0));
        kept.put("sys", "part 1", "m", "[ideas of part 1]", "end_turn", 100);
        kept.put("sys", "part 2", "m", "[cut]", "max_tokens", 200);

        // the app killed: a new run opens the file again
        final MarkParts again = MarkParts.open(folder, "Book.epub");
        assertEquals(2, again.size());
        final MarkParts.Answer one = again.get("sys", "part 1", "m", 0);
        assertNotNull(one);
        assertEquals("[ideas of part 1]", one.text);
        assertEquals("end_turn", one.stopReason);
        assertEquals("a cut-off answer stays cut off", "max_tokens", again.get("sys", "part 2", "m", 0).stopReason);
    }

    @Test
    public void anotherRequestModelOrRedoAsksAgain() throws Exception {
        final File folder = MarkParts.folder(temp.newFolder("ai-work"));
        final MarkParts kept = MarkParts.open(folder, "Book.epub");
        kept.put("sys", "part 1", "m", "answer", null, 100);
        assertNull("other text (another layout or goal)", kept.get("sys", "part 1 laid out again", "m", 0));
        assertNull("another system prompt", kept.get("sys2", "part 1", "m", 0));
        assertNull("another model", kept.get("sys", "part 1", "other-model", 0));
        assertNull("a redo after it", kept.get("sys", "part 1", "m", 101));
        assertNotNull(kept.get("sys", "part 1", "m", 100));
        assertNull(MarkParts.open(folder, "Book.epub").get("sys", "part 1", "m", 0).stopReason);
        assertTrue("another book has none", MarkParts.open(folder, "Other.epub").size() == 0);
    }

    @Test
    public void storedChapterClearsWhatWasKept() throws Exception {
        final File folder = MarkParts.folder(temp.newFolder("ai-work"));
        final MarkParts kept = MarkParts.open(folder, "Book.epub");
        kept.put("sys", "part 1", "m", "answer", null, 1);
        assertTrue(MarkParts.file(folder, "Book.epub").isFile());
        kept.clear();
        assertFalse(MarkParts.file(folder, "Book.epub").isFile());
        assertEquals(0, MarkParts.open(folder, "Book.epub").size());
    }

    @Test
    public void aHalfWrittenFileKeepsNothing() throws Exception {
        final File folder = MarkParts.folder(temp.newFolder("ai-work"));
        assertTrue(folder.mkdirs());
        try (FileOutputStream out = new FileOutputStream(MarkParts.file(folder, "Book.epub"))) {
            out.write("{\"answers\":{\"r1|m\":{\"text\":\"x".getBytes("UTF-8"));
        }
        assertEquals(0, MarkParts.open(folder, "Book.epub").size());
    }
}
