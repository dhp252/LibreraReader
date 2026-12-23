package com.foobnix.webdav;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** A deleted profile stays deleted, on the server and on every device (DHP 2026-12-07). */
public class ProfileTombstonesTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private FolderSyncTest.FakeRemote remote;
    private File temp;

    /** One device: the profile folders it holds, and what the server's root shows. */
    private static final class Device implements ProfileTombstones.Folders {
        final Set<String> here = new TreeSet<>();
        final Set<String> server;
        final List<String> deletedHere = new ArrayList<>();
        final List<String> deletedOnServer = new ArrayList<>();

        Device(Set<String> server, String... here) {
            this.server = server;
            this.here.addAll(Arrays.asList(here));
        }

        @Override
        public boolean onServer(String folder) {
            return server.contains(folder);
        }

        @Override
        public void deleteOnServer(String folder) {
            server.remove(folder);
            deletedOnServer.add(folder);
        }

        @Override
        public boolean deleteHere(String folder) {
            if (here.remove(folder)) {
                deletedHere.add(folder);
                return true;
            }
            return false;
        }
    }

    @Before
    public void setUp() throws IOException {
        remote = new FolderSyncTest.FakeRemote();
        temp = new File(tmp.getRoot(), "list.json");
    }

    private ProfileTombstones.Result settle(Device device, String current, List<String> deleted, List<String> revived, long now)
            throws IOException {
        return ProfileTombstones.settle(remote, remote.stat(ProfileTombstones.FILE), temp, deleted, revived, current, now, device);
    }

    private static List<String> none() {
        return Collections.emptyList();
    }

    @Test
    public void nothingDeletedNothingWritten() throws IOException {
        final Set<String> server = new TreeSet<>(Arrays.asList("profile.Yggdrasil", "profile.Demo"));
        final Device phone = new Device(server, "profile.Yggdrasil", "profile.Demo");

        final ProfileTombstones.Result result = settle(phone, "profile.Yggdrasil", none(), none(), 10);

        assertTrue(result.deleted.isEmpty());
        assertNull(remote.get(ProfileTombstones.FILE));
        assertEquals(2, phone.here.size());
        assertEquals(2, server.size());
    }

    @Test
    public void deletedOnOneDeviceGoesFromServerAndTheOthers() throws IOException {
        final Set<String> server = new TreeSet<>(Arrays.asList("profile.Yggdrasil", "profile.Demo"));
        // the phone deleted Demo in the app: its own folder is gone already
        final Device phone = new Device(server, "profile.Yggdrasil");
        final Device tablet = new Device(server, "profile.Yggdrasil", "profile.Demo");

        final ProfileTombstones.Result first = settle(phone, "profile.Yggdrasil", Arrays.asList("profile.Demo"), none(), 100);

        assertEquals(Collections.singleton("profile.Demo"), first.deleted);
        assertEquals(1, first.deletedRemote);
        assertEquals(0, first.deletedLocal);
        assertFalse(server.contains("profile.Demo"));
        assertEquals(Long.valueOf(100), ProfileTombstones.parse(remote.get(ProfileTombstones.FILE)).get("profile.Demo"));

        // the tablet knows nothing of it: its copy goes instead of being uploaded again
        final ProfileTombstones.Result second = settle(tablet, "profile.Yggdrasil", none(), none(), 200);

        assertEquals(Collections.singleton("profile.Demo"), second.deleted);
        assertEquals(1, second.deletedLocal);
        assertEquals(Arrays.asList("profile.Demo"), tablet.deletedHere);
        assertEquals(Collections.singleton("profile.Yggdrasil"), tablet.here);
        // the first deletion's time stays
        assertEquals(Long.valueOf(100), ProfileTombstones.parse(remote.get(ProfileTombstones.FILE)).get("profile.Demo"));
    }

    @Test
    public void aDeviceOnAnOlderVersionSendsItAgainAndItGoesAgain() throws IOException {
        final Set<String> server = new TreeSet<>(Arrays.asList("profile.Yggdrasil"));
        final Device phone = new Device(server, "profile.Yggdrasil");
        settle(phone, "profile.Yggdrasil", Arrays.asList("profile.Demo"), none(), 100);

        // an old version uploaded its copy since
        server.add("profile.Demo");
        final ProfileTombstones.Result again = settle(phone, "profile.Yggdrasil", none(), none(), 300);

        assertEquals(1, again.deletedRemote);
        assertFalse(server.contains("profile.Demo"));
    }

    @Test
    public void theProfileInUseIsNeverDeletedAndLeavesTheList() throws IOException {
        final Set<String> server = new TreeSet<>(Arrays.asList("profile.Yggdrasil", "profile.Demo"));
        final Device phone = new Device(server, "profile.Yggdrasil");
        settle(phone, "profile.Yggdrasil", Arrays.asList("profile.Demo"), none(), 100);
        server.add("profile.Demo");

        // the tablet reads in Demo
        final Device tablet = new Device(server, "profile.Yggdrasil", "profile.Demo");
        final ProfileTombstones.Result result = settle(tablet, "profile.Demo", none(), none(), 200);

        assertTrue(result.deleted.isEmpty());
        assertTrue(tablet.here.contains("profile.Demo"));
        assertTrue(server.contains("profile.Demo"));
        assertTrue(ProfileTombstones.parse(remote.get(ProfileTombstones.FILE)).isEmpty());
    }

    @Test
    public void aProfileMadeAgainLeavesTheList() throws IOException {
        final Set<String> server = new TreeSet<>(Arrays.asList("profile.Yggdrasil"));
        final Device phone = new Device(server, "profile.Yggdrasil");
        settle(phone, "profile.Yggdrasil", Arrays.asList("profile.Demo"), none(), 100);

        phone.here.add("profile.Demo");
        final ProfileTombstones.Result result = settle(phone, "profile.Yggdrasil", none(), Arrays.asList("profile.Demo"), 200);

        assertTrue(result.deleted.isEmpty());
        assertTrue(phone.here.contains("profile.Demo"));
        assertTrue(phone.deletedHere.isEmpty());
    }

    @Test
    public void twoDevicesDeletingAtOnceBothStay() throws IOException {
        final Set<String> server = new TreeSet<>(Arrays.asList("profile.Yggdrasil", "profile.A", "profile.B"));
        final Device phone = new Device(server, "profile.Yggdrasil", "profile.B");
        // the tablet writes its deletion between the phone's read and its upload
        remote.beforeUpload = () -> remote.put(ProfileTombstones.FILE, "{\"profile.B\":50}");

        final ProfileTombstones.Result result = settle(phone, "profile.Yggdrasil", Arrays.asList("profile.A"), none(), 100);

        final Map<String, Long> list = ProfileTombstones.parse(remote.get(ProfileTombstones.FILE));
        assertEquals(new TreeSet<>(Arrays.asList("profile.A", "profile.B")), list.keySet());
        assertEquals(Long.valueOf(50), list.get("profile.B"));
        assertEquals(new TreeSet<>(Arrays.asList("profile.A", "profile.B")), result.deleted);
        assertEquals(Arrays.asList("profile.B"), phone.deletedHere);
        assertEquals(Collections.singleton("profile.Yggdrasil"), server);
    }

    @Test
    public void aDamagedListDeletesNothing() throws IOException {
        remote.put(ProfileTombstones.FILE, "{\"profile.Demo\":");
        final Set<String> server = new TreeSet<>(Arrays.asList("profile.Yggdrasil", "profile.Demo"));
        final Device phone = new Device(server, "profile.Yggdrasil", "profile.Demo");

        final ProfileTombstones.Result result = settle(phone, "profile.Yggdrasil", none(), none(), 100);

        assertTrue(result.deleted.isEmpty());
        assertEquals(2, phone.here.size());
        assertEquals(2, server.size());
    }

    @Test
    public void onlyProfileFoldersAreEverNamed() {
        final Map<String, Long> list = ProfileTombstones.parse(
                "{\"profile.Demo\":1,\"Books\":2,\"profile.\":3,\"profile.A/../Books\":4,\"profile.A/ai\":5,\"../x\":6}");
        assertEquals(Collections.singleton("profile.Demo"), list.keySet());

        final Map<String, Long> merged = ProfileTombstones.merge(new TreeMap<String, Long>(),
                Arrays.asList("Books", "profile.Old", "profile.x/y"), null, null, 7);
        assertEquals(Collections.singleton("profile.Old"), merged.keySet());
    }

    @Test
    public void listSurvivesItsFile() {
        final Map<String, Long> list = new TreeMap<>();
        list.put("profile.Demo", 123L);
        list.put("profile.Old one", 456L);
        assertEquals(list, ProfileTombstones.parse(ProfileTombstones.toJson(list)));
        assertTrue(ProfileTombstones.parse("").isEmpty());
        assertTrue(ProfileTombstones.parse(null).isEmpty());
    }
}
