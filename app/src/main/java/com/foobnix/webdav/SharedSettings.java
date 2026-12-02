package com.foobnix.webdav;

import android.content.Context;

import com.foobnix.ai.AiSettings;
import com.foobnix.android.utils.LOG;
import com.foobnix.model.AppProfile;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.model.BookCSS;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Settings shared by all the user's devices through WebDAV: app settings ({@link AppState}),
 * book-view settings ({@link BookCSS}) and AI settings ({@link AiSettings}, without the API keys,
 * which stay on each device). Each is a JSON file in {@code profile.<name>/.shared/} on the server,
 * merged setting by setting ({@link SettingsMerge}) against the copy this device merged last.
 * Design: .agents/planning/settings-sync-design.md.
 */
final class SharedSettings {

    static final String FOLDER = ".shared";
    static final String STATE = "app-State.json";
    static final String CSS = "app-CSS.json";
    static final String AI = "app-AI.json";

    /** Names of settings that belong to one device (D8): folders, paths, brightness... */
    private static final Pattern LOCAL_NAME = Pattern.compile("(?i)(.*path.*|.*folder|.*hash.*|.*bright.*|.*brigt.*)");
    private static final Set<String> LOCAL = new HashSet<>(Arrays.asList(
            "orientation", "pagesInMemory", "pageQuality", "isJavaZip", "isEnableAccessibility", "isEditMode",
            "isLoaded", "selectedText", "versionNew", "fontExtractTime", "tabPositionInRecentDialog",
            "widgetItemsCount", "searchQuery", "isFirstTime"));
    /**
     * Settings whose names only look like a device's (a "path" or "folder" in the name): shared.
     * The assisted-reading switches ({@code isAssist*}) are always shared, so a new switch named
     * like {@code isAssistPath} cannot fall to this device alone.
     */
    private static final Set<String> SHARED_ANYWAY = new HashSet<>(Arrays.asList(
            "isDisplayAllFilesInFolder", "createBookNameFolder"));

    private SharedSettings() {
    }

    static boolean isDeviceLocal(String name) {
        if (name.startsWith("isAssist") || SHARED_ANYWAY.contains(name)) {
            return false;
        }
        return LOCAL.contains(name) || LOCAL_NAME.matcher(name).matches();
    }

    /** The settings step of a sync; problems are written into the summary, never thrown. */
    static void sync(Context c, WebDavClient client, WebDav.Summary summary) {
        final String folder = AppProfile.PROFILE_PREFIX + AppProfile.getCurrent() + "/" + FOLDER;
        syncObject(c, client, folder, STATE, AppState.get(), AppProfile.syncState, summary);
        syncObject(c, client, folder, CSS, BookCSS.get(), AppProfile.syncCSS, summary);
        try {
            try {
                syncAi(c, client, folder + "/" + AI);
            } catch (FolderSync.ServerCopyChanged e) {
                // another device wrote it while this one merged: merged once more with its copy
                syncAi(c, client, folder + "/" + AI);
            }
        } catch (Exception e) {
            LOG.e(e);
            summary.errors.append(FOLDER).append('/').append(AI).append(": ").append(e.getMessage()).append('\n');
        }
    }

    private static void syncObject(Context c, WebDavClient client, String folder, String name, Object settings,
                                   File localFile, WebDav.Summary summary) {
        try {
            try {
                syncObjectOnce(c, client, folder, name, settings, localFile, summary);
            } catch (FolderSync.ServerCopyChanged e) {
                // another device wrote it while this one merged: merged once more with its copy
                syncObjectOnce(c, client, folder, name, settings, localFile, summary);
            }
        } catch (Exception e) {
            LOG.e(e);
            summary.errors.append(FOLDER).append('/').append(name).append(": ").append(e.getMessage()).append('\n');
        }
    }

    private static void syncObjectOnce(Context c, WebDavClient client, String folder, String name, Object settings,
                                       File localFile, WebDav.Summary summary) throws Exception {
        final String path = folder + "/" + name;
        final Remote remote = download(c, client, path);
        final File baseFile = WebDav.stateFile(c, "shared-" + name, AppProfile.SYNC_FOLDER_PROFILE);
        final Map<String, String> local = fieldsOf(settings);
        final long localTime = localFile == null ? 0 : localFile.lastModified();
        final SettingsMerge.Result result = SettingsMerge.merge(read(baseFile), local, remote.values,
                remote.time == 0 || localTime > remote.time);
        if (settings instanceof AppState) {
            forestOldTint(result, remote.values);
        }

        if (!result.fromRemote.isEmpty()) {
            final Map<String, String> values = new HashMap<>();
            for (String key : result.fromRemote) {
                values.put(key, result.merged.get(key));
            }
            apply(settings, values);
            if (settings instanceof AppState) {
                AppState.get().save(c);
            } else if (settings instanceof BookCSS) {
                BookCSS.get().save(c);
            }
            summary.downloaded++;
        }
        if (remote.values == null || !result.merged.equals(remote.values)) {
            upload(c, client, path, result.merged, remote.entry);
            summary.uploaded++;
        }
        write(baseFile, result.merged);
    }

    /**
     * AI settings, merged like the others. The API keys are not shared any more (each device keeps
     * its own, also in its profile folder: {@code model.LocalSecrets}): this device never reads or
     * writes a key here. A key an older version sealed into the server's copy is passed through as
     * it is, so a device still on that version neither loses its key nor sees it change.
     */
    private static void syncAi(Context c, WebDavClient client, String path) throws Exception {
        final File baseFile = WebDav.stateFile(c, "shared-" + AI, AppProfile.SYNC_FOLDER_PROFILE);

        final Map<String, String> local = withoutKeys(AiSettings.shared(c));
        final Remote remote = download(c, client, path);
        final Map<String, String> remoteValues = remote.values == null ? null : withoutKeys(remote.values);
        final Map<String, String> base = read(baseFile);

        final long remoteTime = remote.time;
        final SettingsMerge.Result result = SettingsMerge.merge(base == null ? null : withoutKeys(base), local,
                remoteValues, remoteTime == 0 || AiSettings.modified(c) > remoteTime);

        if (!result.fromRemote.isEmpty()) {
            final Map<String, String> values = new HashMap<>();
            for (String key : result.fromRemote) {
                values.put(key, result.merged.get(key));
            }
            AiSettings.applyShared(c, values);
        }
        if (remoteValues == null || !result.merged.equals(remoteValues)) {
            final Map<String, String> out = new LinkedHashMap<>(result.merged);
            if (remote.values != null) {
                for (Map.Entry<String, String> e : remote.values.entrySet()) {
                    if (isKey(e.getKey())) {
                        out.put(e.getKey(), e.getValue());
                    }
                }
            }
            upload(c, client, path, out, remote.entry);
        }
        write(baseFile, result.merged);
    }

    private static Map<String, String> withoutKeys(Map<String, String> values) {
        final Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (!isKey(e.getKey())) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    private static boolean isKey(String name) {
        return name.endsWith(".key");
    }

    /** The shared settings of a settings object, as text (same fields as its own JSON file). */
    static final String TINT = "tintThemeColor";
    static final String TINT_MIGRATED = "isTintForest2";

    /**
     * "Forest and gold" (AppState.load moves a local old indigo to the forest once): a server copy
     * written before that, which still holds the old default indigo, would bring it back, above all
     * on a reinstall, where the server copy wins. Its indigo becomes the forest; an indigo from a
     * device that already moved (it shares {@code isTintForest2}) was picked and is kept.
     */
    static void forestOldTint(SettingsMerge.Result result, Map<String, String> remote) {
        if (remote == null || !result.fromRemote.contains(TINT) || "true".equals(remote.get(TINT_MIGRATED))) {
            return;
        }
        final String value = result.merged.get(TINT);
        if (String.valueOf(CanvasLook.OLD_DEFAULT_THEME_COLOR).equals(value)) {
            result.merged.put(TINT, String.valueOf(CanvasLook.ACCENT));
        }
    }

    static Map<String, String> fieldsOf(Object settings) throws IllegalAccessException {
        final Map<String, String> out = new LinkedHashMap<>();
        for (Field f : settings.getClass().getDeclaredFields()) {
            if (!isShared(f)) {
                continue;
            }
            final Object value = f.get(settings);
            if (value != null) {
                out.put(f.getName(), String.valueOf(value));
            }
        }
        return out;
    }

    /** Sets fields by name from text; a field this build lacks or a bad value is skipped. */
    static void apply(Object settings, Map<String, String> values) {
        for (Map.Entry<String, String> e : values.entrySet()) {
            try {
                final Field f = settings.getClass().getDeclaredField(e.getKey());
                if (!isShared(f)) {
                    continue;
                }
                final String v = e.getValue();
                final Class<?> type = f.getType();
                if (type == int.class) {
                    f.setInt(settings, Integer.parseInt(v));
                } else if (type == long.class) {
                    f.setLong(settings, Long.parseLong(v));
                } else if (type == float.class) {
                    f.setFloat(settings, Float.parseFloat(v));
                } else if (type == boolean.class) {
                    f.setBoolean(settings, Boolean.parseBoolean(v));
                } else if (type == String.class) {
                    f.set(settings, v);
                }
            } catch (NoSuchFieldException | IllegalAccessException | NumberFormatException ignored) {
                // a setting of another build, or damaged: this device keeps its own
            }
        }
    }

    static boolean isShared(Field f) {
        final int m = f.getModifiers();
        if (Modifier.isStatic(m) || Modifier.isPrivate(m) || Modifier.isTransient(m) || Modifier.isFinal(m)) {
            return false;
        }
        final Class<?> t = f.getType();
        if (t != int.class && t != long.class && t != float.class && t != boolean.class && t != String.class) {
            return false;
        }
        return !isDeviceLocal(f.getName());
    }

    private static final class Remote {
        Map<String, String> values;
        long time;
        /** The server copy merged with, null when there was none: the upload goes only over it. */
        WebDavClient.Entry entry;
    }

    private static Remote download(Context c, WebDavClient client, String path) throws IOException, JSONException {
        final Remote remote = new Remote();
        final WebDavClient.Entry entry = client.stat(path);
        if (entry == null || entry.directory) {
            return remote;
        }
        final File temp = new File(c.getCacheDir(), "webdav-shared.json");
        try {
            client.download(path, temp);
            remote.values = parse(readText(temp));
            remote.time = entry.lastModified;
            remote.entry = entry;
        } finally {
            temp.delete();
        }
        return remote;
    }

    /**
     * Uploads over the copy {@code known} merged with, only if no device wrote it since
     * ({@link FolderSync.ServerCopyChanged}): the last writer no longer drops another's change.
     */
    private static void upload(Context c, WebDavClient client, String path, Map<String, String> values,
                               WebDavClient.Entry known) throws IOException {
        final File temp = new File(c.getCacheDir(), "webdav-shared-up.json");
        try {
            writeText(temp, new JSONObject(values).toString());
            FolderSync.sendIfUnchanged(client, temp, path, known);
        } finally {
            temp.delete();
        }
    }

    private static Map<String, String> read(File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            return parse(readText(file));
        } catch (Exception e) {
            LOG.e(e);
            return null;
        }
    }

    private static void write(File file, Map<String, String> values) throws IOException {
        final File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create " + parent);
        }
        writeText(file, new JSONObject(values).toString());
    }

    private static Map<String, String> parse(String json) throws JSONException {
        final JSONObject o = new JSONObject(json);
        final Map<String, String> out = new LinkedHashMap<>();
        final Iterator<String> keys = o.keys();
        while (keys.hasNext()) {
            final String key = keys.next();
            if (!o.isNull(key)) {
                out.put(key, String.valueOf(o.get(key)));
            }
        }
        return out;
    }

    private static String readText(File file) throws IOException {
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

    private static void writeText(File file, String text) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
