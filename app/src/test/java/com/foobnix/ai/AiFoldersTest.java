package com.foobnix.ai;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AiFoldersTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File write(File profile, String path, String text, long modified) throws Exception {
        final File file = new File(profile, path);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        file.setLastModified(modified);
        return file;
    }

    private String read(File profile, String path) throws Exception {
        return new String(Files.readAllBytes(new File(profile, path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void theStoresKeepTheirFilesUnderAi() {
        assertEquals("ai/Dune.epub.json", AiStore.profilePath("Dune.epub"));
        assertEquals("ai/assist/Dune.epub.json", com.foobnix.assist.AssistStore.profilePath("Dune.epub"));
        assertEquals("ai/study/Dune.epub.json", com.foobnix.study.StudyStore.profilePath("Dune.epub"));
        assertEquals("ai/map/Dune.epub.json", com.foobnix.bookmap.MapStore.profilePath("Dune.epub"));
        assertEquals(Arrays.asList("assist/", "study/", "map/"), Arrays.asList(AiFolders.retired()));
        assertEquals(Arrays.asList("assist", "study", "map"), Arrays.asList(AiFolders.oldFolders()));
    }

    @Test
    public void theOldFoldersMoveUnderAiAndAreRemoved() throws Exception {
        final File profile = tmp.newFolder("profile.Yggdrasil");
        write(profile, "ai/Dune.epub.json", "{\"updated\":1}", 10_000);
        write(profile, "assist/Dune.epub.json", "{\"recap:last\":{\"t\":1}}", 20_000);
        write(profile, "assist/@library.json", "{\"review:index:Dune.epub\":{\"t\":2}}", 20_000);
        write(profile, "study/Dune.epub.json", "{\"@book\":{\"t\":3}}", 30_000);
        write(profile, "map/Dune.epub.json", "{\"@book\":{\"t\":4}}", 40_000);
        write(profile, "marks/Dune.epub.json", "{\"m1\":{\"t\":5}}", 50_000);

        final List<String> moved = AiFolders.migrate(profile);

        Collections.sort(moved);
        assertEquals(Arrays.asList("assist/@library.json", "assist/Dune.epub.json", "map/Dune.epub.json",
                "study/Dune.epub.json"), moved);
        assertEquals("{\"recap:last\":{\"t\":1}}", read(profile, "ai/assist/Dune.epub.json"));
        assertEquals("{\"review:index:Dune.epub\":{\"t\":2}}", read(profile, "ai/assist/@library.json"));
        assertEquals("{\"@book\":{\"t\":3}}", read(profile, "ai/study/Dune.epub.json"));
        assertEquals("{\"@book\":{\"t\":4}}", read(profile, "ai/map/Dune.epub.json"));
        // the file keeps its time: the sync's "newer wins" still means what it did
        assertEquals(20_000, new File(profile, "ai/assist/Dune.epub.json").lastModified());
        assertFalse(new File(profile, "assist").exists());
        assertFalse(new File(profile, "study").exists());
        assertFalse(new File(profile, "map").exists());
        // not AI results: untouched
        assertEquals("{\"updated\":1}", read(profile, "ai/Dune.epub.json"));
        assertEquals("{\"m1\":{\"t\":5}}", read(profile, "marks/Dune.epub.json"));
        // a second run finds nothing
        assertTrue(AiFolders.migrate(profile).isEmpty());
    }

    @Test
    public void aFileInBothPlacesIsMergedItemByItem() throws Exception {
        final File profile = tmp.newFolder("profile.Yggdrasil");
        // an older version on another device wrote the old file again after this one moved
        write(profile, "ai/assist/Dune.epub.json", "{\"recap:last\":{\"t\":5,\"text\":\"here\"},\"a\":{\"t\":1}}", 10_000);
        write(profile, "assist/Dune.epub.json", "{\"recap:last\":{\"t\":3,\"text\":\"old\"},\"b\":{\"t\":9}}", 20_000);

        assertEquals(Collections.singletonList("assist/Dune.epub.json"), AiFolders.migrate(profile));

        final JSONObject merged = new JSONObject(read(profile, "ai/assist/Dune.epub.json"));
        assertEquals("here", merged.getJSONObject("recap:last").getString("text"));
        assertTrue(merged.has("a"));
        assertEquals(9, merged.getJSONObject("b").getInt("t"));
        assertFalse(new File(profile, "assist").exists());
    }

    @Test
    public void anOldCopyThatAddsNothingLeavesTheNewFileUntouched() throws Exception {
        final File profile = tmp.newFolder("profile.Yggdrasil");
        write(profile, "ai/map/Dune.epub.json", "{\"b\":{\"t\":2},\"a\":{\"t\":1}}", 10_000);
        write(profile, "map/Dune.epub.json", "{\"a\":{\"t\":1}}", 20_000);

        AiFolders.migrate(profile);

        // not written again, so the sync does not send it again
        assertEquals(10_000, new File(profile, "ai/map/Dune.epub.json").lastModified());
        assertEquals("{\"b\":{\"t\":2},\"a\":{\"t\":1}}", read(profile, "ai/map/Dune.epub.json"));
        assertFalse(new File(profile, "map").exists());
    }

    @Test
    public void aDamagedFileDoesNotStopTheOthersAndTheNewerCopyStands() throws Exception {
        final File profile = tmp.newFolder("profile.Yggdrasil");
        write(profile, "ai/study/Bad.json", "{\"c1\":{\"t\":1}}", 10_000);
        write(profile, "study/Bad.json", "{\"c1\":{\"t\":1", 20_000);
        write(profile, "study/Good.json", "{\"c1\":{\"t\":1}}", 20_000);
        write(profile, "study/Half.json.tmp", "{", 20_000);

        AiFolders.migrate(profile);

        assertEquals("{\"c1\":{\"t\":1}}", read(profile, "ai/study/Good.json"));
        // the old one is newer: it stands, as the sync's own rule for a file it cannot merge
        assertEquals("{\"c1\":{\"t\":1", read(profile, "ai/study/Bad.json"));
        assertFalse(new File(profile, "ai/study/Half.json.tmp").exists());
        assertFalse(new File(profile, "study").exists());
    }

    @Test
    public void aProfileWithoutOldFoldersIsLeftAlone() throws Exception {
        final File profile = tmp.newFolder("profile.Yggdrasil");
        write(profile, "ai/Dune.epub.json", "{\"updated\":1}", 10_000);
        assertTrue(AiFolders.migrate(profile).isEmpty());
        assertTrue(AiFolders.migrate(new File(profile, "missing")).isEmpty());
        assertTrue(AiFolders.migrate(null).isEmpty());
        assertFalse(new File(profile, "ai/assist").exists());
    }

    @Test
    public void sameJsonIgnoresKeyOrderOnly() {
        assertTrue(AiFolders.sameJson("{\"a\":{\"t\":1},\"b\":[1,{\"x\":2}]}", "{\"b\":[1,{\"x\":2}],\"a\":{\"t\":1}}"));
        assertFalse(AiFolders.sameJson("{\"a\":{\"t\":1}}", "{\"a\":{\"t\":2}}"));
        assertFalse(AiFolders.sameJson("{\"a\":[1,2]}", "{\"a\":[2,1]}"));
        assertFalse(AiFolders.sameJson("{\"a\":1}", "{\"a\":1,\"b\":2}"));
    }
}
