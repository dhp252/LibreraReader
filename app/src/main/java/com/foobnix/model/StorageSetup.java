package com.foobnix.model;

import android.content.Context;
import android.os.Environment;

import com.foobnix.android.utils.IO;
import com.foobnix.android.utils.LOG;
import com.foobnix.webdav.FolderSync;
import com.foobnix.webdav.WebDav;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The app's folders on the device (rules in {@link StoragePaths}):
 * <ul>
 * <li>{@link #findExisting}: on a first run (no saved profile, e.g. after a reinstall) the
 * profiles already on the device are used, in {@code Yggdrasil/} or the old {@code Librera/},
 * the one that holds data first; nothing is downloaded and no demo profile is made.</li>
 * <li>{@link #migrateOnce}: an install whose saved paths point at the old default folders has
 * them renamed once ({@code <storage>/Librera} to {@code <storage>/Yggdrasil},
 * {@code Download/Librera} to {@code Download/Yggdrasil}; same volume, one rename, never a copy)
 * and the saved paths under them rewritten. A failed rename keeps the old folder in use.</li>
 * </ul>
 */
public final class StorageSetup {

    private static final String TAG = "StorageSetup";

    private StorageSetup() {
    }

    public static File storage() {
        return Environment.getExternalStorageDirectory();
    }

    public static File newRoot() {
        return new File(storage(), StoragePaths.NEW_NAME);
    }

    public static File oldRoot() {
        return new File(storage(), StoragePaths.OLD_NAME);
    }

    /** A root folder and the profile to open in it. */
    public static final class Choice {
        public final String root;
        public final String profile;
        /** The profile holds AI results, progress, bookmarks or recent books. */
        public final boolean hasData;

        Choice(String root, String profile, boolean hasData) {
            this.root = root;
            this.profile = profile;
            this.hasData = hasData;
        }

        public boolean same(String root, String profile) {
            return samePath(root, new File(this.root)) && this.profile.equals(profile);
        }
    }

    /**
     * The profile to open among those already on the device, in {@code Yggdrasil/} and the old
     * {@code Librera/} together ({@link StoragePaths#pick}): one that holds data beats an empty
     * one, then the one this device used last. Null when there is none. Needs the storage
     * permission: without it the folders cannot be seen.
     */
    public static Choice findExisting() {
        final List<StoragePaths.Found> found = new ArrayList<>();
        for (File root : new File[]{newRoot(), oldRoot()}) {
            for (String name : profilesIn(root)) {
                final File profile = new File(root, AppProfile.PROFILE_PREFIX + name);
                found.add(new StoragePaths.Found(root.getPath(), name, lastUsed(profile), StoragePaths.userData(profile)));
            }
        }
        final StoragePaths.Found pick = StoragePaths.pick(found);
        if (pick == null) {
            return null;
        }
        LOG.d(TAG, "found", found.size(), pick.root, pick.name, pick.data);
        return new Choice(pick.root, pick.name, pick.data > 0);
    }

    static List<String> profilesIn(File root) {
        final File[] files = root.listFiles();
        if (files == null) {
            return Collections.emptyList();
        }
        final List<String> names = new ArrayList<>();
        for (File f : files) {
            final String name = f.getName();
            if (f.isDirectory() && name.startsWith(AppProfile.PROFILE_PREFIX) && name.length() > AppProfile.PROFILE_PREFIX.length()) {
                names.add(name.substring(AppProfile.PROFILE_PREFIX.length()));
            }
        }
        return names;
    }

    /**
     * When this device used a profile last: its device-only settings ({@code .device/}, written on
     * every save here and never synced); 0 when this device never used it.
     */
    static long lastUsed(File profile) {
        final File device = new File(profile, ProfileMigration.DEVICE_FOLDER);
        long time = 0;
        for (String name : new String[]{AppProfile.APP_STATE_JSON, AppProfile.APP_CSS_JSON}) {
            time = Math.max(time, new File(device, name).lastModified());
        }
        return time;
    }

    /**
     * Moves the old default folders once (the first time the app can write to the storage), and
     * rewrites the saved paths that point into them. See the class comment.
     */
    public static void migrateOnce(Context c, AppSP sp) {
        if (sp.storageMigrated) {
            return;
        }
        sp.storageMigrated = true;
        try {
            final File oldMain = oldRoot();
            final File newMain = newRoot();
            if (samePath(sp.rootPath1, oldMain)) {
                if (move(oldMain, newMain)) {
                    sp.rootPath1 = newMain.getPath();
                    sp.lastBookPath = StoragePaths.rewrite(sp.lastBookPath, oldMain.getPath(), newMain.getPath());
                    try {
                        WebDav.moveSyncState(c, oldMain, newMain);
                    } catch (Exception e) {
                        LOG.e(e);
                    }
                    rewriteProfiles(newMain, oldMain, newMain);
                }
            } else {
                LOG.d(TAG, "root chosen by the user, left as it is", sp.rootPath1);
            }

            final File oldDownloads = new File(AppProfile.DOWNLOADS_DIR, StoragePaths.OLD_NAME);
            final File newDownloads = new File(AppProfile.DOWNLOADS_DIR, StoragePaths.NEW_NAME);
            if (move(oldDownloads, newDownloads)) {
                sp.lastBookPath = StoragePaths.rewrite(sp.lastBookPath, oldDownloads.getPath(), newDownloads.getPath());
                rewriteProfiles(new File(sp.rootPath1), oldDownloads, newDownloads);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        sp.save();
    }

    private static boolean samePath(String path, File file) {
        if (path == null) {
            return false;
        }
        String p = path;
        while (p.length() > 1 && p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return p.equals(file.getPath()) || p.equals(file.getAbsolutePath());
    }

    /** True when the saved paths should now point at {@code to}. */
    private static boolean move(File from, File to) {
        switch (StoragePaths.decide(from.exists(), to.exists())) {
            case RENAME:
                if (from.renameTo(to)) {
                    LOG.d(TAG, "renamed", from, to);
                    return true;
                }
                LOG.d(TAG, "rename failed, the old folder stays in use", from, to);
                return false;
            case KEEP_OLD:
                LOG.d(TAG, "both folders exist, the old one stays in use", from, to);
                return false;
            default:
                return true;
        }
    }

    /**
     * The paths under {@code from} saved in every profile in {@code root}: this device's settings
     * ({@code .device/}), the lists (recent, favorites, bookmarks, tags...) and playlists. Paths
     * are kept both absolute and relative to the storage ({@link MyPath}).
     */
    static void rewriteProfiles(File root, File from, File to) {
        final File[] profiles = root.listFiles();
        if (profiles == null) {
            return;
        }
        final String[][] pairs = {
                {from.getPath(), to.getPath()},
                {MyPath.toRelative(from.getPath()), MyPath.toRelative(to.getPath())}};
        synchronized (FolderSync.LOCAL_FILES) {
            for (File profile : profiles) {
                if (!profile.isDirectory() || !profile.getName().startsWith(AppProfile.PROFILE_PREFIX)) {
                    continue;
                }
                rewriteFiles(profile, pairs, true);
                rewriteFiles(new File(profile, ProfileMigration.DEVICE_FOLDER), pairs, true);
                rewriteFiles(new File(profile, "playlists"), pairs, false);
            }
        }
        IO.invalidateCache();
    }

    private static void rewriteFiles(File folder, String[][] pairs, boolean jsonOnly) {
        final File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (!f.isFile() || (jsonOnly && !f.getName().endsWith(".json"))) {
                continue;
            }
            try {
                final String text = read(f);
                String out = text;
                for (String[] pair : pairs) {
                    if (!pair[0].equals(pair[1])) {
                        out = StoragePaths.rewriteText(out, pair[0], pair[1]);
                    }
                }
                if (!out.equals(text)) {
                    write(f, out);
                    LOG.d(TAG, "paths rewritten", f);
                }
            } catch (IOException e) {
                LOG.e(e);
            }
        }
    }

    static String read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] data = new byte[(int) file.length()];
            int read = 0;
            while (read < data.length) {
                final int n = in.read(data, read, data.length - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
            return new String(data, 0, read, StandardCharsets.UTF_8);
        }
    }

    /** Written beside and renamed over, so a sync never reads it half written. */
    static void write(File file, String text) throws IOException {
        final File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        final File temp = new File(file.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(temp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!temp.renameTo(file)) {
            if (file.exists() && !file.delete()) {
                temp.delete();
                throw new IOException("Cannot replace " + file);
            }
            if (!temp.renameTo(file)) {
                throw new IOException("Cannot write " + file);
            }
        }
    }
}
