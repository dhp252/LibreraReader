package com.foobnix.webdav;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** {@link FolderSync#uploadOnDemand}: a file picked on the device, put into a WebDAV folder. */
public class FolderSyncUploadTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File local;
    private File stateFile;
    private FolderSyncTest.FakeRemote server;
    private Line line;

    /** The connection to {@link #server}: it can drop for uploads only, or for everything. */
    private static class Line implements FolderSync.Remote {
        final FolderSyncTest.FakeRemote server;
        boolean noUploads;
        boolean offline;

        Line(FolderSyncTest.FakeRemote server) {
            this.server = server;
        }

        private void check() throws IOException {
            if (offline) {
                throw new IOException("no connection");
            }
        }

        @Override
        public List<WebDavClient.Entry> listRecursive(String folder) throws IOException {
            check();
            return server.listRecursive(folder);
        }

        @Override
        public WebDavClient.Entry stat(String path) throws IOException {
            check();
            return server.stat(path);
        }

        @Override
        public void download(String path, File target) throws IOException {
            check();
            server.download(path, target);
        }

        @Override
        public void upload(File source, String path, String ifMatch) throws IOException {
            check();
            if (noUploads) {
                throw new IOException("connection lost");
            }
            server.upload(source, path, ifMatch);
        }

        @Override
        public void delete(String path) throws IOException {
            check();
            server.delete(path);
        }
    }

    @Before
    public void setUp() throws IOException {
        local = tmp.newFolder("local");
        stateFile = new File(tmp.getRoot(), "state.txt");
        server = new FolderSyncTest.FakeRemote();
        line = new Line(server);
    }

    private FolderSync books() {
        return new FolderSync(line, local, "Yggdrasil", stateFile, FolderSync.Mode.ON_DEMAND, null);
    }

    private static InputStream content(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(local, path).toPath()), StandardCharsets.UTF_8);
    }

    private String[] inFolder(String path) {
        final String[] names = new File(local, path).list();
        if (names != null) {
            java.util.Arrays.sort(names);
        }
        return names == null ? new String[0] : names;
    }

    @Test
    public void aPickedFileIsCopiedInAndUploadedAtOnce() throws IOException {
        final File copy = books().uploadOnDemand("Books/Papers/new.pdf", content("PDF"), false, null);

        assertEquals(new File(local, "Books/Papers/new.pdf"), copy);
        assertEquals("PDF", read("Books/Papers/new.pdf"));
        assertEquals("PDF", server.get("Yggdrasil/Books/Papers/new.pdf"));
        // nothing but the file itself is left in the folder
        assertArrayEquals(new String[]{"new.pdf"}, inFolder("Books/Papers"));
    }

    @Test
    public void theNextSyncKnowsTheFileIsAlreadyUp() throws IOException {
        books().uploadOnDemand("Books/new.pdf", content("PDF"), false, null);

        final FolderSync.Result next = books().sync();
        assertEquals(0, next.uploaded);
        assertEquals(0, next.downloaded);
        assertEquals(0, next.conflicts);
    }

    @Test
    public void aNameTheServerHoldsIsNotOverwrittenUnasked() throws IOException {
        server.put("Yggdrasil/Books/dune.epub", "OLD");
        try {
            books().uploadOnDemand("Books/dune.epub", content("NEW"), false, null);
            fail("the name is taken");
        } catch (FolderSync.NameTaken expected) {
            // nothing was touched, here or there
        }
        assertEquals("OLD", server.get("Yggdrasil/Books/dune.epub"));
        assertArrayEquals(new String[0], inFolder("Books"));
    }

    @Test
    public void aNameOnlyThisDeviceHoldsIsNotOverwrittenUnasked() throws IOException {
        final File mine = new File(local, "Books/dune.epub");
        mine.getParentFile().mkdirs();
        Files.write(mine.toPath(), "MINE".getBytes(StandardCharsets.UTF_8));
        try {
            books().uploadOnDemand("Books/dune.epub", content("NEW"), false, null);
            fail("the name is taken");
        } catch (FolderSync.NameTaken expected) {
            // kept
        }
        assertEquals("MINE", read("Books/dune.epub"));
        assertEquals(null, server.get("Yggdrasil/Books/dune.epub"));
    }

    @Test
    public void replaceTakesThePlaceOfADownloadedBookOnBothSides() throws IOException {
        server.put("Yggdrasil/Books/dune.epub", "OLD");
        books().downloadOnDemand(server.stat("Yggdrasil/Books/dune.epub"));

        books().uploadOnDemand("Books/dune.epub", content("NEW"), true, null);

        assertEquals("NEW", read("Books/dune.epub"));
        assertEquals("NEW", server.get("Yggdrasil/Books/dune.epub"));
        assertEquals(0, books().sync().uploaded + books().sync().downloaded);
    }

    @Test
    public void replaceTakesThePlaceOfABookOnlyOnTheServer() throws IOException {
        // the same size: a first sync would take the two for one file and send nothing
        server.put("Yggdrasil/Books/dune.epub", "OLD");

        books().uploadOnDemand("Books/dune.epub", content("NEW"), true, null);

        assertEquals("NEW", read("Books/dune.epub"));
        assertEquals("NEW", server.get("Yggdrasil/Books/dune.epub"));
    }

    @Test
    public void anUploadThatFailsLeavesTheCopyForTheNextSync() throws IOException {
        line.noUploads = true;
        try {
            books().uploadOnDemand("Books/new.pdf", content("PDF"), false, null);
            fail("the connection was lost");
        } catch (IOException expected) {
            assertFalse(expected instanceof FolderSync.NameTaken);
        }
        assertEquals("PDF", read("Books/new.pdf"));
        assertEquals(null, server.get("Yggdrasil/Books/new.pdf"));

        line.noUploads = false;
        assertEquals(1, books().sync().uploaded);
        assertEquals("PDF", server.get("Yggdrasil/Books/new.pdf"));
    }

    @Test
    public void aServerOutOfReachChangesNothing() throws IOException {
        line.offline = true;
        try {
            books().uploadOnDemand("Books/new.pdf", content("PDF"), false, null);
            fail("no connection");
        } catch (IOException expected) {
            // the reader tries again when the server is back
        }
        assertArrayEquals(new String[0], inFolder("Books"));
    }

    @Test
    public void aFileAnotherDevicePutThereMeanwhileIsKept() throws IOException {
        // between this device's look at the server and its upload
        server.beforeUpload = () -> server.put("Yggdrasil/Books/new.pdf", "THEIRS");
        try {
            books().uploadOnDemand("Books/new.pdf", content("MINE"), false, null);
            fail("the name was taken meanwhile");
        } catch (FolderSync.NameTaken expected) {
            // ours is taken back: left here, the next sync would send it over theirs
        }
        assertEquals("THEIRS", server.get("Yggdrasil/Books/new.pdf"));
        assertArrayEquals(new String[0], inFolder("Books"));
    }

    @Test
    public void aCancelledCopyLeavesNothing() throws IOException {
        try {
            books().uploadOnDemand("Books/new.pdf", content("PDF"), false, () -> true);
            fail("cancelled");
        } catch (IOException expected) {
            // stopped before the file was whole
        }
        assertArrayEquals(new String[0], inFolder("Books"));
        assertEquals(null, server.get("Yggdrasil/Books/new.pdf"));
    }

    @Test
    public void aServerPathIsFoundOnTheDevice() {
        // the WebDAV tab knows folders by their server path
        assertEquals("Books/Papers/new.pdf", books().relativeToRoot("Yggdrasil/Books/Papers/new.pdf"));
        assertEquals("", books().relativeToRoot("/Yggdrasil/"));
        assertEquals(null, books().relativeToRoot("Elsewhere/new.pdf"));
        assertEquals(new File(local, "Books/Papers"), books().localFileOf("Yggdrasil/Books/Papers"));
        assertEquals(local, books().localFileOf("Yggdrasil"));
    }

    @Test
    public void aNameTheSyncNeverCarriesIsRefused() throws IOException {
        for (String path : new String[]{"Books/.hidden.pdf", "Books/half.part", "Books/.covers/a.jpg"}) {
            try {
                books().uploadOnDemand(path, content("X"), false, null);
                fail(path);
            } catch (IOException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("never synced"));
            }
        }
        assertTrue(server.files.isEmpty());
    }
}
