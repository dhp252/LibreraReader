package com.foobnix.webdav;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FolderSyncTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File local;
    private File stateFile;
    private FakeRemote remote;

    /** A server in memory: path -> content, ETag and modified time. */
    static class FakeRemote implements FolderSync.Remote {
        static class Item {
            byte[] data;
            String etag;
            long modified;
        }

        final Map<String, Item> files = new TreeMap<>();
        int etags;
        long clock = 1_000_000;
        /** So many downloads break off. */
        int failDownloads;

        void put(String path, String content) {
            final Item item = new Item();
            item.data = content.getBytes(StandardCharsets.UTF_8);
            item.etag = "\"" + (++etags) + "\"";
            item.modified = clock += 1000;
            files.put(path, item);
        }

        String get(String path) {
            final Item item = files.get(path);
            return item == null ? null : new String(item.data, StandardCharsets.UTF_8);
        }

        @Override
        public List<WebDavClient.Entry> listRecursive(String folder) {
            final List<WebDavClient.Entry> list = new ArrayList<>();
            for (Map.Entry<String, Item> e : files.entrySet()) {
                if (folder.isEmpty() || e.getKey().startsWith(folder + "/")) {
                    list.add(entry(e.getKey(), e.getValue()));
                }
            }
            return list;
        }

        /** The server cannot be reached: asking about a file or deleting one fails. */
        boolean offline;
        /** The server answers every question about a file with this HTTP error. */
        int statError;
        /** How often a single file was asked about. */
        int stats;

        @Override
        public WebDavClient.Entry stat(String path) throws IOException {
            stats++;
            if (offline) {
                throw new IOException("offline");
            }
            if (statError != 0) {
                throw new WebDavClient.WebDavException(statError, "PROPFIND " + path);
            }
            final Item item = files.get(path);
            return item == null ? null : entry(path, item);
        }

        @Override
        public void download(String path, File target) throws IOException {
            if (beforeDownload != null) {
                final Runnable here = beforeDownload;
                beforeDownload = null;
                here.run();
            }
            if (failDownloads > 0) {
                failDownloads--;
                throw new IOException("connection reset");
            }
            target.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(files.get(path).data);
            }
        }

        /** Runs before the next upload: another device writing in between. */
        Runnable beforeUpload;
        /** Runs before the next download: this device writing the file in between. */
        Runnable beforeDownload;
        /** A server that refuses every condition, even a matching one. */
        boolean refusesConditions;
        int refused;

        @Override
        public void upload(File source, String path, String ifMatch) throws IOException {
            if (beforeUpload != null) {
                final Runnable other = beforeUpload;
                beforeUpload = null;
                other.run();
            }
            if (ifMatch != null) {
                final Item item = files.get(path);
                final boolean ok = NO_FILE.equals(ifMatch) ? item == null : item != null && item.etag.equals(ifMatch);
                if (!ok || refusesConditions) {
                    refused++;
                    throw new WebDavClient.WebDavException(WebDavClient.PRECONDITION_FAILED, "PUT " + path);
                }
            }
            put(path, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
        }

        @Override
        public void delete(String path) throws IOException {
            if (offline) {
                throw new IOException("offline");
            }
            files.remove(path);
        }

        private static WebDavClient.Entry entry(String path, Item item) {
            return new WebDavClient.Entry(path, false, item.data.length, item.modified, item.etag);
        }
    }

    @Before
    public void setUp() throws IOException {
        local = tmp.newFolder("local");
        stateFile = new File(tmp.getRoot(), "state.txt");
        remote = new FakeRemote();
    }

    private FolderSync sync(FolderSync.Mode mode) {
        return new FolderSync(remote, local, "Yggdrasil", stateFile, mode, null);
    }

    private File write(String path, String content, long modified) throws IOException {
        final File file = new File(local, path);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        file.setLastModified(modified);
        return file;
    }

    private String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(local, path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void firstSyncUploadsAndSecondDoesNothing() throws IOException {
        write("profile.Yggdrasil/pixel/app-Progress.json", "{p:1}", 10_000);
        write("profile.Yggdrasil/pixel/app-Bookmarks.json", "{b:1}", 10_000);

        FolderSync.Result first = sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(2, first.uploaded);
        assertEquals("{p:1}", remote.get("Yggdrasil/profile.Yggdrasil/pixel/app-Progress.json"));

        FolderSync.Result second = sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(0, second.uploaded + second.downloaded + second.deletedLocal + second.deletedRemote);
    }

    @Test
    public void changesTravelBothWays() throws IOException {
        write("a.json", "{v:1}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();

        remote.put("Yggdrasil/a.json", "{v:2 remote}");
        FolderSync.Result down = sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(1, down.downloaded);
        assertEquals("{v:2 remote}", read("a.json"));

        write("a.json", "{v:3 local!}", 99_000_000);
        FolderSync.Result up = sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(1, up.uploaded);
        assertEquals("{v:3 local!}", remote.get("Yggdrasil/a.json"));
    }

    @Test
    public void deletionsTravelBothWaysInMirrorMode() throws IOException {
        write("a.json", "{a}", 10_000);
        write("b.json", "{b}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();

        remote.delete("Yggdrasil/a.json");
        assertTrue(new File(local, "b.json").delete());
        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).sync();

        assertEquals(1, result.deletedLocal);
        assertEquals(1, result.deletedRemote);
        assertFalse(new File(local, "a.json").exists());
        assertEquals(null, remote.get("Yggdrasil/b.json"));
    }

    @Test
    public void anEmptiedLocalFolderDoesNotEmptyTheServer() throws IOException {
        // a fresh install restored with the old sync state, or a moved or cleared Yggdrasil folder
        for (int i = 0; i < 12; i++) {
            write("profile.Yggdrasil/device.Pixel/file" + i + ".json", "{" + i + "}", 10_000);
        }
        sync(FolderSync.Mode.MIRROR).sync();
        for (File f : new File(local, "profile.Yggdrasil/device.Pixel").listFiles()) {
            assertTrue(f.delete());
        }

        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).sync();

        assertEquals(0, result.deletedRemote);
        assertEquals(12, result.keptOnServer);
        assertEquals(12, result.downloaded);
        assertEquals("{3}", remote.get("Yggdrasil/profile.Yggdrasil/device.Pixel/file3.json"));
        assertEquals("{3}", read("profile.Yggdrasil/device.Pixel/file3.json"));
    }

    @Test
    public void mostFilesGoneFromTheServerAreNotDeletedHere() throws IOException {
        for (int i = 0; i < 12; i++) {
            write("f" + i + ".json", "{" + i + "}", 10_000);
        }
        sync(FolderSync.Mode.MIRROR).sync();
        for (int i = 0; i < 11; i++) {
            remote.delete("Yggdrasil/f" + i + ".json");
        }

        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).sync();

        assertEquals(0, result.deletedLocal);
        assertEquals(11, result.keptHere);
        assertEquals(11, result.uploaded);
        assertEquals("{4}", remote.get("Yggdrasil/f4.json"));
    }

    @Test
    public void aServerFolderThatWasLostTakesNoAiResultsWithIt() throws IOException {
        for (int i = 0; i < 12; i++) {
            write("f" + i + ".json", "{" + i + "}", 10_000);
        }
        write("ai/assist/book.json", "{\"xray:c#0\":{\"t\":1},\"xray:c#1\":{\"t\":1}}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        // one result more, not sent yet, when the folder on the server is moved or emptied
        write("ai/assist/book.json", "{\"xray:c#0\":{\"t\":1},\"xray:c#1\":{\"t\":1},\"xray:c#2\":{\"t\":2}}", 20_000);
        remote.files.clear();

        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();

        for (String there : new String[]{read("ai/assist/book.json"), remote.get("Yggdrasil/ai/assist/book.json")}) {
            assertTrue(there, there.contains("c#0") && there.contains("c#1") && there.contains("c#2"));
        }
        assertEquals("{4}", remote.get("Yggdrasil/f4.json"));
    }

    @Test
    public void newServerFileIsDownloadedOnlyInMirrorMode() throws IOException {
        remote.put("Yggdrasil/new.json", "{n}");

        FolderSync.Result onDemand = sync(FolderSync.Mode.ON_DEMAND).sync();
        assertEquals(0, onDemand.downloaded);
        assertFalse(new File(local, "new.json").exists());

        FolderSync.Result mirror = sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(1, mirror.downloaded);
        assertEquals("{n}", read("new.json"));
    }

    @Test
    public void removedDownloadOnDemandKeepsTheServerFile() throws IOException {
        remote.put("Yggdrasil/Books/novel.epub", "EPUB");
        FolderSync books = sync(FolderSync.Mode.ON_DEMAND);

        File downloaded = books.downloadOnDemand(remote.stat("Yggdrasil/Books/novel.epub"));
        assertEquals("EPUB", read("Books/novel.epub"));

        assertTrue(downloaded.delete());
        FolderSync.Result result = books.sync();
        assertEquals(0, result.deletedRemote);
        assertEquals("EPUB", remote.get("Yggdrasil/Books/novel.epub"));
        // and it is not downloaded again behind the user's back
        assertEquals(0, books.sync().downloaded);
        assertFalse(downloaded.exists());
    }

    @Test
    public void annotatedBookIsUploadedBackInOnDemandMode() throws IOException {
        remote.put("Yggdrasil/Books/paper.pdf", "PDF");
        FolderSync books = sync(FolderSync.Mode.ON_DEMAND);
        books.downloadOnDemand(remote.stat("Yggdrasil/Books/paper.pdf"));

        write("Books/paper.pdf", "PDF+annotations", 99_000_000);
        assertEquals(1, books.sync().uploaded);
        assertEquals("PDF+annotations", remote.get("Yggdrasil/Books/paper.pdf"));
    }

    @Test
    public void conflictGoesToTheNewerSide() throws IOException {
        write("a.json", "{base}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();

        write("a.json", "{local edit}", 20_000);
        remote.clock = 50_000_000;
        remote.put("Yggdrasil/a.json", "{remote edit, newer}");

        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(1, result.conflicts);
        assertEquals("{remote edit, newer}", read("a.json"));
    }

    @Test
    public void filterAndTemporaryFilesAreLeftAlone() throws IOException {
        write("profile.Yggdrasil/x/app-Recent.json", "{r}", 10_000);
        write("Fonts/big.ttf", "TTF", 10_000);
        write("profile.Yggdrasil/x/.app-Recent.json.part", "half", 10_000);

        FolderSync profiles = new FolderSync(remote, local, "Yggdrasil", stateFile, FolderSync.Mode.MIRROR,
                path -> path.startsWith("profile."));
        FolderSync.Result result = profiles.sync();

        assertEquals(1, result.uploaded);
        assertEquals(null, remote.get("Yggdrasil/Fonts/big.ttf"));
        assertEquals(null, remote.get("Yggdrasil/profile.Yggdrasil/x/.app-Recent.json.part"));
    }

    @Test
    public void stateEscapingRoundTrips() {
        String tricky = "Books/a\tb\\c\nd.epub";
        assertEquals(tricky, FolderSync.unescape(FolderSync.escape(tricky)));
        assertEquals("\"etag\"", FolderSync.unescape(FolderSync.escape("\"etag\"")));
    }
    @Test
    public void hiddenFoldersAreLeftAlone() throws IOException {
        // the shared covers live in Books/.covers: never books, never synced as files
        remote.put("Yggdrasil/Books/.covers/novel.epub.jpg", "JPG");
        remote.put("Yggdrasil/Books/novel.epub", "EPUB");
        write("Books/.covers/local.pdf.jpg", "JPG", 10_000);
        FolderSync books = sync(FolderSync.Mode.MIRROR);

        FolderSync.Result result = books.sync();

        assertEquals(1, result.downloaded);
        assertEquals(0, result.uploaded);
        assertFalse(new File(local, "Books/.covers/novel.epub.jpg").exists());
        assertEquals(null, remote.get("Yggdrasil/Books/.covers/local.pdf.jpg"));
        assertEquals(java.util.Collections.singleton("Books/novel.epub"), books.getLastRemote());
    }

    @Test
    public void lastRemoteIsKnownOnlyAfterASync() throws IOException {
        FolderSync books = sync(FolderSync.Mode.ON_DEMAND);
        assertEquals(null, books.getLastRemote());
        remote.put("Yggdrasil/a.pdf", "PDF");
        books.sync();
        assertEquals(java.util.Collections.singleton("a.pdf"), books.getLastRemote());
    }

    private static java.util.Set<String> keys(org.json.JSONObject o) {
        final java.util.Set<String> out = new java.util.HashSet<>();
        for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
            out.add(it.next());
        }
        return out;
    }

    private FolderSync merging() {
        return new FolderSync(remote, local, "Yggdrasil", stateFile, FolderSync.Mode.MIRROR, null)
                .withMerger(new FolderSync.Merger() {
                    @Override
                    public boolean handles(String relativePath) {
                        return ProfileMerge.handles(relativePath);
                    }

                    @Override
                    public String merge(String relativePath, String base, String l, String r) throws Exception {
                        return ProfileMerge.merge(relativePath, base, l, r);
                    }

                    @Override
                    public boolean valid(String relativePath, String text) {
                        return ProfileMerge.valid(relativePath, text);
                    }

                    @Override
                    public boolean lostMost(String relativePath, String base, String text) {
                        return ProfileMerge.lostMost(relativePath, base, text);
                    }
                });
    }

    private static final String POSITIONS = "{\"a.pdf\":{\"p\":0.5,\"t\":1},\"b.pdf\":{\"p\":0.2,\"t\":2}}";

    @Test
    public void anEmptyListHereIsNeverSent() throws Exception {
        write("app-Progress.json", POSITIONS, 10_000);
        merging().sync();
        // caught in the middle of a write: the file is empty for a moment
        write("app-Progress.json", "", 20_000);

        final FolderSync.Result result = merging().sync();

        assertEquals(0, result.uploaded);
        assertEquals(1, result.errors.size());
        assertEquals(POSITIONS, remote.get("Yggdrasil/app-Progress.json"));
    }

    @Test
    public void aHalfWrittenListHereIsNeverSent() throws Exception {
        write("app-Progress.json", POSITIONS, 10_000);
        merging().sync();
        write("app-Progress.json", "{\"a.pdf\":{\"p\":0.", 20_000);

        assertEquals(0, merging().syncPaths(java.util.Collections.singleton("app-Progress.json")).uploaded);
        assertEquals(POSITIONS, remote.get("Yggdrasil/app-Progress.json"));
    }

    @Test
    public void anEmptyListHereTakesTheServerCopyWhenBothChanged() throws Exception {
        write("app-Progress.json", POSITIONS, 10_000);
        merging().sync();
        final String there = "{\"a.pdf\":{\"p\":0.9,\"t\":5},\"b.pdf\":{\"p\":0.2,\"t\":2}}";
        remote.put("Yggdrasil/app-Progress.json", there);
        write("app-Progress.json", "", 20_000);

        merging().sync();

        assertEquals(there, read("app-Progress.json"));
        assertEquals(there, remote.get("Yggdrasil/app-Progress.json"));
    }

    @Test
    public void anEmptyListOnTheServerIsReplacedByThisCopy() throws Exception {
        write("app-Progress.json", POSITIONS, 10_000);
        merging().sync();
        remote.put("Yggdrasil/app-Progress.json", "");

        merging().sync();

        assertEquals(POSITIONS, read("app-Progress.json"));
        assertEquals(POSITIONS, remote.get("Yggdrasil/app-Progress.json"));
    }

    /** Forty books' places, as a profile in use has them. */
    private static String fortyPlaces() throws Exception {
        final org.json.JSONObject o = new org.json.JSONObject();
        for (int i = 1; i <= 40; i++) {
            o.put("book" + i + ".epub", new org.json.JSONObject().put("p", 0.5).put("t", i));
        }
        return o.toString();
    }

    @Test
    public void placesWipedOnTheServerAreNotWipedHere() throws Exception {
        write("app-Progress.json", fortyPlaces(), 10_000);
        merging().sync();
        // a program with a fault wrote a valid file with one book in it
        remote.put("Yggdrasil/app-Progress.json", "{\"new.epub\":{\"p\":0.1,\"t\":99}}");

        merging().sync();
        assertEquals(41, new org.json.JSONObject(read("app-Progress.json")).length());

        merging().sync();
        assertEquals(41, new org.json.JSONObject(remote.get("Yggdrasil/app-Progress.json")).length());
    }

    @Test
    public void placesWipedHereAreNotWipedOnTheServer() throws Exception {
        write("app-Progress.json", fortyPlaces(), 10_000);
        merging().sync();
        write("app-Progress.json", "{\"book3.epub\":{\"p\":0.9,\"t\":99}}", 20_000);

        merging().syncPaths(java.util.Collections.singleton("app-Progress.json"));

        for (String text : new String[]{read("app-Progress.json"), remote.get("Yggdrasil/app-Progress.json")}) {
            final org.json.JSONObject all = new org.json.JSONObject(text);
            assertEquals(40, all.length());
            assertEquals(0.9, all.getJSONObject("book3.epub").getDouble("p"), 0);
        }
    }

    @Test
    public void placesRemovedOneByOneStillGoEverywhere() throws Exception {
        write("app-Progress.json", fortyPlaces(), 10_000);
        merging().sync();
        final org.json.JSONObject fewer = new org.json.JSONObject(fortyPlaces());
        for (int i = 1; i <= 6; i++) {
            fewer.remove("book" + i + ".epub");
        }
        write("app-Progress.json", fewer.toString(), 20_000);

        merging().sync();

        assertEquals(34, new org.json.JSONObject(remote.get("Yggdrasil/app-Progress.json")).length());
    }

    @Test
    public void aFailedDownloadDoesNotSendTheWipedPlaces() throws Exception {
        write("app-Progress.json", fortyPlaces(), 10_000);
        merging().sync();
        write("app-Progress.json", "{\"book3.epub\":{\"p\":0.9,\"t\":99}}", 20_000);
        remote.failDownloads = 1;

        final FolderSync.Result result = merging().sync();

        assertFalse(result.errors.isEmpty());
        assertEquals(40, new org.json.JSONObject(remote.get("Yggdrasil/app-Progress.json")).length());

        merging().sync();
        for (String text : new String[]{read("app-Progress.json"), remote.get("Yggdrasil/app-Progress.json")}) {
            assertEquals(40, new org.json.JSONObject(text).length());
        }
    }

    @Test
    public void anEmptyListOnBothSidesIsLeftAlone() throws Exception {
        write("app-Progress.json", POSITIONS, 10_000);
        merging().sync();
        remote.put("Yggdrasil/app-Progress.json", "");
        write("app-Progress.json", "", 20_000);

        final FolderSync.Result result = merging().sync();

        assertEquals(1, result.errors.size());
        assertEquals("", remote.get("Yggdrasil/app-Progress.json"));
    }

    @Test
    public void sendIfUnchangedRefusesToOverwriteAnotherDevicesWrite() throws Exception {
        remote.put("Yggdrasil/.shared/app-State.json", "{\"a\":\"1\"}");
        final WebDavClient.Entry seen = remote.stat("Yggdrasil/.shared/app-State.json");
        // another device writes in between
        remote.put("Yggdrasil/.shared/app-State.json", "{\"a\":\"2\"}");
        final File mine = write("up.json", "{\"a\":\"3\"}", 10_000);

        try {
            FolderSync.sendIfUnchanged(remote, mine, "Yggdrasil/.shared/app-State.json", seen);
            org.junit.Assert.fail("overwrote the other device's copy");
        } catch (FolderSync.ServerCopyChanged e) {
            assertEquals(remote.stat("Yggdrasil/.shared/app-State.json").etag, e.now.etag);
        }
        assertEquals("{\"a\":\"2\"}", remote.get("Yggdrasil/.shared/app-State.json"));

        // merged again with the copy now there: goes up
        FolderSync.sendIfUnchanged(remote, mine, "Yggdrasil/.shared/app-State.json", remote.stat("Yggdrasil/.shared/app-State.json"));
        assertEquals("{\"a\":\"3\"}", remote.get("Yggdrasil/.shared/app-State.json"));
    }

    @Test
    public void sendIfUnchangedWithNoCopySeenRefusesOneWrittenMeanwhile() throws Exception {
        remote.put("Yggdrasil/.shared/app-CSS.json", "{}");
        final File mine = write("up.json", "{\"b\":\"1\"}", 10_000);
        try {
            FolderSync.sendIfUnchanged(remote, mine, "Yggdrasil/.shared/app-CSS.json", null);
            org.junit.Assert.fail("overwrote the other device's copy");
        } catch (FolderSync.ServerCopyChanged expected) {
            assertEquals("{}", remote.get("Yggdrasil/.shared/app-CSS.json"));
        }
    }

    @Test
    public void theAppIsToldWhenTheSyncChangedAFileHere() throws Exception {
        final int[] told = {0};
        FolderSync.afterLocalWrite = () -> told[0]++;
        try {
            remote.put("Yggdrasil/app-Progress.json", POSITIONS);
            merging().sync();
            assertTrue(told[0] > 0);
        } finally {
            FolderSync.afterLocalWrite = null;
        }
    }

    @Test
    public void listsChangedOnBothSidesAreMergedNotReplaced() throws Exception {
        write("app-Bookmarks.json", "{\"1\":{\"t\":1},\"2\":{\"t\":2}}", 10_000);
        merging().sync();
        // here bookmark 2 is deleted; another device deletes 1 and adds 3
        write("app-Bookmarks.json", "{\"1\":{\"t\":1}}", 20_000);
        remote.put("Yggdrasil/app-Bookmarks.json", "{\"2\":{\"t\":2},\"3\":{\"t\":3}}");

        FolderSync.Result result = merging().sync();

        assertEquals(1, result.conflicts);
        final org.json.JSONObject here = new org.json.JSONObject(read("app-Bookmarks.json"));
        assertEquals(java.util.Collections.singleton("3"), keys(here));
        assertEquals(here.toString(), new org.json.JSONObject(remote.get("Yggdrasil/app-Bookmarks.json")).toString());
        // and settled: nothing more to do
        result = merging().sync();
        assertEquals(0, result.uploaded + result.downloaded);
    }

    @Test
    public void aMarkErasedDuringTheUploadIsSentNextTime() throws Exception {
        final String path = "marks/book.pdf.json";
        write(path, "{\"a\":{\"t\":1},\"b\":{\"t\":2}}", 10_000);
        // the reader erases b while the file is being sent
        remote.beforeUpload = () -> {
            try {
                write(path, "{\"a\":{\"t\":1}}", 20_000);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
        merging().sync();
        assertTrue(remote.get("Yggdrasil/" + path).contains("\"b\""));

        final FolderSync.Result result = merging().sync();

        assertEquals(1, result.uploaded);
        assertEquals(java.util.Collections.singleton("a"), keys(new org.json.JSONObject(remote.get("Yggdrasil/" + path))));
    }

    @Test
    public void aMarkErasedDuringTheDownloadStaysErased() throws Exception {
        final String path = "marks/book.pdf.json";
        write(path, "{\"a\":{\"t\":1},\"b\":{\"t\":2}}", 10_000);
        merging().sync();
        // another device adds c; while it comes down, the reader erases b here
        remote.put("Yggdrasil/" + path, "{\"a\":{\"t\":1},\"b\":{\"t\":2},\"c\":{\"t\":3}}");
        remote.beforeDownload = () -> {
            try {
                write(path, "{\"a\":{\"t\":1}}", 20_000);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };

        merging().sync();

        final java.util.Set<String> both = new java.util.HashSet<>(java.util.Arrays.asList("a", "c"));
        assertEquals(both, keys(new org.json.JSONObject(read(path))));
        merging().sync();
        assertEquals(both, keys(new org.json.JSONObject(remote.get("Yggdrasil/" + path))));
        assertEquals(0, merging().sync().uploaded);
    }

    @Test
    public void replaceOverwritesTheFile() throws IOException {
        final File file = write("x.json", "old", 10_000);
        final File temp = write("x.json.tmp", "new", 10_000);
        FolderSync.replace(temp, file);
        assertEquals("new", read("x.json"));
        assertFalse(temp.exists());
    }

    @Test
    public void twoDevicesListsOfTheSameSizeAreJoinedOnTheFirstSync() throws Exception {
        write("app-Progress.json", "{\"a.pdf\":{\"t\":1}}", 10_000);
        remote.put("Yggdrasil/app-Progress.json", "{\"b.pdf\":{\"t\":1}}");

        merging().sync();

        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("a.pdf", "b.pdf")),
                keys(new org.json.JSONObject(read("app-Progress.json"))));
    }

    @Test
    public void otherFilesStillGoToTheNewer() throws Exception {
        write("ai/a.json", "OLD", 10_000);
        merging().sync();
        write("ai/a.json", "MINE", 20_000);
        remote.put("Yggdrasil/ai/a.json", "THEIRS");
        remote.files.get("Yggdrasil/ai/a.json").modified = 30_000_000;

        merging().sync();

        assertEquals("THEIRS", read("ai/a.json"));
    }

    @Test
    public void dirtyPathsAreTheFilesChangedHereSinceTheLastSync() throws IOException {
        write("a.json", "{a}", 10_000);
        write("b.json", "{b}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        assertTrue(sync(FolderSync.Mode.MIRROR).dirtyPaths().isEmpty());

        write("a.json", "{a2}", 20_000);
        write("c.json", "{c}", 20_000);
        remote.put("Yggdrasil/b.json", "{b remote}");

        assertEquals(new java.util.TreeSet<>(java.util.Arrays.asList("a.json", "c.json")),
                sync(FolderSync.Mode.MIRROR).dirtyPaths());
    }

    @Test
    public void syncPathsTouchesOnlyTheGivenFiles() throws IOException {
        write("a.json", "{a}", 10_000);
        write("b.json", "{b}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        write("a.json", "{a2}", 20_000);
        write("b.json", "{b2}", 20_000);
        remote.put("Yggdrasil/c.json", "{c}");

        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).syncPaths(java.util.Collections.singleton("a.json"));

        assertEquals(1, result.uploaded);
        assertEquals("{a2}", remote.get("Yggdrasil/a.json"));
        assertEquals("{b}", remote.get("Yggdrasil/b.json"));
        assertFalse(new File(local, "c.json").exists());
        // and the full sync after it sends only what is left
        assertEquals(1, sync(FolderSync.Mode.MIRROR).sync().uploaded);
    }

    @Test
    public void syncPathsPullsAServerChange() throws IOException {
        write("app-Progress.json", "{p:1}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        remote.put("Yggdrasil/app-Progress.json", "{p:2}");

        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).syncPaths(java.util.Arrays.asList("app-Progress.json", "ai/x.json"));

        assertEquals(1, result.downloaded);
        assertEquals(java.util.Collections.singleton("app-Progress.json"), result.changedHere);
        assertEquals("{p:2}", read("app-Progress.json"));
        assertTrue(result.errors.isEmpty());
    }

    @Test
    public void syncPathsNeverDeletes() throws IOException {
        write("a.json", "{a}", 10_000);
        write("b.json", "{b}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        remote.delete("Yggdrasil/a.json");
        assertTrue(new File(local, "b.json").delete());

        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).syncPaths(java.util.Arrays.asList("a.json", "b.json"));

        assertEquals(0, result.deletedLocal + result.deletedRemote + result.uploaded + result.downloaded);
        assertTrue(new File(local, "a.json").exists());
        assertEquals("{b}", remote.get("Yggdrasil/b.json"));
        // the full sync still carries both deletions
        result = sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(1, result.deletedLocal);
        assertEquals(1, result.deletedRemote);
    }

    @Test
    public void deletePathsDeletesHereAndOnTheServerAtOnce() throws IOException {
        write("ai/book.json", "{summaries}", 10_000);
        write("ai/assist/book.json", "{\"xray:c#0\":{\"t\":1}}", 10_000);
        write("marks/book.json", "{\"m1\":{\"t\":1}}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        // a result this device never pulled is on the server alone
        remote.put("Yggdrasil/ai/map/book.json", "{\"@book\":{\"t\":1}}");

        final FolderSync.Result result = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER)
                .deletePaths(java.util.Arrays.asList("ai/book.json", "ai/assist/book.json", "ai/map/book.json", "ai/study/book.json"));

        assertEquals(2, result.deletedLocal);
        assertEquals(3, result.deletedRemote);
        assertTrue(result.errors.isEmpty());
        assertFalse(new File(local, "ai/book.json").exists());
        assertFalse(new File(local, "ai/assist/book.json").exists());
        assertEquals(null, remote.get("Yggdrasil/ai/book.json"));
        assertEquals(null, remote.get("Yggdrasil/ai/assist/book.json"));
        assertEquals(null, remote.get("Yggdrasil/ai/map/book.json"));
        // the reader's own marks are not AI results
        assertTrue(new File(local, "marks/book.json").exists());
        assertEquals("{\"m1\":{\"t\":1}}", remote.get("Yggdrasil/marks/book.json"));
        // nothing comes back, nothing more goes
        final FolderSync.Result after = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        assertEquals(0, after.uploaded + after.downloaded + after.deletedLocal + after.deletedRemote);
    }

    @Test
    public void deletePathsWithTheServerOutOfReachDeletesThereAtTheNextSync() throws IOException {
        write("ai/book.json", "{summaries}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        // on the server alone, never seen by this device: no state says it was synced
        remote.put("Yggdrasil/ai/assist/book.json", "{\"xray:c#0\":{\"t\":1}}");
        remote.offline = true;

        final FolderSync.Result result = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER)
                .deletePaths(java.util.Arrays.asList("ai/book.json", "ai/assist/book.json"));

        assertEquals(1, result.deletedLocal);
        assertEquals(0, result.deletedRemote);
        assertEquals(2, result.errors.size());
        assertFalse(new File(local, "ai/book.json").exists());
        assertEquals("{summaries}", remote.get("Yggdrasil/ai/book.json"));

        // back in reach: a sync of the book's own files (which never deletes otherwise) removes
        // the server's copies and brings nothing back, even after another device rewrote one
        remote.offline = false;
        remote.put("Yggdrasil/ai/book.json", "{summaries, written again elsewhere}");
        final FolderSync.Result pull = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER)
                .syncPaths(java.util.Arrays.asList("ai/book.json", "ai/assist/book.json"));
        assertEquals(2, pull.deletedRemote);
        assertEquals(0, pull.downloaded);
        assertEquals(null, remote.get("Yggdrasil/ai/book.json"));
        assertEquals(null, remote.get("Yggdrasil/ai/assist/book.json"));
        assertFalse(new File(local, "ai/book.json").exists());
        assertFalse(new File(local, "ai/assist/book.json").exists());
        final FolderSync.Result after = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        assertEquals(0, after.uploaded + after.downloaded + after.deletedLocal + after.deletedRemote);
    }

    @Test
    public void deletePathsAsksAServerOutOfReachOnlyOnce() throws IOException {
        write("ai/book.json", "{summaries}", 10_000);
        write("ai/assist/book.json", "{\"xray:c#0\":{\"t\":1}}", 10_000);
        write("ai/map/book.json", "{\"@book\":{\"t\":1}}", 10_000);
        write("ai/study/book.json", "{\"preview\":1}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        final java.util.List<String> files =
                java.util.Arrays.asList("ai/book.json", "ai/assist/book.json", "ai/map/book.json", "ai/study/book.json");
        remote.offline = true;
        remote.stats = 0;

        final FolderSync.Result result = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).deletePaths(files);

        // one timeout, not four: the other three are marked without asking
        assertEquals(1, remote.stats);
        assertEquals(4, result.deletedLocal);
        assertEquals(0, result.deletedRemote);
        assertEquals(4, result.errors.size());
        // and all four still go from the server at the next sync
        remote.offline = false;
        final FolderSync.Result next = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        assertEquals(4, next.deletedRemote);
        assertEquals(0, next.downloaded);
        for (String path : files) {
            assertEquals(null, remote.get("Yggdrasil/" + path));
            assertFalse(new File(local, path).exists());
        }
    }

    @Test
    public void deletePathsGoesOnAfterAnHttpErrorAboutOneFile() throws IOException {
        write("ai/book.json", "{summaries}", 10_000);
        write("ai/assist/book.json", "{\"xray:c#0\":{\"t\":1}}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        remote.statError = 500;
        remote.stats = 0;

        final FolderSync.Result result = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER)
                .deletePaths(java.util.Arrays.asList("ai/book.json", "ai/assist/book.json"));

        // the server answered: each file is asked about
        assertEquals(2, remote.stats);
        assertEquals(2, result.errors.size());
        remote.statError = 0;
        final FolderSync.Result next = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        assertEquals(2, next.deletedRemote);
    }

    @Test
    public void aResultMadeAfterAClearOutOfReachReplacesTheServersOldCopy() throws IOException {
        write("ai/assist/book.json", "{\"xray:c#0\":{\"t\":1}}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        remote.offline = true;
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).deletePaths(java.util.Arrays.asList("ai/assist/book.json"));
        // a new result, made before the server was back
        write("ai/assist/book.json", "{\"skeleton:book\":{\"t\":5}}", 20_000);
        remote.offline = false;

        final FolderSync.Result result = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();

        // not merged with the cleared results: they are gone, the new one is the file
        assertEquals(1, result.deletedRemote);
        assertEquals(1, result.uploaded);
        assertEquals("{\"skeleton:book\":{\"t\":5}}", remote.get("Yggdrasil/ai/assist/book.json"));
        assertEquals("{\"skeleton:book\":{\"t\":5}}", read("ai/assist/book.json"));
    }

    /** Device B of the tests below: its own folder and state, the same server. */
    private FolderSync deviceB(File localB, File stateB) {
        return new FolderSync(remote, localB, "Yggdrasil", stateB, FolderSync.Mode.MIRROR, null).withMerger(ProfileMerge.MERGER);
    }

    private static void writeIn(File folder, String path, String text, long modified) throws IOException {
        final File file = new File(folder, path);
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        assertTrue(file.setLastModified(modified));
    }

    @Test
    public void resultsClearedElsewhereDoNotComeBackFromADeviceThatWroteToTheFileSince() throws IOException {
        // two devices with the same assist results of a book
        final File localB = tmp.newFolder("localB");
        final File stateB = new File(tmp.getRoot(), "stateB.txt");
        write("ai/assist/book.json", "{\"xray:c#0\":{\"t\":1},\"skeleton:book\":{\"t\":2}}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        deviceB(localB, stateB).sync();
        final File onB = new File(localB, "ai/assist/book.json");
        assertTrue(onB.exists());

        // device A clears the book's AI results
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).deletePaths(java.util.Arrays.asList("ai/assist/book.json"));
        assertEquals(null, remote.get("Yggdrasil/ai/assist/book.json"));
        // device B, not synced yet, goes on reading: assisted reading adds an item by itself
        writeIn(localB, "ai/assist/book.json",
                "{\"xray:c#0\":{\"t\":1},\"skeleton:book\":{\"t\":2},\"recall:c#1\":{\"t\":9}}", 50_000);

        // its run for the book's own files sends nothing back: it cannot tell a clear from a lost file
        final FolderSync.Result targeted = deviceB(localB, stateB).syncPaths(java.util.Arrays.asList("ai/assist/book.json"));
        assertEquals(0, targeted.uploaded);
        assertEquals(null, remote.get("Yggdrasil/ai/assist/book.json"));

        // its full sync drops what was cleared and keeps what it wrote since
        final FolderSync.Result full = deviceB(localB, stateB).sync();
        assertEquals(1, full.uploaded);
        assertEquals("{\"recall:c#1\":{\"t\":9}}", remote.get("Yggdrasil/ai/assist/book.json"));
        assertEquals("{\"recall:c#1\":{\"t\":9}}", new String(Files.readAllBytes(onB.toPath()), StandardCharsets.UTF_8));
        // device A gets the new item only, and nothing moves after that
        final FolderSync.Result back = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        assertEquals(1, back.downloaded);
        assertEquals("{\"recall:c#1\":{\"t\":9}}", read("ai/assist/book.json"));
        final FolderSync.Result after = deviceB(localB, stateB).sync();
        assertEquals(0, after.uploaded + after.downloaded + after.deletedLocal + after.deletedRemote);
    }

    @Test
    public void aFileClearedElsewhereAndOnlyRewrittenHereIsDeletedHere() throws IOException {
        final File localB = tmp.newFolder("localB");
        final File stateB = new File(tmp.getRoot(), "stateB.txt");
        write("ai/study/book.json", "{\"@book\":{\"t\":1}}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        deviceB(localB, stateB).sync();
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).deletePaths(java.util.Arrays.asList("ai/study/book.json"));
        // written again on B with the same items (a new file time, nothing new in it)
        writeIn(localB, "ai/study/book.json", "{\"@book\":{\"t\":1}}", 50_000);

        final FolderSync.Result full = deviceB(localB, stateB).sync();

        assertEquals(0, full.uploaded);
        assertEquals(1, full.deletedLocal);
        assertFalse(new File(localB, "ai/study/book.json").exists());
        assertEquals(null, remote.get("Yggdrasil/ai/study/book.json"));
    }

    @Test
    public void aLostFileThatIsNotABooksAiResultsStillGoesBackWhole() throws IOException {
        // the library-wide assist file and the reader's own marks: nothing clears them, so a copy
        // gone from the server while this device changed it is a loss to repair
        write("ai/assist/@library.json", "{\"lens:a\":{\"t\":1}}", 10_000);
        write("marks/book.json", "{\"m1\":{\"t\":1}}", 10_000);
        sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();
        remote.files.remove("Yggdrasil/ai/assist/@library.json");
        remote.files.remove("Yggdrasil/marks/book.json");
        write("ai/assist/@library.json", "{\"lens:a\":{\"t\":1},\"lens:b\":{\"t\":5}}", 50_000);
        write("marks/book.json", "{\"m1\":{\"t\":1},\"m2\":{\"t\":5}}", 50_000);

        final FolderSync.Result full = sync(FolderSync.Mode.MIRROR).withMerger(ProfileMerge.MERGER).sync();

        assertEquals(2, full.uploaded);
        assertEquals("{\"lens:a\":{\"t\":1},\"lens:b\":{\"t\":5}}", remote.get("Yggdrasil/ai/assist/@library.json"));
        assertEquals("{\"m1\":{\"t\":1},\"m2\":{\"t\":5}}", remote.get("Yggdrasil/marks/book.json"));
    }

    @Test
    public void anotherDeviceDropsAClearedBooksResultsAtItsFullSync() throws IOException {
        // two devices with the same results
        final File localB = tmp.newFolder("localB");
        final File stateB = new File(tmp.getRoot(), "stateB.txt");
        write("ai/book.json", "{summaries}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        final FolderSync deviceB = new FolderSync(remote, localB, "Yggdrasil", stateB, FolderSync.Mode.MIRROR, null);
        deviceB.sync();
        assertTrue(new File(localB, "ai/book.json").exists());

        sync(FolderSync.Mode.MIRROR).deletePaths(java.util.Arrays.asList("ai/book.json"));

        final FolderSync.Result result = new FolderSync(remote, localB, "Yggdrasil", stateB, FolderSync.Mode.MIRROR, null).sync();
        assertEquals(1, result.deletedLocal);
        assertFalse(new File(localB, "ai/book.json").exists());
        assertEquals(null, remote.get("Yggdrasil/ai/book.json"));
    }

    @Test
    public void uploadsAreConditional() throws IOException {
        write("a.json", "{a}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(0, remote.refused);
        final String etag = remote.files.get("Yggdrasil/a.json").etag;
        assertEquals(etag, FolderSync.ifMatch(remote.stat("Yggdrasil/a.json")));
        assertEquals(FolderSync.Remote.NO_FILE, FolderSync.ifMatch(null));
        assertEquals(null, FolderSync.ifMatch(new WebDavClient.Entry("a", false, 1, 1, "W/\"weak\"")));
        assertEquals(null, FolderSync.ifMatch(new WebDavClient.Entry("a", false, 1, 1, null)));
    }

    @Test
    public void aListWrittenByAnotherDeviceMeanwhileIsMergedNotOverwritten() throws Exception {
        write("app-Bookmarks.json", "{\"1\":{\"t\":1}}", 10_000);
        merging().sync();
        write("app-Bookmarks.json", "{\"1\":{\"t\":1},\"2\":{\"t\":2}}", 20_000);
        // between this device's look at the server and its upload, the other device adds 3
        remote.beforeUpload = () -> remote.put("Yggdrasil/app-Bookmarks.json", "{\"1\":{\"t\":1},\"3\":{\"t\":3}}");

        FolderSync.Result result = merging().syncPaths(java.util.Collections.singleton("app-Bookmarks.json"));

        assertEquals(1, remote.refused);
        assertTrue(result.errors.toString(), result.errors.isEmpty());
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("1", "2", "3")),
                keys(new org.json.JSONObject(remote.get("Yggdrasil/app-Bookmarks.json"))));
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("1", "2", "3")),
                keys(new org.json.JSONObject(read("app-Bookmarks.json"))));
    }

    @Test
    public void aServerRefusingItsOwnTagsStillGetsTheUpload() throws IOException {
        write("a.json", "{a}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        remote.refusesConditions = true;
        write("a.json", "{a2}", 20_000);

        FolderSync.Result result = sync(FolderSync.Mode.MIRROR).syncPaths(java.util.Collections.singleton("a.json"));

        assertTrue(result.errors.toString(), result.errors.isEmpty());
        assertEquals("{a2}", remote.get("Yggdrasil/a.json"));
    }

    /** The move of the AI results under ai/: the old folders empty at once, on purpose. */
    private FolderSync moving() {
        return merging().withRetired("assist/", "study/", "map/");
    }

    private void moveToAi(String old, String name) throws IOException {
        final File from = new File(local, old + "/" + name);
        final File to = new File(local, "ai/" + old + "/" + name);
        to.getParentFile().mkdirs();
        assertTrue(from.renameTo(to));
    }

    @Test
    public void filesMovedOutOfARetiredFolderLeaveTheServerAndAreNotCopiedBack() throws IOException {
        // more than half of what was synced, and more than the guard lets pass for other folders
        for (int i = 0; i < 12; i++) {
            write("assist/book" + i + ".json", "{\"k\":{\"t\":" + (i + 1) + "}}", 10_000);
        }
        write("ai/book0.json", "{\"updated\":1}", 10_000);
        moving().sync();
        for (int i = 0; i < 12; i++) {
            moveToAi("assist", "book" + i + ".json");
        }

        FolderSync.Result result = moving().sync();

        assertTrue(result.errors.toString(), result.errors.isEmpty());
        assertEquals(0, result.keptOnServer);
        assertEquals(12, result.deletedRemote);
        assertEquals(12, result.uploaded);
        assertEquals(0, result.downloaded);
        assertEquals(null, remote.get("Yggdrasil/assist/book3.json"));
        assertEquals("{\"k\":{\"t\":4}}", remote.get("Yggdrasil/ai/assist/book3.json"));
        assertFalse(new File(local, "assist/book3.json").exists());
        assertEquals("{\"updated\":1}", remote.get("Yggdrasil/ai/book0.json"));
    }

    @Test
    public void withoutTheRetiredRuleTheSameMoveIsTakenForAMassDeletion() throws IOException {
        for (int i = 0; i < 12; i++) {
            write("assist/book" + i + ".json", "{\"k\":{\"t\":" + (i + 1) + "}}", 10_000);
        }
        merging().sync();
        for (int i = 0; i < 12; i++) {
            moveToAi("assist", "book" + i + ".json");
        }

        FolderSync.Result result = merging().sync();

        assertEquals(12, result.keptOnServer);
        assertTrue(new File(local, "assist/book3.json").exists());
    }

    @Test
    public void anOldCopyAnotherDeviceChangedMeanwhileComesDownInsteadOfBeingDeleted() throws IOException {
        write("study/book.json", "{\"c1\":{\"t\":1}}", 10_000);
        moving().sync();
        moveToAi("study", "book.json");
        // a device on the older version adds a chapter to the old file before this one syncs
        remote.put("Yggdrasil/study/book.json", "{\"c1\":{\"t\":1},\"c2\":{\"t\":2}}");

        FolderSync.Result result = moving().sync();

        assertTrue(result.errors.toString(), result.errors.isEmpty());
        assertEquals(0, result.deletedRemote);
        assertEquals("{\"c1\":{\"t\":1},\"c2\":{\"t\":2}}", read("study/book.json"));
        assertEquals("{\"c1\":{\"t\":1}}", remote.get("Yggdrasil/ai/study/book.json"));
    }

    @Test
    public void twoDevicesThatBothMovedJoinTheirFilesInTheNewPlace() throws Exception {
        // this device moved its file; the other one moved its own and sent it first
        write("ai/assist/book.json", "{\"recap:last\":{\"t\":5}}", 10_000);
        remote.put("Yggdrasil/ai/assist/book.json", "{\"skeleton:book\":{\"t\":7}}");

        FolderSync.Result result = moving().sync();

        assertTrue(result.errors.toString(), result.errors.isEmpty());
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("recap:last", "skeleton:book")),
                keys(new org.json.JSONObject(remote.get("Yggdrasil/ai/assist/book.json"))));
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("recap:last", "skeleton:book")),
                keys(new org.json.JSONObject(read("ai/assist/book.json"))));
    }

    @Test
    public void theServersFoldersAreKnownAfterASync() throws IOException {
        write("a.json", "{a}", 10_000);
        FolderSync sync = sync(FolderSync.Mode.MIRROR);
        sync.sync();
        assertTrue(sync.getLastRemoteFolders().isEmpty());
    }

    /** A sync record written before the app was renamed still counts: a file deleted here goes there too. */
    @Test
    public void aRecordFromBeforeTheRenameStillCounts() throws Exception {
        write("a.json", "{a}", 10_000);
        write("b.json", "{b}", 10_000);
        sync(FolderSync.Mode.MIRROR).sync();
        final String record = new String(Files.readAllBytes(stateFile.toPath()), StandardCharsets.UTF_8);
        final String old = com.foobnix.model.OldNames.SYNC_STATE + record.substring(record.indexOf('\n'));
        Files.write(stateFile.toPath(), old.getBytes(StandardCharsets.UTF_8));
        new File(local, "a.json").delete();
        sync(FolderSync.Mode.MIRROR).sync();
        assertEquals(null, remote.get("Yggdrasil/a.json"));
        assertEquals("{b}", remote.get("Yggdrasil/b.json"));
    }
}
