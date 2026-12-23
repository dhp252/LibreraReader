package com.foobnix.model;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StoragePathsTest {

    private static final String OLD = "/storage/emulated/0/" + OldNames.FOLDER;
    private static final String NEW = "/storage/emulated/0/Yggdrasil";

    @Test
    public void decideRenamesOnlyWhenTheNewFolderIsFree() {
        assertEquals(StoragePaths.Move.RENAME, StoragePaths.decide(true, false));
        assertEquals(StoragePaths.Move.KEEP_OLD, StoragePaths.decide(true, true));
        assertEquals(StoragePaths.Move.REWRITE_ONLY, StoragePaths.decide(false, false));
        assertEquals(StoragePaths.Move.REWRITE_ONLY, StoragePaths.decide(false, true));
    }

    @Test
    public void rewriteMovesTheRootAndWhatIsBelowIt() {
        assertEquals(NEW, StoragePaths.rewrite(OLD, OLD, NEW));
        assertEquals(NEW + "/Books/a.epub", StoragePaths.rewrite(OLD + "/Books/a.epub", OLD, NEW));
        assertEquals(NEW + "/Fonts", StoragePaths.rewrite(OLD + "/Fonts", OLD, NEW));
    }

    @Test
    public void rewriteLeavesPathsTheUserChoseElsewhere() {
        assertEquals("/storage/emulated/0/Books", StoragePaths.rewrite("/storage/emulated/0/Books", OLD, NEW));
        assertEquals(OLD + "Books/x", StoragePaths.rewrite(OLD + "Books/x", OLD, NEW));
        assertEquals("/sdcard/" + OldNames.FOLDER + "/x", StoragePaths.rewrite("/sdcard/" + OldNames.FOLDER + "/x", OLD, NEW));
        assertEquals("", StoragePaths.rewrite("", OLD, NEW));
        assertNull(StoragePaths.rewrite(null, OLD, NEW));
    }

    @Test
    public void rewriteTextChangesEveryPathUnderTheRootOnly() {
        final String json = "{\"cachePath\":\"" + OLD + "/Cache\",\"fontFolder\":\"" + OLD + "/Fonts\","
                + "\"dirLastPath\":\"" + OLD + "\",\"other\":\"" + OLD + "2/x\",\"txt\":\"" + OLD + ".txt\","
                + "\"search\":\"[\\\"" + OLD + "\\\",\\\"/storage/emulated/0/Download\\\"]\"}";
        final String out = StoragePaths.rewriteText(json, OLD, NEW);
        assertTrue(out.contains("\"cachePath\":\"" + NEW + "/Cache\""));
        assertTrue(out.contains("\"fontFolder\":\"" + NEW + "/Fonts\""));
        assertTrue(out.contains("\"dirLastPath\":\"" + NEW + "\""));
        assertTrue(out.contains("[\\\"" + NEW + "\\\""));
        assertTrue(out.contains(OLD + "2/x"));
        assertTrue(out.contains(OLD + ".txt"));
        assertTrue(out.contains("/storage/emulated/0/Download"));
    }

    @Test
    public void rewriteTextFindsEscapedSlashes() {
        final String json = "{\"p\":\"\\/storage\\/emulated\\/0\\/" + OldNames.FOLDER + "\\/Books\\/a.pdf\"}";
        assertEquals("{\"p\":\"\\/storage\\/emulated\\/0\\/Yggdrasil\\/Books\\/a.pdf\"}",
                StoragePaths.rewriteText(json, OLD, NEW));
    }

    @Test
    public void rewriteTextHandlesRelativeStoragePaths() {
        final String line = "internal-storage:/" + OldNames.FOLDER + "/Books/a.epub\ninternal-storage:/Download/" + OldNames.FOLDER + "/b.epub\n"
                + "internal-storage:/" + OldNames.FOLDER + "X/c.epub";
        final String out = StoragePaths.rewriteText(line, "internal-storage:/" + OldNames.FOLDER, "internal-storage:/Yggdrasil");
        assertEquals("internal-storage:/Yggdrasil/Books/a.epub\ninternal-storage:/Download/" + OldNames.FOLDER + "/b.epub\n"
                + "internal-storage:/" + OldNames.FOLDER + "X/c.epub", out);
        final String downloads = StoragePaths.rewriteText(out, "internal-storage:/Download/" + OldNames.FOLDER,
                "internal-storage:/Download/Yggdrasil");
        assertTrue(downloads.contains("internal-storage:/Download/Yggdrasil/b.epub"));
    }

    @Test
    public void rewriteTextKeepsTheCloudFolderNames() {
        final String dl = "/storage/emulated/0/Download/" + OldNames.FOLDER;
        final String json = "{\"syncDropboxPath\":\"" + dl + "/Books-Dropbox\"}";
        assertEquals("{\"syncDropboxPath\":\"/storage/emulated/0/Download/Yggdrasil/Books-Dropbox\"}",
                StoragePaths.rewriteText(json, dl, "/storage/emulated/0/Download/Yggdrasil"));
    }

    @Test
    public void rewriteTextWithoutMatchesIsTheSameText() {
        final String json = "{\"a\":\"/storage/emulated/0/Books\"}";
        assertEquals(json, StoragePaths.rewriteText(json, OLD, NEW));
        assertNull(StoragePaths.rewriteText(null, OLD, NEW));
    }

    private static StoragePaths.Found found(String root, String name, long lastUsed, int data) {
        return new StoragePaths.Found(root, name, lastUsed, data);
    }

    @Test
    public void pickTakesTheOneUsedLast() {
        assertEquals("Work", StoragePaths.pick(Arrays.asList(
                found(NEW, "Main", 10, 1), found(NEW, "Work", 30, 1), found(NEW, "Kids", 20, 1))).name);
    }

    @Test
    public void pickPrefersAProfileWithDataOverAnEmptyNewerOne() {
        // a reinstall made an empty "Yggdrasil" profile; the AI results sit in the old folder's one
        final StoragePaths.Found pick = StoragePaths.pick(Arrays.asList(
                found(NEW, "Yggdrasil", 500, 0), found(OLD, "Main", 100, 12)));
        assertEquals("Main", pick.name);
        assertEquals(OLD, pick.root);
        // the same when the profile with data came from the server and this device never used it
        assertEquals("Main", StoragePaths.pick(Arrays.asList(
                found(NEW, "Yggdrasil", 500, 0), found(NEW, "Main", 0, 3))).name);
    }

    @Test
    public void fullerIsTheOtherProfileWithMoreDataThanTheOneInUse() {
        // a new device: it used only "Yggdrasil", the sync brought "Main" with the reader's data
        assertEquals("Main", StoragePaths.fuller(Arrays.asList(found(NEW, "Yggdrasil", 9, 0), found(NEW, "Main", 0, 40)),
                "Yggdrasil").name);
        // a page read here, or a little data under the same name on the server, changes nothing
        assertEquals("Main", StoragePaths.fuller(Arrays.asList(found(NEW, "Yggdrasil", 9, 3), found(NEW, "Main", 0, 40)),
                "Yggdrasil").name);
        // of several, the fullest
        assertEquals("C", StoragePaths.fuller(Arrays.asList(found(NEW, "A", 9, 1), found(NEW, "B", 0, 5), found(NEW, "C", 0, 7)),
                "A").name);
        assertEquals("B", StoragePaths.fuller(Arrays.asList(found(NEW, "A", 9, 1), found(NEW, "C", 0, 5), found(NEW, "B", 0, 5)),
                "A").name);
    }

    @Test
    public void fullerIsNullWhenTheProfileInUseHoldsAsMuchAsAnyOther() {
        assertNull(StoragePaths.fuller(Arrays.asList(found(NEW, "Main", 9, 40), found(NEW, "Yggdrasil", 0, 3)), "Main"));
        assertNull(StoragePaths.fuller(Arrays.asList(found(NEW, "A", 9, 5), found(NEW, "B", 0, 5)), "A"));
        assertNull(StoragePaths.fuller(Arrays.asList(found(NEW, "A", 9, 0), found(NEW, "B", 0, 0)), "A"));
        assertNull(StoragePaths.fuller(Arrays.asList(found(NEW, "A", 9, 0)), "A"));
        assertNull(StoragePaths.fuller(java.util.Collections.<StoragePaths.Found>emptyList(), "A"));
    }

    @Test
    public void offerIsTheFullerProfileUnlessTheReaderChoseTheOneInUseOrSaidNo() {
        final java.util.List<StoragePaths.Found> found =
                Arrays.asList(found(NEW, "Yggdrasil", 9, 0), found(NEW, "Main", 0, 40));
        // the app picked "Yggdrasil" on a new device: offered
        assertEquals("Main", StoragePaths.offer(found, "Yggdrasil", "", "").name);
        // an earlier choice of another profile does not count for this one
        assertEquals("Main", StoragePaths.offer(found, "Yggdrasil", "Other", "").name);
        // the reader made "Yggdrasil" and switched to it: an emptier profile on purpose
        assertNull(StoragePaths.offer(found, "Yggdrasil", "Yggdrasil", ""));
        // offered before and kept away from
        assertNull(StoragePaths.offer(found, "Yggdrasil", "", "Main"));
        // nothing fuller, nothing in use
        assertNull(StoragePaths.offer(found, "Main", "", ""));
        assertNull(StoragePaths.offer(found, "", "", ""));
        assertNull(StoragePaths.offer(found, null, "", ""));
        assertEquals("Main", StoragePaths.offer(found, "Yggdrasil", null, null).name);
    }

    @Test
    public void pickWithoutDataStillTakesTheOneUsedLast() {
        assertEquals("B", StoragePaths.pick(Arrays.asList(found(NEW, "A", 1, 0), found(OLD, "B", 2, 0))).name);
    }

    @Test
    public void pickOnATieTakesMoreDataThenTheFirstRootThenTheFirstByName() {
        assertEquals("B", StoragePaths.pick(Arrays.asList(found(NEW, "A", 0, 1), found(NEW, "B", 0, 5))).name);
        assertEquals(NEW, StoragePaths.pick(Arrays.asList(found(NEW, "A", 0, 1), found(OLD, "A", 0, 1))).root);
        assertEquals("kids", StoragePaths.pick(Arrays.asList(found(NEW, "Main", 0, 0), found(NEW, "kids", 0, 0))).name);
        assertEquals("Only", StoragePaths.pick(Collections.singletonList(found(NEW, "Only", 0, 0))).name);
        assertNull(StoragePaths.pick(Collections.<StoragePaths.Found>emptyList()));
    }

    @Test
    public void userDataCountsResultsAndNonEmptyLists() throws Exception {
        final File profile = Files.createTempDirectory("profile.").toFile();
        assertEquals(0, StoragePaths.userData(profile));
        write(new File(profile, "app-Progress.json"), "{}");
        write(new File(profile, "app-Bookmarks.json"), "{\n}");
        assertEquals(0, StoragePaths.userData(profile));
        new File(profile, "ai").mkdirs();
        new File(profile, "assist").mkdirs();
        write(new File(profile, "ai/Book.json"), "{\"kinds\":{\"summary\":\"text\"}}");
        write(new File(profile, "assist/Book.json"), "{\"recall\":[1,2,3]}");
        write(new File(profile, "ai/Book.json.tmp"), "{\"partial\":true,\"x\":1}");
        write(new File(profile, "app-Recent.json"), "[\"/storage/emulated/0/Books/a.epub\"]");
        assertEquals(3, StoragePaths.userData(profile));
        // since 2026-12-07 the second kind is under ai/; a folder there is not a result
        new File(profile, "ai/assist").mkdirs();
        write(new File(profile, "ai/assist/Other.json"), "{\"recall\":[1,2,3]}");
        assertEquals(4, StoragePaths.userData(profile));
        // Study previews and book maps count too, in their new place and their old one
        new File(profile, "ai/study").mkdirs();
        new File(profile, "ai/map").mkdirs();
        new File(profile, "study").mkdirs();
        new File(profile, "map").mkdirs();
        write(new File(profile, "ai/study/Book.json"), "{\"preview\":\"text\"}");
        write(new File(profile, "ai/map/Book.json"), "{\"parts\":[1,2,3]}");
        assertEquals(6, StoragePaths.userData(profile));
        write(new File(profile, "study/Old.json"), "{\"preview\":\"text\"}");
        write(new File(profile, "map/Old.json"), "{\"parts\":[1,2,3]}");
        assertEquals(8, StoragePaths.userData(profile));
        assertEquals(0, StoragePaths.userData(new File(profile, "missing")));
    }

    private static void write(File file, String text) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    public void deviceOnlyPaths() {
        assertTrue(StoragePaths.isDeviceOnly("/profile.A/.local/secrets.json"));
        assertTrue(StoragePaths.isDeviceOnly("profile.A/.local"));
        assertTrue(StoragePaths.isDeviceOnly(".local/secrets.json"));
        assertTrue(StoragePaths.isDeviceOnly("/thumbnails/a.pdf.jpg"));
        assertTrue(StoragePaths.isDeviceOnly("thumbnails"));
        assertFalse(StoragePaths.isDeviceOnly("/profile.A/app-Recent.json"));
        assertFalse(StoragePaths.isDeviceOnly("/Books/thumbnails/a.pdf"));
        assertFalse(StoragePaths.isDeviceOnly("/profile.A/.localish/x"));
        assertFalse(StoragePaths.isDeviceOnly(null));
    }

    @Test
    public void thumbnailNames() {
        assertEquals("b.pdf.jpg", StoragePaths.thumbnailName("b.pdf"));
        assertEquals("b.pdf.jpg", StoragePaths.thumbnailName("/storage/emulated/0/Yggdrasil/Books/a/b.pdf"));
        assertEquals("b.pdf.jpg", StoragePaths.thumbnailName("Books/a/b.pdf"));
        assertEquals("a_b.epub.jpg", StoragePaths.thumbnailName("a:b.epub"));
        assertEquals("_hidden.pdf.jpg", StoragePaths.thumbnailName(".hidden.pdf"));
        assertNull(StoragePaths.thumbnailName(""));
        assertNull(StoragePaths.thumbnailName("/dir/"));
        assertNull(StoragePaths.thumbnailName(null));
    }

    @Test
    public void longThumbnailNamesAreCutAndStayApart() {
        final StringBuilder a = new StringBuilder();
        for (int i = 0; i < 250; i++) {
            a.append('x');
        }
        final String one = StoragePaths.thumbnailName(a + "1.pdf");
        final String two = StoragePaths.thumbnailName(a + "2.pdf");
        assertTrue(one.length() < 200);
        assertTrue(one.endsWith(".jpg"));
        assertFalse(one.equals(two));
    }

    @Test
    public void onlyTheTwoBuiltInStylesAreRenamed() {
        assertEquals("app-Yggdrasil.css", OldNames.css("app-Librera.css"));
        assertEquals("app-Yggdrasil-Tables.css", OldNames.css("app-Librera-Tables.css"));
        assertEquals("app-Librera-2.css", OldNames.css("app-Librera-2.css"));
        assertEquals("mine.css", OldNames.css("mine.css"));
    }

    @Test
    public void theFirstProfileOfAnOlderInstallIsCalledAfterTheApp() {
        assertEquals("Yggdrasil", OldNames.profile("Librera", Arrays.asList("Librera", "work")));
        assertEquals("work", OldNames.profile("work", Arrays.asList("Librera", "work")));
        // a new device made its own before the older one arrived from the server
        assertEquals("Yggdrasil", OldNames.profile("Librera", Arrays.asList("Librera", "Yggdrasil")));
        assertEquals("Yggdrasil 2", OldNames.profile("Yggdrasil", Arrays.asList("Librera", "Yggdrasil")));
        assertEquals("Yggdrasil", OldNames.profile("Yggdrasil", Collections.singletonList("Yggdrasil")));
    }
}
