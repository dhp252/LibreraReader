package com.foobnix.webdav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class WebDavUploadPlanTest {

    private static final List<String> FOLDER = Arrays.asList("Dune.epub", "Notes.pdf");

    /** "0:Dune.epub 1:New.pdf!" — index:name, "!" for a file that replaces one. */
    private static String targets(List<String> picked, int choice) {
        final List<WebDavUploadPlan.Item> items = WebDavUploadPlan.plan(picked, FOLDER);
        final StringBuilder sb = new StringBuilder();
        for (WebDavUploadPlan.Target t : WebDavUploadPlan.targets(items, choice, FOLDER)) {
            sb.append(t.index).append(':').append(t.name).append(t.replaces ? "!" : "").append(' ');
        }
        return sb.toString().trim();
    }

    @Test
    public void aNewNameGoesUpAsItIs() {
        final List<WebDavUploadPlan.Item> items = WebDavUploadPlan.plan(Arrays.asList("New.pdf"), FOLDER);
        assertFalse(items.get(0).clash);
        assertFalse(items.get(0).refused);
        assertFalse(WebDavUploadPlan.hasClash(items));
        assertEquals("0:New.pdf", targets(Arrays.asList("New.pdf"), WebDavUploadPlan.SKIP));
    }

    @Test
    public void aNameTheFolderHoldsIsAClashWhateverItsCase() {
        final List<WebDavUploadPlan.Item> items = WebDavUploadPlan.plan(Arrays.asList("dune.EPUB", "New.pdf"), FOLDER);
        assertTrue(items.get(0).clash);
        assertFalse(items.get(1).clash);
        assertTrue(WebDavUploadPlan.hasClash(items));
    }

    @Test
    public void replaceKeepsTheNameAndSaysSo() {
        assertEquals("0:Dune.epub! 1:New.pdf", targets(Arrays.asList("Dune.epub", "New.pdf"), WebDavUploadPlan.REPLACE));
    }

    @Test
    public void keepBothNumbersTheNewFile() {
        assertEquals("0:Dune (2).epub 1:New.pdf", targets(Arrays.asList("Dune.epub", "New.pdf"), WebDavUploadPlan.KEEP_BOTH));
    }

    @Test
    public void skipLeavesTheClashingFileOut() {
        assertEquals("1:New.pdf", targets(Arrays.asList("Dune.epub", "New.pdf"), WebDavUploadPlan.SKIP));
    }

    @Test
    public void twoPickedFilesOfOneNameNeverReplaceEachOther() {
        // even with Replace: the second would overwrite the first one just uploaded
        assertEquals("0:New.pdf 1:New (2).pdf", targets(Arrays.asList("New.pdf", "New.pdf"), WebDavUploadPlan.REPLACE));
        assertEquals("0:Dune.epub! 1:Dune (2).epub", targets(Arrays.asList("Dune.epub", "Dune.epub"), WebDavUploadPlan.REPLACE));
    }

    @Test
    public void theFreeNumberSkipsNamesAlreadyTaken() {
        assertEquals("Dune (4).epub", WebDavUploadPlan.free("Dune.epub",
                new HashSet<>(Arrays.asList("dune.epub", "dune (2).epub", "dune (3).epub"))));
        assertEquals("README (2)", WebDavUploadPlan.free("README", new HashSet<>(Collections.singleton("readme"))));
        assertEquals("book.fb2 (2).zip", WebDavUploadPlan.free("book.fb2.zip", new HashSet<String>()));
    }

    @Test
    public void namesTheSyncNeverCarriesAreRefused() {
        final List<WebDavUploadPlan.Item> items = WebDavUploadPlan.plan(
                Arrays.asList(".hidden.pdf", "half.part", "draft.tmp", null, "  ", "ok.pdf"), FOLDER);
        for (int i = 0; i < 5; i++) {
            assertTrue("item " + i, items.get(i).refused);
        }
        assertFalse(items.get(5).refused);
        assertEquals("5:ok.pdf", targets(Arrays.asList(".hidden.pdf", "half.part", "draft.tmp", null, "  ", "ok.pdf"),
                WebDavUploadPlan.REPLACE));
    }

    @Test
    public void aPickedNameIsCleanedToAFileName() {
        assertEquals("Dune.epub", WebDavUploadPlan.clean("  Dune.epub "));
        assertEquals("Dune.epub", WebDavUploadPlan.clean("primary:Download/Dune.epub"));
        assertEquals("Dune.epub", WebDavUploadPlan.clean("C:\\Books\\Dune.epub"));
        assertEquals("What_ A _book_.pdf", WebDavUploadPlan.clean("What? A \"book\".pdf"));
        assertNull(WebDavUploadPlan.clean("folder/"));
        assertNull(WebDavUploadPlan.clean(null));
    }

    @Test
    public void aCleanedNameIsWhatClashes() {
        final List<WebDavUploadPlan.Item> items = WebDavUploadPlan.plan(Arrays.asList("Download/Notes.pdf"), FOLDER);
        assertEquals("Notes.pdf", items.get(0).name);
        assertTrue(items.get(0).clash);
    }
}
