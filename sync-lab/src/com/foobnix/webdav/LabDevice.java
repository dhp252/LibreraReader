package com.foobnix.webdav;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;

import com.foobnix.YggdrasilApp;
import com.foobnix.ai.AiStore;
import com.foobnix.android.utils.IO;
import com.foobnix.annotation.Mark;
import com.foobnix.annotation.MarksStore;
import com.foobnix.model.AppBook;
import com.foobnix.model.AppBookmark;
import com.foobnix.model.AppData;
import com.foobnix.model.AppProfile;
import com.foobnix.model.AppSP;
import com.foobnix.model.AppState;
import com.foobnix.model.SimpleMeta;
import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.pdf.info.BookmarksData;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.wrapper.DocumentController;

import org.ebookdroid.common.settings.SettingsManager;
import org.ebookdroid.common.settings.books.SharedBooks;

import java.io.File;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Drives the app's sync classes the way its screens do. The waits (10 s after a page, 60 s between
 * polls) are the lab's to choose, so days of reading take seconds; each run is what
 * {@link SyncEvents} would start when its wait is over.
 */
public final class LabDevice implements synclab.Device {

    public static final int PAGES = 1000;
    private static final String SHELF = "/storage/emulated/0/Books/";

    private Activity app;
    private DocumentController reader;

    @Override
    public void start(File home, String model, String url) {
        Build.MODEL = model;
        app = new Activity(home);
        YggdrasilApp.context = app;
        AppSP.root = new File(home, "Yggdrasil");
        AppProfile.init(app);
        WebDav.save(app, url, "", "", true);
    }

    @Override
    public void open(String book, String how) throws Exception {
        if (!java.util.Arrays.asList("slow", "fast", "cold").contains(how)) {
            throw new IllegalArgumentException("open slow, fast or cold, not " + how);
        }
        close();
        final String path = SHELF + book;
        // the app reads the position, shows the page and only then hears from the server, unless
        // the server is faster than the book ("fast")
        synchronized (WebDav.class) {
            // cold: the app was just started from this book, the full sync of the start is under way
            // and brings the positions, so no sync of the book's own begins
            fullSyncRunning(how.equals("cold"));
            OpenPositions.begin(app, path);
            fullSyncRunning(false);
            // what begin posted runs before the page can show
            Handler.runPosted();
            if (!how.equals("fast")) {
                show(path);
            }
        }
        join("@T webdav positions");
        if (how.equals("fast")) {
            show(path);
        }
        Handler.runPosted();
        if (how.equals("cold")) {
            full();
        } else {
            pull(path);
        }
    }

    private static void fullSyncRunning(boolean on) throws Exception {
        final java.lang.reflect.Field f = WebDav.class.getDeclaredField("fullSyncRunning");
        f.setAccessible(true);
        f.setBoolean(null, on);
    }

    /** What the app does with a sync's result, in {@link SyncEvents} (private there). */
    private static void syncEvents(String method, Class<?>[] types, Object... args) throws Exception {
        final java.lang.reflect.Method m = SyncEvents.class.getDeclaredMethod(method, types);
        m.setAccessible(true);
        m.invoke(null, args);
        Handler.runPosted();
    }

    private void show(String path) {
        final AppBook bs = SettingsManager.getBookSettings(path);
        reader = new DocumentController(app, new File(path), PAGES);
        // in this order in both of the app's readers (HorizontalViewActivity.loadUI, ViewerActivityController)
        BookSync.shown(reader);
        reader.onGoToPage(bs.getCurrentPage(PAGES).viewIndex + 1);
        Handler.runPosted();
        reader.saveCurrentPageAsync();
    }

    /** Waits for a thread the app started on this device. */
    private static void join(String name) throws InterruptedException {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().equals(name) && t.getContextClassLoader() == Thread.currentThread().getContextClassLoader()) {
                t.join();
            }
        }
    }

    @Override
    public boolean turn(int page) {
        if (reader == null || reader.getCurentPageFirst1() == page) {
            return false;
        }
        reader.onGoToPage(page);
        reader.saveCurrentPageAsync();
        return true;
    }

    @Override
    public void close() {
        if (reader != null) {
            reader.saveCurrentPageAsync();
            BookSync.hidden(app);
            reader = null;
        }
    }

    @Override
    public void addBookmark(String id, String book) {
        final AppBookmark b = new AppBookmark(SHELF + book, id, 0.5f);
        BookmarksData.get().add(b);
    }

    @Override
    public boolean removeBookmark(String id) {
        for (AppBookmark b : BookmarksData.get().getAll()) {
            if (id.equals(b.text)) {
                BookmarksData.get().remove(b);
                return true;
            }
        }
        return false;
    }

    @Override
    public void clearBookmarks() {
        BookmarksData.get().cleanBookmarks();
    }

    @Override
    public void addProfile(String name) {
        AppProfile.ceateProfiles(app, name);
        // a book read in it: a profile never used has no file that is synced
        IO.writeObjSync(new File(AppProfile.SYNC_FOLDER_ROOT, AppProfile.PROFILE_PREFIX + name + "/" + AppProfile.APP_PROGRESS_JSON),
                new org.yggdrasil.LinkedJSONObject().put("Dune.epub",
                        new org.yggdrasil.LinkedJSONObject().put("p", 0.5).put("t", System.currentTimeMillis())));
    }

    @Override
    public boolean removeProfile(String name) throws Exception {
        final boolean had = AppProfile.getAllProfiles().contains(name);
        if (had) {
            AppProfile.deleteProfiles(app, name, null);
            join("@T webdav profiles");
        }
        return had;
    }

    @Override
    public void addFavorite(String book) {
        AppData.get().addFavorite(new SimpleMeta(SHELF + book, System.currentTimeMillis()));
    }

    @Override
    public boolean removeFavorite(String book) {
        final boolean had = see().containsKey("favorite " + book);
        AppData.get().removeFavorite(SHELF + book);
        return had;
    }

    @Override
    public void addMark(String id, String book) throws Exception {
        final Mark m = new Mark(id);
        m.quote = "words of " + id;
        m.created = m.time = System.currentTimeMillis();
        m.parts.add(new Mark.Part(1, new float[]{0, 0, 1, 1}));
        MarksStore.get().update(book, marks -> marks.put(id, m));
    }

    @Override
    public boolean removeMark(String id, String book) throws Exception {
        final boolean had = MarksStore.get().load(book).containsKey(id);
        if (had) {
            MarksStore.get().update(book, marks -> marks.remove(id));
        }
        return had;
    }

    @Override
    public void addAi(String id, String book) throws Exception {
        // of another length for most ids; two of the same length: scenarios/ai-both-same-size.txt
        AiStore.get().update(book, data -> data.putSummary(
                new AiStore.Summary(id, "Chapter " + id, "word ".repeat(20 + (id.hashCode() * 31 & 255)), "model", System.currentTimeMillis())));
    }

    @Override
    public void set(String name, String value) throws Exception {
        final java.lang.reflect.Field f = AppState.class.getField(name);
        if (f.getType() == int.class) {
            f.setInt(AppState.get(), Integer.parseInt(value));
        } else {
            f.set(AppState.get(), value);
        }
        AppProfile.save(app);
    }

    @Override
    public void busy(boolean on) {
        AppsConfig.queue.busy = on;
        if (!on) {
            AppsConfig.queue.run();
        }
    }

    @Override
    public void forget() {
        AppsConfig.queue.run();
        if (reader != null) {
            BookSync.hidden(app);
            reader = null;
        }
        SharedBooks.cache.clear();
        SharedBooks.written.clear();
        IO.invalidateCache();
    }

    @Override
    public String push() {
        return run(() -> {
            final FolderSync.Result r = WebDav.pushDirty(app);
            syncEvents("takePositions", new Class<?>[]{FolderSync.Result.class}, r);
            return r.toString();
        });
    }

    @Override
    public String poll() {
        return run(() -> {
            if (!WebDav.markerChanged(app)) {
                return "nothing new";
            }
            return reader != null ? pull(reader.getCurrentBook().getPath()) : full();
        });
    }

    private String pull(String path) {
        return run(() -> {
            final FolderSync.Result r = WebDav.pullBook(app, path);
            syncEvents("takePulled", new Class<?>[]{String.class, Set.class}, path, r.changedHere);
            return r + errors(r.errors);
        });
    }

    /** As WebDavSyncWorker and SyncEvents.fullSynced do. */
    @Override
    public String full() {
        return run(() -> {
            final WebDav.Summary s = WebDav.syncNow(app);
            if (s.changedLocal()) {
                SharedBooks.cache.clear();
                if (reader != null) {
                    final String path = reader.getCurrentBook().getPath();
                    final Set<String> files = new HashSet<>(WebDav.bookFiles(path));
                    BookSync.pulled(path, files);
                }
            }
            Handler.runPosted();
            return "up " + s.uploaded + ", down " + s.downloaded + ", deleted " + (s.deletedLocal + s.deletedRemote)
                    + (s.hasErrors() ? " ERR " + s.errors.toString().trim() : "");
        });
    }

    private static String errors(java.util.List<String> errors) {
        return errors.isEmpty() ? "" : " ERR " + errors;
    }

    private interface Job {
        String run() throws Exception;
    }

    private static String run(Job job) {
        try {
            return job.run();
        } catch (Exception e) {
            return "ERR " + e;
        }
    }

    @Override
    public Map<String, String> see() {
        final Map<String, String> out = new TreeMap<>();
        final org.yggdrasil.LinkedJSONObject progress = IO.readJsonObject(AppProfile.syncProgress);
        for (String book : progress.keySet()) {
            out.put("position " + book, String.valueOf(SharedBooks.loadFromFile(book).getCurrentPage(PAGES).viewIndex + 1));
        }
        for (AppBookmark b : BookmarksData.get().getAll()) {
            out.put("bookmark " + b.text, ExtUtils.getFileName(b.getPath()));
        }
        for (SimpleMeta m : AppData.getSimpleMeta(AppProfile.syncFavorite)) {
            out.put("favorite " + ExtUtils.getFileName(m.getPath()), "yes");
        }
        final File[] marks = new File(AppProfile.SYNC_FOLDER_PROFILE, MarksStore.FOLDER).listFiles((d, n) -> n.endsWith(".json"));
        if (marks != null) {
            for (File f : marks) {
                final String book = f.getName().substring(0, f.getName().length() - 5);
                for (String id : MarksStore.get().load(book).keySet()) {
                    out.put("mark " + id, book);
                }
            }
        }
        final File[] ai = new File(AppProfile.SYNC_FOLDER_PROFILE, AiStore.FOLDER).listFiles((d, n) -> n.endsWith(".json"));
        if (ai != null) {
            for (File f : ai) {
                final String book = f.getName().substring(0, f.getName().length() - 5);
                for (AiStore.Summary s : AiStore.get().load(book).summaries) {
                    out.put("ai " + s.key, book);
                }
            }
        }
        for (String name : AppProfile.getAllProfiles()) {
            out.put("profile " + name, "yes");
        }
        out.put("setting fontSizeSp", String.valueOf(AppState.get().fontSizeSp));
        out.put("setting readColor", AppState.get().readColor);
        return out;
    }
}
