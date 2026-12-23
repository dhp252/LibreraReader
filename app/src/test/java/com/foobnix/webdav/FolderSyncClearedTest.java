package com.foobnix.webdav;

import com.foobnix.ai.AiClears;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A clear of AI results ({@link AiClears}) stays a clear on every device (DHP 2026-12-14: "do not
 * sync back from other device"): two devices on one server, as WebDav's full sync runs them (the
 * list of clears first, then the folder with {@link FolderSync#withCleared}).
 */
public class FolderSyncClearedTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private FolderSyncTest.FakeRemote remote;
    private File phone;
    private File tablet;

    /** Before the clear: every file the devices wrote and sent. */
    private static final long OLD = 10_000;
    /** The clear, later than anything the server has before it. */
    private static final long CLEAR = 50_000_000;

    @Before
    public void setUp() throws IOException {
        remote = new FolderSyncTest.FakeRemote();
        phone = tmp.newFolder("phone");
        tablet = tmp.newFolder("tablet");
    }

    private FolderSync plain(File device) {
        return new FolderSync(remote, device, "profile.Yggdrasil", new File(device.getPath() + ".state"),
                FolderSync.Mode.MIRROR, null).withMerger(ProfileMerge.MERGER);
    }

    /** As WebDav.syncNow: the list of clears, then everything with it. */
    private FolderSync.Result fullSync(File device) throws IOException {
        plain(device).syncPaths(Collections.singletonList(AiClears.FILE));
        return plain(device).withCleared(AiClears.forFolder(device)).sync();
    }

    private static void write(File device, String path, String text, long modified) throws IOException {
        final File f = new File(device, path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        f.setLastModified(modified);
    }

    private static boolean has(File device, String path) {
        return new File(device, path).isFile();
    }

    private static String read(File device, String path) throws IOException {
        return new String(Files.readAllBytes(new File(device, path).toPath()), StandardCharsets.UTF_8);
    }

    private static String ai(int i) {
        return "ai/Book" + i + ".epub.json";
    }

    private static String assist(int i) {
        return "ai/assist/Book" + i + ".epub.json";
    }

    /** 15 books of AI results and the reader's marks and position, on both devices and the server. */
    private void library() throws IOException {
        for (int i = 0; i < 15; i++) {
            write(phone, ai(i), "{\"updated\":" + OLD + "}", OLD);
            write(phone, assist(i), "{\"xray:1\":{\"t\":" + OLD + "}}", OLD);
        }
        write(phone, "marks/Book0.epub.json", "{\"m1\":{\"t\":" + OLD + "}}", OLD);
        write(phone, "app-Progress.json", "{\"Book0.epub\":{\"t\":" + OLD + "}}", OLD);
        fullSync(phone);
        fullSync(tablet);
        assertTrue(has(tablet, ai(3)));
    }

    /** What ClearAi.askAll does on the phone, then its sync. */
    private void clearAllOnPhone() throws IOException {
        AiClears.note(phone, AiClears.ALL, CLEAR);
        new File(phone, AiClears.FILE).setLastModified(CLEAR);
        for (int i = 0; i < 15; i++) {
            assertTrue(new File(phone, ai(i)).delete());
            assertTrue(new File(phone, assist(i)).delete());
        }
        remote.clock = CLEAR + 1000;
        fullSync(phone);
    }

    @Test
    public void clearOfEveryBookStaysClearedOnTheOtherDevice() throws IOException {
        library();
        clearAllOnPhone();
        for (int i = 0; i < 15; i++) {
            assertNull(remote.get("profile.Yggdrasil/" + ai(i)));
            assertNull(remote.get("profile.Yggdrasil/" + assist(i)));
        }
        // the tablet would have taken 30 missing files for a server that lost them and sent them back
        final FolderSync.Result tablet1 = fullSync(tablet);
        assertEquals(0, tablet1.uploaded);
        for (int i = 0; i < 15; i++) {
            assertFalse(has(tablet, ai(i)));
            assertFalse(has(tablet, assist(i)));
            assertNull(remote.get("profile.Yggdrasil/" + ai(i)));
        }
        assertTrue("the reader's own marks stay", has(tablet, "marks/Book0.epub.json"));
        assertTrue(remote.get("profile.Yggdrasil/marks/Book0.epub.json") != null);
        assertTrue(has(tablet, "app-Progress.json"));
        // and nothing comes back later either
        assertEquals(0, fullSync(tablet).uploaded);
        assertEquals(0, fullSync(phone).downloaded);
        assertFalse(has(phone, ai(1)));
    }

    @Test
    public void resultsMadeAfterTheClearSync() throws IOException {
        library();
        clearAllOnPhone();
        fullSync(tablet);
        // the tablet makes a new X-ray after the clear
        write(tablet, assist(2), "{\"xray:9\":{\"t\":" + (CLEAR + 5000) + "}}", CLEAR + 5000);
        write(tablet, ai(2), "{\"updated\":" + (CLEAR + 5000) + ",\"summaries\":[{\"key\":\"c1\",\"time\":" + (CLEAR + 5000) + "}]}", CLEAR + 5000);
        fullSync(tablet);
        fullSync(phone);
        assertTrue(has(phone, assist(2)));
        assertTrue(read(phone, assist(2)).contains("xray:9"));
        assertTrue(has(phone, ai(2)));
    }

    @Test
    public void aDeviceThatWroteToAnOldFileSendsOnlyTheNewItems() throws Exception {
        library();
        clearAllOnPhone();
        // away during the clear, the tablet added an item to a cleared book's file
        write(tablet, assist(4), "{\"xray:1\":{\"t\":" + OLD + "},\"xray:2\":{\"t\":" + (CLEAR + 9000) + "}}", CLEAR + 9000);
        fullSync(tablet);
        final JSONObject server = new JSONObject(remote.get("profile.Yggdrasil/" + assist(4)));
        assertFalse("the old item stays cleared", server.has("xray:1"));
        assertTrue(server.has("xray:2"));
        assertFalse(new JSONObject(read(tablet, assist(4))).has("xray:1"));
    }

    @Test
    public void anOldCopySentByAnOlderAppIsDeletedAgain() throws IOException {
        library();
        clearAllOnPhone();
        fullSync(tablet);
        // a device on an older version (no list of clears) sends its old copy after the clear
        remote.put("profile.Yggdrasil/" + ai(6), "{\"updated\":" + OLD + "}");
        remote.put("profile.Yggdrasil/" + assist(6), "{\"xray:1\":{\"t\":" + OLD + "}}");
        final FolderSync.Result result = fullSync(tablet);
        assertEquals(0, result.downloaded);
        assertFalse(has(tablet, ai(6)));
        assertNull(remote.get("profile.Yggdrasil/" + ai(6)));
        assertNull(remote.get("profile.Yggdrasil/" + assist(6)));
    }

    @Test
    public void oneBookClearedLeavesTheOthers() throws IOException {
        library();
        AiClears.note(phone, "Book1.epub.json", CLEAR);
        assertTrue(new File(phone, ai(1)).delete());
        assertTrue(new File(phone, assist(1)).delete());
        remote.clock = CLEAR + 1000;
        // ClearAi deletes the server's copies itself (deletePaths) and sends the list
        plain(phone).deletePaths(java.util.Arrays.asList(ai(1), assist(1)));
        plain(phone).syncPaths(Collections.singletonList(AiClears.FILE));
        // the tablet changed the book's AI file while away: newer than the last sync, older than the clear
        write(tablet, ai(1), "{\"updated\":" + (OLD + 5) + ",\"goal\":\"x\"}", OLD + 99_000);
        fullSync(tablet);
        assertFalse(has(tablet, ai(1)));
        assertNull(remote.get("profile.Yggdrasil/" + ai(1)));
        assertTrue(has(tablet, ai(2)));
        assertTrue(remote.get("profile.Yggdrasil/" + ai(2)) != null);
    }

    @Test
    public void aSummaryAddedToAnOldFileBringsBackNoClearedOne() throws Exception {
        write(phone, ai(5), "{\"updated\":" + OLD + ",\"summaries\":[{\"key\":\"c1\",\"time\":" + OLD + "}]}", OLD);
        library2();
        clearAllOnPhone();
        // the tablet, before it heard of the clear, made summary c2 on top of its old file
        write(tablet, ai(5), "{\"updated\":" + (CLEAR + 7000) + ",\"summaries\":[{\"key\":\"c1\",\"time\":" + OLD
                + "},{\"key\":\"c2\",\"time\":" + (CLEAR + 7000) + "}]}", CLEAR + 7000);
        fullSync(tablet);
        fullSync(phone);
        for (String text : new String[]{read(tablet, ai(5)), read(phone, ai(5)), remote.get("profile.Yggdrasil/" + ai(5))}) {
            final JSONObject o = new JSONObject(text);
            assertEquals(1, o.getJSONArray("summaries").length());
            assertEquals("c2", o.getJSONArray("summaries").getJSONObject(0).getString("key"));
        }
    }

    /** {@link #library} after a file of the test was written on the phone. */
    private void library2() throws IOException {
        for (int i = 0; i < 15; i++) {
            if (i != 5) {
                write(phone, ai(i), "{\"updated\":" + OLD + "}", OLD);
            }
            write(phone, assist(i), "{\"xray:1\":{\"t\":" + OLD + "}}", OLD);
        }
        fullSync(phone);
        fullSync(tablet);
    }

    @Test
    public void aClearMadeOfflineKeepsWhatAnotherDeviceAddedMeanwhile() throws Exception {
        library();
        // the phone clears book 3 with the server out of reach: its copies are marked to be deleted
        AiClears.note(phone, "Book3.epub.json", CLEAR);
        remote.offline = true;
        plain(phone).deletePaths(java.util.Arrays.asList(ai(3), assist(3)));
        remote.offline = false;
        remote.clock = CLEAR + 1000;
        // meanwhile the tablet, which has not heard of the clear, adds an X-ray chapter
        write(tablet, assist(3), "{\"xray:1\":{\"t\":" + OLD + "},\"xray:7\":{\"t\":" + (CLEAR + 3000) + "}}", CLEAR + 3000);
        plain(tablet).syncPaths(Collections.singletonList(assist(3)));
        fullSync(phone);
        fullSync(tablet);
        for (String text : new String[]{read(phone, assist(3)), read(tablet, assist(3)), remote.get("profile.Yggdrasil/" + assist(3))}) {
            final JSONObject o = new JSONObject(text);
            assertTrue(o.has("xray:7"));
            assertFalse(o.has("xray:1"));
        }
        assertFalse(has(phone, ai(3)));
        assertNull(remote.get("profile.Yggdrasil/" + ai(3)));
    }

    @Test
    public void aCopyCheckedOnceIsNotReadAgainUntilTheClearsChange() throws IOException {
        library();
        clearAllOnPhone();
        write(tablet, assist(2), "{\"xray:9\":{\"t\":" + (CLEAR + 5000) + "}}", CLEAR + 5000);
        fullSync(tablet);
        // an old item slipped into the file without changing its time or size is not looked for...
        final int size = read(tablet, assist(2)).length();
        String same = "{\"x\":{\"t\":" + OLD + ",\"p\":\"\"}}";
        same = same.replace("\"\"}}", "\"" + new String(new char[size - same.length()]).replace('\0', 'x') + "\"}}");
        assertEquals(size, same.length());
        write(tablet, assist(2), same, CLEAR + 5000);
        new File(tablet, assist(2)).setLastModified(new File(tablet, assist(2)).lastModified());
        fullSync(tablet);
        assertTrue(read(tablet, assist(2)).contains("\"x\""));
        // ...until a new clear: then every copy is read once
        AiClears.note(tablet, "Other.epub.json", CLEAR + 9000);
        fullSync(tablet);
        assertFalse(has(tablet, assist(2)));
    }

    @Test
    public void theReadersLensOutlivesAClearOfEverything() throws Exception {
        final String library = "ai/assist/@library.json";
        write(phone, library, "{\"lens:profile\":{\"t\":" + OLD + ",\"job\":\"nurse\"},\"review:link:a\":{\"t\":" + OLD + "}}", OLD);
        fullSync(phone);
        fullSync(tablet);
        AiClears.note(phone, AiClears.ALL, CLEAR);
        // ClearAi.deleteAllHere keeps the settings in the library file
        write(phone, library, AiClears.keep(library, read(phone, library), CLEAR), CLEAR + 10);
        remote.clock = CLEAR + 1000;
        fullSync(phone);
        fullSync(tablet);
        for (String text : new String[]{read(tablet, library), remote.get("profile.Yggdrasil/" + library)}) {
            final JSONObject o = new JSONObject(text);
            assertTrue(o.has("lens:profile"));
            assertFalse(o.has("review:link:a"));
        }
    }
}
