package com.foobnix.model;

import android.content.Context;

import com.foobnix.ai.AiSettings;
import com.foobnix.android.utils.LOG;
import com.foobnix.webdav.WebDav;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The WebDAV account and the AI keys, kept also in {@code <profile>/.local/secrets.json} (text:
 * {@link SecretsFile}), so a reinstall of the app, which wipes its private preferences, finds them
 * again. The private preferences ({@code webdav}, {@code ai}) stay what the app reads; the file is
 * read only while they were never set on this install.
 * <p>
 * The file never leaves the device: {@code .local} is a hidden folder, which the WebDAV sync
 * never uploads or downloads ({@code FolderSync.accept}), and the Google Drive sync and backup
 * zips leave it out ({@link StoragePaths#isDeviceOnly}). Values are obfuscated, not encrypted.
 */
public final class LocalSecrets {

    static final String FILE = "secrets.json";
    private static final String WEBDAV_URL = "webdav.url";
    private static final String WEBDAV_USER = "webdav.user";
    private static final String WEBDAV_PASSWORD = "webdav.password";
    private static final String WEBDAV_ENABLED = "webdav.enabled";
    private static final String AI = "ai.";

    private LocalSecrets() {
    }

    static File file() {
        final File profile = AppProfile.SYNC_FOLDER_PROFILE;
        return profile == null ? null : new File(new File(profile, StoragePaths.LOCAL_FOLDER), FILE);
    }

    /** What this device has now, as the file holds it. */
    private static Map<String, String> current(Context c) {
        final Map<String, String> out = new LinkedHashMap<>();
        out.put(WEBDAV_URL, WebDav.getUrl(c));
        out.put(WEBDAV_USER, WebDav.getUser(c));
        out.put(WEBDAV_PASSWORD, WebDav.getPassword(c));
        out.put(WEBDAV_ENABLED, WebDav.isSwitchOn(c) ? "true" : "");
        for (Map.Entry<String, String> e : AiSettings.keys(c).entrySet()) {
            out.put(AI + e.getKey(), e.getValue());
        }
        return out;
    }

    private static Map<String, String> stored(File f) {
        if (f == null || !f.isFile()) {
            return new LinkedHashMap<>();
        }
        try {
            return SecretsFile.parse(StorageSetup.read(f));
        } catch (Exception e) {
            LOG.e(e);
            return new LinkedHashMap<>();
        }
    }

    /**
     * After the profile folder is known: what was never set on this install (a reinstall) comes
     * back from the file; then the file is brought up to date with this device.
     */
    public static synchronized void sync(Context c) {
        if (c == null) {
            return;
        }
        try {
            final Map<String, String> stored = stored(file());
            if (!stored.isEmpty()) {
                final String url = stored.get(WEBDAV_URL);
                if (url != null && !WebDav.hasSavedAccount(c)) {
                    LOG.d("LocalSecrets", "WebDAV account restored from the profile folder");
                    WebDav.save(c, url, value(stored, WEBDAV_USER), value(stored, WEBDAV_PASSWORD),
                            "true".equals(stored.get(WEBDAV_ENABLED)));
                }
                final Map<String, String> keys = new LinkedHashMap<>();
                for (String name : AiSettings.KEYS) {
                    final String key = stored.get(AI + name);
                    if (key != null) {
                        keys.put(name, key);
                    }
                }
                AiSettings.restoreKeys(c, keys);
            }
            save(c);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    private static String value(Map<String, String> map, String key) {
        final String v = map.get(key);
        return v == null ? "" : v;
    }

    /** Writes the file when it differs from what this device has (nothing written for nothing). */
    public static synchronized void save(Context c) {
        if (c == null) {
            return;
        }
        final File f = file();
        if (f == null) {
            return;
        }
        try {
            final Map<String, String> now = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : current(c).entrySet()) {
                if (e.getValue() != null && !e.getValue().isEmpty()) {
                    now.put(e.getKey(), e.getValue());
                }
            }
            if (now.isEmpty() && !f.exists()) {
                return;
            }
            if (now.equals(stored(f))) {
                return;
            }
            StorageSetup.write(f, SecretsFile.format(now));
            // a hidden folder no media scanner or gallery should index
            final File nomedia = new File(f.getParentFile(), ".nomedia");
            if (!nomedia.exists()) {
                nomedia.createNewFile();
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }
}
