package com.foobnix.webdav;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.foobnix.ai.AiHighlights;
import com.foobnix.ai.AiStore;
import com.foobnix.android.utils.Apps;
import com.foobnix.android.utils.LOG;
import com.foobnix.drive.GFile;
import com.foobnix.model.AppProfile;
import com.foobnix.model.ProfileMigration;
import com.foobnix.pdf.info.model.BookCSS;
import com.foobnix.work.WebDavSyncWorker;

import org.ebookdroid.common.settings.books.SharedBooks;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * WebDAV sync: settings and runs.
 * <p>
 * The server keeps the layout of the local sync folder (Yggdrasil/): every {@code profile.*} folder
 * (progress, bookmarks, recent, favorites, tags, playlists, AI data, one set for all devices) is
 * mirrored both ways, its lists merged item by item when two devices changed them
 * ({@link ProfileMerge}, .agents/planning/unified-sync-design.md),
 * {@code Books/} on demand (uploaded from here, downloaded when opened from the WebDAV tab), with
 * their covers in {@code Books/.covers/} (see {@link WebDavCovers}). Settings shared by every device
 * (app, book view, AI) are merged in {@code profile.*}/.shared/ (see {@link SharedSettings}).
 * <p>
 * Server, user and password stay on this device: private preferences, never AppState, which
 * is itself synced.
 */
public class WebDav {

    public static final String BOOKS = "Books";
    private static final String PREFS = "webdav";
    private static final String KEY_URL = "url";
    private static final String KEY_USER = "user";
    private static final String KEY_PASSWORD = "password";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_LAST_SYNC = "lastSync";
    private static final String KEY_LAST_RESULT = "lastResult";
    private static final String KEY_MARKER_SEEN = "markerSeen";
    /**
     * In each profile folder on the server: rewritten by every device that sent something, so one
     * small request tells whether anything changed (.agents/planning/event-sync-design.md, E6).
     * Hidden: the profile mirror leaves it alone.
     */
    static final String MARKER = ".changed";
    private static final String WORK_NAME = "webdav-sync";

    static {
        // the sync replaces profile files behind IO's back: its cached copy must not be written back
        FolderSync.afterLocalWrite = com.foobnix.android.utils.IO::invalidateCache;
    }

    /** What one run did, over all synced folders. */
    public static class Summary {
        public int uploaded, downloaded, deletedLocal, deletedRemote, conflicts;
        public final StringBuilder errors = new StringBuilder();

        void add(FolderSync.Result r, String folder) {
            uploaded += r.uploaded;
            downloaded += r.downloaded;
            deletedLocal += r.deletedLocal;
            deletedRemote += r.deletedRemote;
            conflicts += r.conflicts;
            for (String error : r.errors) {
                errors.append(folder).append('/').append(error).append('\n');
            }
        }

        public boolean changedLocal() {
            return downloaded > 0 || deletedLocal > 0;
        }

        public boolean hasErrors() {
            return errors.length() > 0;
        }

        @Override
        public String toString() {
            return "↑" + uploaded + " ↓" + downloaded + " ✕" + (deletedLocal + deletedRemote)
                    + (conflicts > 0 ? " !" + conflicts : "") + (hasErrors() ? "\n" + errors.toString().trim() : "");
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getUrl(Context c) {
        return prefs(c).getString(KEY_URL, "");
    }

    public static String getUser(Context c) {
        return prefs(c).getString(KEY_USER, "");
    }

    public static String getPassword(Context c) {
        return prefs(c).getString(KEY_PASSWORD, "");
    }

    public static boolean isEnabled(Context c) {
        return c != null && prefs(c).getBoolean(KEY_ENABLED, false) && !getUrl(c).trim().isEmpty();
    }

    public static void save(Context c, String url, String user, String password, boolean enabled) {
        prefs(c).edit()
                .putString(KEY_URL, url.trim())
                .putString(KEY_USER, user.trim())
                .putString(KEY_PASSWORD, password)
                .putBoolean(KEY_ENABLED, enabled)
                .apply();
        // also in the profile folder, so a reinstall finds it (never synced)
        com.foobnix.model.LocalSecrets.save(c);
    }

    /** The "sync on" switch as saved, whether a server is set or not. */
    public static boolean isSwitchOn(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false);
    }

    /** True once an account was saved on this install (even an empty one, when it was cleared). */
    public static boolean hasSavedAccount(Context c) {
        return prefs(c).contains(KEY_URL);
    }

    /**
     * After the old default folder was renamed: the sync state kept for each synced folder (per
     * server and local folder, {@link #stateFile}) follows the folder, so the first sync after the
     * rename does not take every file for new.
     */
    public static void moveSyncState(Context c, File oldRoot, File newRoot) {
        final File dir = new File(c.getFilesDir(), "webdav");
        final File[] files = dir.listFiles();
        if (files == null || getUrl(c).trim().isEmpty()) {
            return;
        }
        final List<String> folders = new java.util.ArrayList<>();
        folders.add(BOOKS);
        final File[] local = newRoot.listFiles();
        if (local != null) {
            for (File f : local) {
                if (f.isDirectory() && f.getName().startsWith(AppProfile.PROFILE_PREFIX)) {
                    folders.add(f.getName());
                }
            }
        }
        for (String folder : folders) {
            final String from = stateKey(c, new File(oldRoot, folder)) + "-";
            final String to = stateKey(c, new File(newRoot, folder)) + "-";
            for (File f : files) {
                if (f.getName().startsWith(from)) {
                    final File target = new File(dir, to + f.getName().substring(from.length()));
                    if (!target.exists() && !f.renameTo(target)) {
                        LOG.d("WebDav", "sync state not moved", f);
                    }
                }
            }
        }
    }

    /** "Today 10:21 - ↑2 ↓5 ✕0", or empty before the first run. */
    public static String getLastSyncInfo(Context c) {
        final long time = prefs(c).getLong(KEY_LAST_SYNC, 0);
        if (time == 0) {
            return "";
        }
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(time))
                + " - " + prefs(c).getString(KEY_LAST_RESULT, "");
    }

    public static WebDavClient client(Context c) {
        return new WebDavClient(getUrl(c), getUser(c), getPassword(c));
    }

    /** WebDAV is on and a sync nobody asked for may run now ("Wi-Fi only" respected). */
    static boolean mayRunAuto(Context c) {
        return isEnabled(c) && !(BookCSS.get().isSyncWifiOnly && !Apps.isWifiEnabled(c));
    }

    /** Queues a background run when WebDAV sync is on, like GFile.runSyncService does for Google Drive. */
    public static void runSyncService(Context c, boolean force) {
        try {
            if (!isEnabled(c)) {
                return;
            }
            if (!force && BookCSS.get().isSyncWifiOnly && !Apps.isWifiEnabled(c)) {
                LOG.d("WebDav", "wifi not available");
                return;
            }
            SyncEvents.fullQueued();
            final OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(WebDavSyncWorker.class).build();
            WorkManager.getInstance(c).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /**
     * A full sync that runs after the one running or queued now, if there is one: what changed
     * meanwhile is synced, not only what the running one saw ("Clear AI results of all books":
     * a running sync has the old list of clears). A running sync that fails takes this one with
     * it; the next sync does the work then.
     */
    public static void runSyncAfterCurrent(Context c) {
        try {
            if (!isEnabled(c)) {
                return;
            }
            SyncEvents.fullQueued();
            final OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(WebDavSyncWorker.class).build();
            WorkManager.getInstance(c).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** A full sync is running: it holds the lock, and brings the positions itself. */
    private static volatile boolean fullSyncRunning;

    /** One run on the calling (background) thread: every profile folder, then the books. */
    public static synchronized Summary syncNow(Context c) throws IOException {
        fullSyncRunning = true;
        try {
            return syncNowLocked(c);
        } finally {
            fullSyncRunning = false;
        }
    }

    private static Summary syncNowLocked(Context c) throws IOException {
        AppProfile.init(c);
        AppProfile.save(c);
        final File root = AppProfile.SYNC_FOLDER_ROOT;
        final WebDavClient client = client(c);
        final Summary summary = new Summary();

        final TreeSet<String> profiles = new TreeSet<>();
        final File[] local = root.listFiles();
        if (local != null) {
            for (File f : local) {
                if (f.isDirectory() && f.getName().startsWith(AppProfile.PROFILE_PREFIX)) {
                    profiles.add(f.getName());
                }
            }
        }
        final Set<String> onServer = new TreeSet<>();
        WebDavClient.Entry deletedList = null;
        try {
            for (WebDavClient.Entry entry : client.list("")) {
                if (entry.directory && entry.getName().startsWith(AppProfile.PROFILE_PREFIX)) {
                    profiles.add(entry.getName());
                    onServer.add(entry.getName());
                } else if (!entry.directory && ProfileTombstones.FILE.equals(entry.getName())) {
                    deletedList = entry;
                }
            }
        } catch (WebDavClient.WebDavException e) {
            if (e.code != 404) {
                throw e;
            }
            client.mkdirs("");
        }
        // profiles the reader deleted, on any device: gone here and on the server, and not synced
        // (without this a deleted profile came back from whichever side still had it)
        final ProfileTombstones.Result gone = settleProfiles(c, client, deletedList, onServer);
        profiles.removeAll(gone.deleted);
        summary.deletedLocal += gone.deletedLocal;
        summary.deletedRemote += gone.deletedRemote;

        // the reading positions before the settings, the profiles and the books: a book opened while
        // this run goes on waits for them (OpenPositions), and the open one takes a newer read now
        final FolderSync.Result positions = profileSync(c, client, currentProfile(), null)
                .syncPaths(Collections.singleton(AppProfile.APP_PROGRESS_JSON));
        summary.add(positions, currentProfile());
        SyncEvents.positionsSynced(positions);

        // settings shared by every device (they live in a hidden folder the mirror below skips)
        SharedSettings.sync(c, client, summary);
        // the skill that tells an AI agent how the app stores its AI results (F-016), when missing
        summary.uploaded += AiSkill.sendIfMissing(c, client);

        for (String profile : profiles) {
            final File folder = new File(root, profile);
            deleteMigratedFolders(client, folder, profile, summary);
            // every AI result under ai/ (AiFolders): before, so the old copies leave the server in
            // this run; after, for what the server still had in the old folders from a device on
            // an older version (sent from its new place by the next run)
            com.foobnix.ai.AiFolders.migrate(folder);
            final FolderSync sync = profileSync(c, client, profile, null);
            // the AI results cleared on any device first: what they cover is then deleted
            // wherever this run finds it, not sent back (AiClears)
            summary.add(sync.syncPaths(java.util.Collections.singletonList(com.foobnix.ai.AiClears.FILE)), profile);
            sync.withCleared(com.foobnix.ai.AiClears.forFolder(folder));
            summary.add(sync.sync(), profile);
            com.foobnix.ai.AiFolders.migrate(folder);
            deleteEmptyAiFolders(client, sync, profile);
        }
        final FolderSync books = books(c, client);
        summary.add(books.sync(), BOOKS);
        try {
            summary.add(WebDavCovers.sync(c, client, books), BOOKS);
        } catch (IOException e) {
            // covers are a nicety: the books and reading state are synced all the same
            summary.errors.append(WebDavCovers.COVERS).append(": ").append(e.getMessage()).append('\n');
        }

        try {
            if (summary.uploaded > 0) {
                touchMarker(c, client);
            } else {
                // everything is here now: what the marker says was seen
                seeMarker(c, client);
            }
        } catch (IOException e) {
            summary.errors.append(MARKER).append(": ").append(e.getMessage()).append('\n');
        }

        prefs(c).edit()
                .putLong(KEY_LAST_SYNC, System.currentTimeMillis())
                .putString(KEY_LAST_RESULT, summary.toString())
                .apply();
        return summary;
    }

    private static String currentProfile() {
        return AppProfile.PROFILE_PREFIX + AppProfile.getCurrent();
    }

    // ---- deleted profiles ----------------------------------------------------------------------

    private static final String KEY_PROFILES_DELETED = "profilesDeleted";
    private static final String KEY_PROFILES_REVIVED = "profilesRevived";
    private static final Object PROFILE_NEWS = new Object();

    /**
     * The reader deleted this profile in the app. Noted here until the server's list of deleted
     * profiles has it ({@link ProfileTombstones}); from then on its folder is deleted on the
     * server and on every other device, and stays away. Call before the folder is deleted.
     *
     * @param name the profile's name, without the folder prefix
     */
    public static void profileDeleted(Context c, String name) {
        profileNews(c, AppProfile.PROFILE_PREFIX + name, KEY_PROFILES_DELETED, KEY_PROFILES_REVIVED);
    }

    /** The reader made a profile of this name: it is no longer a deleted one, whatever the list says. */
    public static void profileCreated(Context c, String name) {
        profileNews(c, AppProfile.PROFILE_PREFIX + name, KEY_PROFILES_REVIVED, KEY_PROFILES_DELETED);
    }

    private static void profileNews(Context c, String folder, String addTo, String takeFrom) {
        try {
            if (c == null || !hasSavedAccount(c)) {
                // no server ever: nothing to tell
                return;
            }
            synchronized (PROFILE_NEWS) {
                final Set<String> add = new TreeSet<>(prefs(c).getStringSet(addTo, Collections.<String>emptySet()));
                final Set<String> take = new TreeSet<>(prefs(c).getStringSet(takeFrom, Collections.<String>emptySet()));
                add.add(folder);
                take.remove(folder);
                prefs(c).edit().putStringSet(addTo, add).putStringSet(takeFrom, take).apply();
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /**
     * After the reader deleted a profile: the server is told now, in the background, "Wi-Fi only"
     * or not (a few small requests the reader asked for). It waits for a sync that is running.
     * Out of reach, the next full sync tells it.
     */
    public static void settleProfilesSoon(Context context) {
        if (context == null) {
            return;
        }
        final Context c = context.getApplicationContext();
        if (!isEnabled(c)) {
            return;
        }
        new Thread(() -> {
            try {
                settleProfilesNow(c);
            } catch (Exception e) {
                LOG.d("WebDav profiles", e.getMessage());
            }
        }, "@T webdav profiles").start();
    }

    private static synchronized void settleProfilesNow(Context c) throws IOException {
        AppProfile.init(c);
        final WebDavClient client = client(c);
        final Set<String> onServer = new TreeSet<>();
        WebDavClient.Entry deletedList = null;
        try {
            for (WebDavClient.Entry entry : client.list("")) {
                if (entry.directory && entry.getName().startsWith(AppProfile.PROFILE_PREFIX)) {
                    onServer.add(entry.getName());
                } else if (!entry.directory && ProfileTombstones.FILE.equals(entry.getName())) {
                    deletedList = entry;
                }
            }
        } catch (WebDavClient.WebDavException e) {
            if (e.code != 404) {
                throw e;
            }
            // nothing on the server yet: the first full sync makes its folder and tells it
            return;
        }
        final ProfileTombstones.Result result = settleProfiles(c, client, deletedList, onServer);
        if (result.deletedLocal + result.deletedRemote > 0) {
            LOG.d("WebDav profiles", "deleted here", result.deletedLocal, "on the server", result.deletedRemote, result.deleted);
        }
    }

    /**
     * Tells the server's list what this device deleted or made since, then deletes every profile
     * on the list here and on the server ({@link ProfileTombstones#settle}). Never the profile
     * in use.
     *
     * @param known    the list file as the root listing showed it, null for none
     * @param onServer the profile folders the root listing showed
     */
    private static ProfileTombstones.Result settleProfiles(final Context c, final WebDavClient client,
                                                           WebDavClient.Entry known, final Set<String> onServer) throws IOException {
        final Set<String> deleted;
        final Set<String> revived;
        synchronized (PROFILE_NEWS) {
            deleted = new TreeSet<>(prefs(c).getStringSet(KEY_PROFILES_DELETED, Collections.<String>emptySet()));
            revived = new TreeSet<>(prefs(c).getStringSet(KEY_PROFILES_REVIVED, Collections.<String>emptySet()));
        }
        final File root = AppProfile.SYNC_FOLDER_ROOT;
        final ProfileTombstones.Result result = ProfileTombstones.settle(client, known,
                new File(c.getCacheDir(), "webdav-deleted-profiles.json"), deleted, revived, currentProfile(),
                System.currentTimeMillis(), new ProfileTombstones.Folders() {
                    @Override
                    public boolean onServer(String folder) {
                        return onServer.contains(folder);
                    }

                    @Override
                    public void deleteOnServer(String folder) throws IOException {
                        client.deleteFolder(folder);
                    }

                    @Override
                    public boolean deleteHere(String folder) {
                        final File local = new File(root, folder);
                        // its sync state too: a profile made again under the name starts afresh
                        final File state = stateFile(c, folder, local);
                        state.delete();
                        deleteTree(new File(state.getPath() + ".base"));
                        if (!local.isDirectory()) {
                            return false;
                        }
                        synchronized (FolderSync.LOCAL_FILES) {
                            deleteTree(local);
                        }
                        return !local.exists();
                    }
                });
        // told: what is left waiting is only what the reader did meanwhile
        synchronized (PROFILE_NEWS) {
            final Set<String> stillDeleted = new TreeSet<>(prefs(c).getStringSet(KEY_PROFILES_DELETED, Collections.<String>emptySet()));
            final Set<String> stillRevived = new TreeSet<>(prefs(c).getStringSet(KEY_PROFILES_REVIVED, Collections.<String>emptySet()));
            stillDeleted.removeAll(deleted);
            stillRevived.removeAll(revived);
            prefs(c).edit().putStringSet(KEY_PROFILES_DELETED, stillDeleted).putStringSet(KEY_PROFILES_REVIVED, stillRevived).apply();
        }
        return result;
    }

    private static void deleteTree(File file) {
        final File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        if (file.exists() && !file.delete()) {
            LOG.d("WebDav", "not deleted", file);
        }
    }

    /**
     * Sends the files of the profile changed here since the last sync: found on the device, so
     * nothing at all is asked of the server when there are none.
     */
    static synchronized FolderSync.Result pushDirty(Context c) throws IOException {
        AppProfile.init(c);
        final WebDavClient client = client(c);
        final FolderSync profile = profileSync(c, client, currentProfile(), null);
        final Set<String> dirty = profile.dirtyPaths();
        // the reading log grows with every page: it goes when a reader closes (pushStats)
        dirty.removeIf(WebDav::isStats);
        if (dirty.isEmpty()) {
            return new FolderSync.Result();
        }
        final FolderSync.Result result = profile.syncPaths(dirty);
        if (result.uploaded > 0) {
            touchMarker(c, client);
        }
        log("push", result);
        return result;
    }

    /**
     * This device's reading log (F-007), changed files only. The change marker is not touched:
     * the other devices take the log at their next full sync instead of pulling at once.
     */
    static synchronized void pushStats(Context c) {
        try {
            AppProfile.init(c);
            final FolderSync profile = profileSync(c, client(c), currentProfile(), null);
            final Set<String> dirty = profile.dirtyPaths();
            dirty.removeIf(path -> !isStats(path));
            if (!dirty.isEmpty()) {
                log("stats", profile.syncPaths(dirty));
            }
        } catch (Exception e) {
            LOG.d("WebDav stats", e.getMessage());
        }
    }

    private static boolean isStats(String path) {
        return path.startsWith(com.foobnix.stats.StatsLog.FOLDER + "/");
    }

    /** The settings shared by every device, merged with the server's (three small files). */
    static synchronized void pushSettings(Context c) throws IOException {
        AppProfile.init(c);
        final WebDavClient client = client(c);
        final Summary summary = new Summary();
        SharedSettings.sync(c, client, summary);
        if (summary.uploaded > 0) {
            touchMarker(c, client);
        }
        if (summary.hasErrors()) {
            LOG.d("WebDav settings", summary.errors);
        }
    }

    /** The files a book is read with, relative to the profile folder: position, bookmarks, AI, marks, study, map, assist. */
    static List<String> bookFiles(String bookPath) {
        return Arrays.asList(AppProfile.APP_PROGRESS_JSON, AppProfile.APP_BOOKMARKS_JSON,
                AiStore.profilePath(AiHighlights.bookName(bookPath)),
                com.foobnix.annotation.MarksStore.profilePath(AiHighlights.bookName(bookPath)),
                com.foobnix.study.StudyStore.profilePath(AiHighlights.bookName(bookPath)),
                com.foobnix.bookmap.MapStore.profilePath(AiHighlights.bookName(bookPath)),
                com.foobnix.assist.AssistStore.profilePath(AiHighlights.bookName(bookPath)));
    }

    /**
     * Syncs the files of one book, both ways and nothing deleted: what another device did with
     * it comes here, what this one did goes up.
     */
    static synchronized FolderSync.Result pullBook(Context c, String bookPath) throws IOException {
        AppProfile.init(c);
        final WebDavClient client = client(c);
        final String note = SyncEvents.noteNow();
        final FolderSync.Result result = profileSync(c, client, currentProfile(), null).syncPaths(bookFiles(bookPath));
        if (result.uploaded > 0) {
            touchMarker(c, client);
        }
        if (result.errors.isEmpty()) {
            SyncEvents.pulled(note, bookPath);
        }
        log("book", result);
        return result;
    }

    /**
     * The reader cleared a book's AI results: these profile files (relative paths) are deleted
     * here and, with WebDAV on, on the server at once, "Wi-Fi only" or not (a few small requests
     * the reader asked for). With the server out of reach they are deleted here and the server's
     * copies go at the next sync ({@link FolderSync#deletePaths}); {@link FolderSync.Result#errors}
     * then names them.
     */
    public static synchronized FolderSync.Result deleteProfileFiles(Context c, List<String> paths) throws IOException {
        AppProfile.init(c);
        if (!isEnabled(c)) {
            final FolderSync.Result result = new FolderSync.Result();
            result.deletedLocal = deleteProfileFilesHere(c, paths);
            return result;
        }
        final WebDavClient client = client(c);
        final FolderSync profile = profileSync(c, client, currentProfile(), null);
        final FolderSync.Result result = profile.deletePaths(paths);
        try {
            // the other devices learn of the clear and delete their copies, and send none back
            final FolderSync.Result list = profile.syncPaths(java.util.Collections.singletonList(com.foobnix.ai.AiClears.FILE));
            result.uploaded += list.uploaded;
            result.errors.addAll(list.errors);
        } catch (IOException e) {
            result.errors.add(com.foobnix.ai.AiClears.FILE + ": " + e.getMessage());
        }
        if (result.deletedRemote > 0 || result.uploaded > 0) {
            try {
                touchMarker(c, client);
            } catch (IOException e) {
                LOG.d("WebDav", "marker", e.getMessage());
            }
        }
        log("clear", result);
        return result;
    }

    /**
     * The device's half of {@link #deleteProfileFiles}, for a caller that will not keep the reader
     * waiting for the server: these profile files are deleted here, now. It does not wait for a
     * running sync (no lock but the files' own), so the reader sees the results gone at once;
     * {@link #deleteProfileFiles}, called after it, removes the server's copies (and a copy a sync
     * running in between brought back). Returns how many files were deleted.
     */
    public static int deleteProfileFilesHere(Context c, List<String> paths) throws IOException {
        AppProfile.init(c);
        int deleted = 0;
        synchronized (FolderSync.LOCAL_FILES) {
            for (String path : paths) {
                final File file = new File(AppProfile.SYNC_FOLDER_PROFILE, path);
                if (file.isFile()) {
                    if (!file.delete() && file.exists()) {
                        throw new IOException("cannot delete " + file);
                    }
                    deleted++;
                }
            }
        }
        com.foobnix.android.utils.IO.invalidateCache();
        return deleted;
    }

    /** True when another device sent something since this one last looked (one small request). */
    static boolean markerChanged(Context c) throws IOException {
        return newMarker(c) != null;
    }

    /** The marker's tag when no full sync of this device saw it yet, else null (one small request). */
    static synchronized String newMarker(Context c) throws IOException {
        final WebDavClient.Entry entry = client(c).stat(currentProfile() + "/" + MARKER);
        final String tag = entry == null ? "" : FolderSync.tag(entry);
        return tag.equals(prefs(c).getString(KEY_MARKER_SEEN, "")) ? null : tag;
    }

    /**
     * Tells the other devices this one sent something. The last word is the app's version
     * ({@code v...}): how another program that writes this profile can tell a device on old code.
     */
    private static void touchMarker(Context c, WebDavClient client) throws IOException {
        final File temp = new File(c.getCacheDir(), "webdav" + MARKER);
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write((Build.MODEL + " " + System.currentTimeMillis() + " v" + Apps.getVersionName(c))
                    .getBytes(StandardCharsets.UTF_8));
        }
        try {
            client.upload(temp, currentProfile() + "/" + MARKER);
        } finally {
            temp.delete();
        }
        // a write by another device in this very moment is taken for ours: the 15 min sync catches it
        seeMarker(c, client);
    }

    private static void seeMarker(Context c, WebDavClient client) throws IOException {
        final WebDavClient.Entry entry = client.stat(currentProfile() + "/" + MARKER);
        prefs(c).edit().putString(KEY_MARKER_SEEN, entry == null ? "" : FolderSync.tag(entry)).apply();
    }

    /** Into the sync log the settings show, when something moved. */
    private static void log(String what, FolderSync.Result result) {
        if (result.uploaded + result.downloaded + result.deletedLocal + result.deletedRemote == 0 && result.errors.isEmpty()) {
            return;
        }
        synchronized (GFile.debugOut) {
            GFile.debugOut.append("\n WebDAV ").append(what).append(": ").append(result);
            for (String error : result.errors) {
                GFile.debugOut.append("\n  ").append(error);
            }
        }
    }

    /** The books on the server, mirrored on demand into Yggdrasil/Books. */
    public static FolderSync books(Context c, WebDavClient client) {
        return new FolderSync(client, AppProfile.SYNC_FOLDER_BOOKS, BOOKS, stateFile(c, BOOKS, AppProfile.SYNC_FOLDER_BOOKS), FolderSync.Mode.ON_DEMAND, null);
    }

    /** Checks the settings: the folder can be listed (it is created when missing). */
    public static String testConnection(String url, String user, String password) {
        try {
            final WebDavClient client = new WebDavClient(url, user, password);
            List<WebDavClient.Entry> entries;
            try {
                entries = client.list("");
            } catch (WebDavClient.WebDavException e) {
                if (e.code != 404) {
                    throw e;
                }
                client.mkdirs("");
                entries = client.list("");
            }
            return null == entries ? "" : String.valueOf(entries.size());
        } catch (IllegalArgumentException e) {
            return "!" + e.getMessage();
        } catch (WebDavClient.WebDavException e) {
            return "!" + (e.code == 401 ? "401 wrong user or password" : e.getMessage());
        } catch (IOException e) {
            return "!" + e.getMessage();
        }
    }

    private static FolderSync profileSync(Context c, WebDavClient client, String profile, FolderSync.Filter filter) {
        final File local = new File(AppProfile.SYNC_FOLDER_ROOT, profile);
        return new FolderSync(client, local, profile, stateFile(c, profile, local), FolderSync.Mode.MIRROR, filter)
                .withMerger(ProfileMerge.MERGER).withRetired(com.foobnix.ai.AiFolders.retired())
                .withCleared(com.foobnix.ai.AiClears.forFolder(local));
    }

    /**
     * The folders the AI results left ({@code assist/}, {@code study/}, {@code map/}) are removed
     * from the server once nothing is in them: asked only while the server still has one (or its
     * parked copy). Renamed first, deleted after ({@link RetiredFolders}): a file a device on an
     * older version uploads in between is not lost with the folder.
     */
    private static void deleteEmptyAiFolders(final WebDavClient client, FolderSync sync, String profile) {
        final RetiredFolders.Server server = new RetiredFolders.Server() {
            @Override
            public List<WebDavClient.Entry> list(String folder) throws IOException {
                return client.list(folder);
            }

            @Override
            public void moveFolder(String from, String to) throws IOException {
                client.moveFolder(from, to);
            }

            @Override
            public void move(String from, String to) throws IOException {
                client.move(from, to);
            }

            @Override
            public void deleteFolder(String path) throws IOException {
                client.deleteFolder(path);
            }
        };
        final Set<String> onServer = sync.getLastRemoteFolders();
        for (String old : com.foobnix.ai.AiFolders.oldFolders()) {
            try {
                final boolean there = onServer.contains(old);
                final boolean parked = onServer.contains(RetiredFolders.parked(old));
                if (there || parked) {
                    RetiredFolders.remove(server, profile + "/" + old, there, parked);
                }
            } catch (IOException e) {
                LOG.d("WebDav", "old AI folder", old, e.getMessage());
            }
        }
    }

    /**
     * The old per-device folders this device merged into the profile folder
     * ({@link ProfileMigration}): gone from the server too, so no device brings them back.
     */
    private static void deleteMigratedFolders(WebDavClient client, File local, String profile, Summary summary) {
        try {
            for (String name : ProfileMigration.pendingOnServer(local)) {
                client.deleteFolder(profile + "/" + name);
                ProfileMigration.deletedOnServer(local, name);
                summary.deletedRemote++;
            }
        } catch (IOException e) {
            summary.errors.append(profile).append(": ").append(e.getMessage()).append('\n');
        }
    }

    /**
     * When a book opens: the shared reading positions alone are synced, in the background. The
     * book does not wait for it (DHP 2026-12-03: "don't make the reader wait any moment"):
     * {@code done} runs on the sync's thread once it is over, with whether the server answered,
     * and {@link OpenPositions} moves the open book there if the reader has not moved yet.
     * Wi-Fi only without Wi-Fi, WebDAV off, or while a full sync runs (it brings the positions
     * anyway), nothing starts and false comes back. With the server out of reach it does start.
     */
    public static boolean refreshPositionsAsync(final Context c, final PositionsDone done) {
        if (!isEnabled(c) || AppProfile.SYNC_FOLDER_ROOT == null
                || (BookCSS.get().isSyncWifiOnly && !Apps.isWifiEnabled(c))) {
            return false;
        }
        if (fullSyncRunning) {
            return false;
        }
        final String profile = currentProfile();
        new Thread(() -> {
            boolean ok = false;
            // one sync of a profile at a time: they share its state file
            synchronized (WebDav.class) {
                try {
                    final FolderSync.Result r = profileSync(c, client(c), profile, null)
                            .syncPaths(Collections.singleton(AppProfile.APP_PROGRESS_JSON));
                    if (r.changedLocal()) {
                        SharedBooks.preloadAll(true);
                    }
                    // a server out of reach is in the errors, not thrown
                    ok = r.errors.isEmpty();
                } catch (Exception e) {
                    LOG.d("WebDav positions", e.getMessage());
                }
            }
            if (done != null) {
                done.done(ok);
            }
        }, "@T webdav positions").start();
        return true;
    }

    /** The end of {@link #refreshPositionsAsync}. */
    public interface PositionsDone {
        /** @param ok this device's copy is the server's now; false when it could not be asked */
        void done(boolean ok);
    }

    /**
     * The sync state of each folder, per server and local folder: another server, or the Yggdrasil
     * folder moved elsewhere, starts from scratch (copying, never deleting).
     */
    static File stateFile(Context c, String folder, File local) {
        return new File(new File(c.getFilesDir(), "webdav"), stateKey(c, local) + "-" + folder + ".txt");
    }

    private static String stateKey(Context c, File local) {
        final String key = getUrl(c) + "|" + getUser(c) + "|" + local.getAbsolutePath();
        return Integer.toHexString(key.hashCode());
    }
}
