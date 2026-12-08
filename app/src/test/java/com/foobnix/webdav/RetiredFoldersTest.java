package com.foobnix.webdav;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RetiredFoldersTest {

    /** Folders and files by path; a file's value is its content, a folder's is null. */
    private static class FakeServer implements RetiredFolders.Server {
        final TreeSet<String> folders = new TreeSet<>();
        final TreeMap<String, String> files = new TreeMap<>();
        /** Runs between the look into the folder and its rename: another device's upload. */
        Runnable afterList;
        boolean refusesMoves;

        @Override
        public List<WebDavClient.Entry> list(String folder) throws IOException {
            if (!folders.contains(folder)) {
                throw new WebDavClient.WebDavException(404, "PROPFIND " + folder);
            }
            final List<WebDavClient.Entry> out = new ArrayList<>();
            for (String f : folders) {
                if (f.startsWith(folder + "/") && f.indexOf('/', folder.length() + 1) < 0) {
                    out.add(new WebDavClient.Entry(f, true, 0, 0, null));
                }
            }
            for (String f : files.keySet()) {
                if (f.startsWith(folder + "/") && f.indexOf('/', folder.length() + 1) < 0) {
                    out.add(new WebDavClient.Entry(f, false, files.get(f).length(), 0, null));
                }
            }
            if (afterList != null) {
                final Runnable r = afterList;
                afterList = null;
                r.run();
            }
            return out;
        }

        @Override
        public void moveFolder(String from, String to) throws IOException {
            if (refusesMoves) {
                throw new WebDavClient.WebDavException(403, "MOVE " + from);
            }
            if (folders.contains(to)) {
                throw new WebDavClient.WebDavException(WebDavClient.PRECONDITION_FAILED, "MOVE " + from);
            }
            folders.remove(from);
            folders.add(to);
            for (String f : new ArrayList<>(files.keySet())) {
                if (f.startsWith(from + "/")) {
                    files.put(to + f.substring(from.length()), files.remove(f));
                }
            }
        }

        @Override
        public void move(String from, String to) throws IOException {
            if (files.containsKey(to)) {
                throw new WebDavClient.WebDavException(WebDavClient.PRECONDITION_FAILED, "MOVE " + from);
            }
            folders.add(to.substring(0, to.lastIndexOf('/')));
            files.put(to, files.remove(from));
        }

        @Override
        public void deleteFolder(String path) {
            folders.remove(path);
            for (String f : new ArrayList<>(files.keySet())) {
                if (f.startsWith(path + "/")) {
                    files.remove(f);
                }
            }
        }
    }

    private static final String OLD = "profile.A/assist";
    private static final String PARKED = "profile.A/.retired-assist";

    @Test
    public void parkedNameIsHiddenBesideTheFolder() {
        assertEquals(PARKED, RetiredFolders.parked(OLD));
        assertEquals(".retired-assist", RetiredFolders.parked("assist"));
    }

    @Test
    public void anEmptyFolderIsRemoved() throws IOException {
        final FakeServer server = new FakeServer();
        server.folders.add(OLD);

        assertTrue(RetiredFolders.remove(server, OLD, true, false));

        assertTrue(server.folders.isEmpty());
    }

    @Test
    public void aFolderWithFilesIsLeftAlone() throws IOException {
        final FakeServer server = new FakeServer();
        server.folders.add(OLD);
        server.files.put(OLD + "/book.json", "{}");

        assertFalse(RetiredFolders.remove(server, OLD, true, false));

        assertTrue(server.folders.contains(OLD));
        assertEquals("{}", server.files.get(OLD + "/book.json"));
    }

    @Test
    public void aFileUploadedBetweenTheLookAndTheRemovalIsNotLost() throws IOException {
        final FakeServer server = new FakeServer();
        server.folders.add(OLD);
        // a device on an older version sends a file right after the folder was seen empty
        server.afterList = () -> server.files.put(OLD + "/late.json", "{\"x\":1}");

        assertFalse(RetiredFolders.remove(server, OLD, true, false));

        // back in the old folder, where the next sync finds it; nothing is parked
        assertEquals("{\"x\":1}", server.files.get(OLD + "/late.json"));
        assertEquals(1, server.files.size());
        assertTrue(server.folders.contains(OLD));
        assertFalse(server.folders.contains(PARKED));
    }

    @Test
    public void aRunCutShortAfterTheRenameIsFinishedByTheNext() throws IOException {
        // parked and empty
        FakeServer server = new FakeServer();
        server.folders.add(PARKED);
        assertTrue(RetiredFolders.remove(server, OLD, false, true));
        assertTrue(server.folders.isEmpty());

        // parked with a file that slipped in: moved back, the parked folder goes
        server = new FakeServer();
        server.folders.add(PARKED);
        server.files.put(PARKED + "/late.json", "{\"x\":1}");
        assertFalse(RetiredFolders.remove(server, OLD, false, true));
        assertEquals("{\"x\":1}", server.files.get(OLD + "/late.json"));
        assertFalse(server.folders.contains(PARKED));
    }

    @Test
    public void aParkedFileWhoseNameIsTakenWaitsForTheNextSync() throws IOException {
        final FakeServer server = new FakeServer();
        server.folders.add(PARKED);
        server.folders.add(OLD);
        server.files.put(PARKED + "/book.json", "{\"old\":1}");
        server.files.put(OLD + "/book.json", "{\"new\":1}");

        assertFalse(RetiredFolders.remove(server, OLD, true, true));

        // neither copy is touched
        assertEquals("{\"old\":1}", server.files.get(PARKED + "/book.json"));
        assertEquals("{\"new\":1}", server.files.get(OLD + "/book.json"));
    }

    @Test
    public void aServerThatRefusesTheRenameKeepsTheFolder() {
        final FakeServer server = new FakeServer();
        server.folders.add(OLD);
        server.refusesMoves = true;
        try {
            RetiredFolders.remove(server, OLD, true, false);
            org.junit.Assert.fail();
        } catch (IOException expected) {
            // reported by the caller, the folder stays
        }
        assertTrue(server.folders.contains(OLD));
    }
}
