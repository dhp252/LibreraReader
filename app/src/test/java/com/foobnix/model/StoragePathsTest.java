package com.foobnix.model;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StoragePathsTest {

    private static final String OLD = "/storage/emulated/0/Librera";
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
        assertEquals("/sdcard/Librera/x", StoragePaths.rewrite("/sdcard/Librera/x", OLD, NEW));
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
        final String json = "{\"p\":\"\\/storage\\/emulated\\/0\\/Librera\\/Books\\/a.pdf\"}";
        assertEquals("{\"p\":\"\\/storage\\/emulated\\/0\\/Yggdrasil\\/Books\\/a.pdf\"}",
                StoragePaths.rewriteText(json, OLD, NEW));
    }

    @Test
    public void rewriteTextHandlesRelativeStoragePaths() {
        final String line = "internal-storage:/Librera/Books/a.epub\ninternal-storage:/Download/Librera/b.epub\n"
                + "internal-storage:/LibreraX/c.epub";
        final String out = StoragePaths.rewriteText(line, "internal-storage:/Librera", "internal-storage:/Yggdrasil");
        assertEquals("internal-storage:/Yggdrasil/Books/a.epub\ninternal-storage:/Download/Librera/b.epub\n"
                + "internal-storage:/LibreraX/c.epub", out);
        final String downloads = StoragePaths.rewriteText(out, "internal-storage:/Download/Librera",
                "internal-storage:/Download/Yggdrasil");
        assertTrue(downloads.contains("internal-storage:/Download/Yggdrasil/b.epub"));
    }

    @Test
    public void rewriteTextKeepsTheCloudFolderNames() {
        final String dl = "/storage/emulated/0/Download/Librera";
        final String json = "{\"syncDropboxPath\":\"" + dl + "/Librera.Cloud-Dropbox\"}";
        assertEquals("{\"syncDropboxPath\":\"/storage/emulated/0/Download/Yggdrasil/Librera.Cloud-Dropbox\"}",
                StoragePaths.rewriteText(json, dl, "/storage/emulated/0/Download/Yggdrasil"));
    }

    @Test
    public void rewriteTextWithoutMatchesIsTheSameText() {
        final String json = "{\"a\":\"/storage/emulated/0/Books\"}";
        assertEquals(json, StoragePaths.rewriteText(json, OLD, NEW));
        assertNull(StoragePaths.rewriteText(null, OLD, NEW));
    }

    @Test
    public void pickProfileTakesTheOneUsedLast() {
        assertEquals("Work", StoragePaths.pickProfile(Arrays.asList("Librera", "Work", "Kids"), Arrays.asList(10L, 30L, 20L)));
    }

    @Test
    public void pickProfileOnATieTakesTheFirstByName() {
        assertEquals("kids", StoragePaths.pickProfile(Arrays.asList("Librera", "kids"), Arrays.asList(0L, 0L)));
        assertEquals("Only", StoragePaths.pickProfile(Collections.singletonList("Only"), null));
        assertNull(StoragePaths.pickProfile(Collections.<String>emptyList(), null));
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
}
