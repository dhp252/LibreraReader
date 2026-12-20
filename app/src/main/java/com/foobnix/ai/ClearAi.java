package com.foobnix.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.widget.Toast;

import com.foobnix.android.utils.LOG;
import com.foobnix.assist.AssistStore;
import com.foobnix.model.AppProfile;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.view.MyProgressDialog;
import com.foobnix.webdav.WebDav;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.Map;

/**
 * "Clear all AI results" of one book (DHP 2026-12-07), on the reader's ✦ menu (More) and on the
 * library's book sheet. After a confirm, everything the AI tools stored for the book goes, here
 * at once ({@link WebDav#deleteProfileFilesHere}) and then on the WebDAV server
 * ({@link WebDav#deleteProfileFiles}, the files of {@link ClearAiPlan#files}; the dialog waits
 * {@link ClearAiPlan#SERVER_WAIT_MS} for that half, then it goes on behind): its AI file (summaries, key
 * passages, the reading goal), its assist file (skeleton, X-ray, zoom levels, pictures, recall,
 * review cards...), its study data and its book map; with them this device's half-done work
 * (whole-book summary parts, a waiting batch) and the book's lines in the library-wide review and
 * Use it lists. Running AI tasks of the book are stopped first.
 * <p>
 * Never the reader's own marks ({@code marks/}, erased by "Erase my annotations"), bookmarks or
 * reading position, nor what the AI wrote into a PDF file itself.
 * <p>
 * The clear is noted in the profile's list of clears ({@link AiClears}), which syncs: no device
 * sends the book's old results back, and each deletes its own copies at its next sync (DHP
 * 2026-12-14: "do not sync back from other device"). {@link #askAll} clears every book at once
 * (the ✦ menu's Danger zone and AI settings).
 */
public final class ClearAi {

    private ClearAi() {
    }

    /** Whether the book has an AI result file on this device (the book sheet's row shows then). No parsing. */
    public static boolean hasResults(String bookPath) {
        try {
            final File profile = AppProfile.SYNC_FOLDER_PROFILE;
            if (bookPath == null || profile == null) {
                return false;
            }
            for (String path : ClearAiPlan.files(AiHighlights.bookName(bookPath))) {
                final File f = new File(profile, path);
                // "{}" holds nothing
                if (f.isFile() && f.length() > 2) {
                    return true;
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return false;
    }

    /**
     * Asks, then clears.
     *
     * @param bookPath the book's file
     * @param cleared  run on the main thread once the results are gone; null for nothing
     */
    public static void ask(final Activity a, final String bookPath, final Runnable cleared) {
        if (a == null || bookPath == null) {
            return;
        }
        final boolean webdav = WebDav.isEnabled(a);
        if (!webdav && !hasResults(bookPath)) {
            // with WebDAV on the server may hold results this device never pulled: asked anyway
            show(new AlertDialog.Builder(a)
                    .setTitle(R.string.clear_ai_title)
                    .setMessage(R.string.clear_ai_none)
                    .setPositiveButton(android.R.string.ok, null));
            return;
        }
        final String message = a.getString(R.string.clear_ai_confirm) + "\n\n"
                + a.getString(webdav ? R.string.clear_ai_confirm_server : R.string.clear_ai_confirm_local) + "\n\n"
                + a.getString(R.string.clear_ai_keep);
        show(new AlertDialog.Builder(a)
                .setTitle(R.string.clear_ai_title)
                .setMessage(message)
                .setPositiveButton(R.string.clear_ai_do, (d, w) -> clear(a, bookPath, cleared))
                .setNegativeButton(R.string.cancel, null));
    }

    private static void clear(final Activity a, final String bookPath, final Runnable cleared) {
        final Context app = a.getApplicationContext();
        final String name = AiHighlights.bookName(bookPath);
        final boolean webdav = WebDav.isEnabled(a);
        // nothing of this book may write a result back while its files go
        AiJobs.cancelFor(a);
        for (String kind : AiTask.KINDS) {
            try {
                // the others wait: the book's own tasks are not queued again (forgetWork lets them go)
                AiWork.cancel(app, AiTask.key(name, kind), false);
            } catch (Exception e) {
                LOG.e(e);
            }
        }
        final long now = System.currentTimeMillis();
        final MyProgressDialog progress = MyProgressDialog.show(a, a.getString(R.string.clear_ai_working));
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            final java.util.List<String> files = ClearAiPlan.files(name);
            String error = null;
            try {
                // noted first: from now on no sync brings the book's old results back (AiClears)
                AiClears.note(AppProfile.SYNC_FOLDER_PROFILE, AiStore.fileName(name), now);
                // here first and at once: not behind a running sync, not behind the server
                WebDav.deleteProfileFilesHere(app, files);
                forgetWork(app, name);
                forgetInLibrary(name);
            } catch (Exception e) {
                LOG.e(e);
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final Runnable reload = () -> {
                // an open reader shows the book without its AI marks and study data at once
                final AiHighlights highlights = AiHighlights.get();
                if (name.equals(highlights.getBook())) {
                    highlights.reload(name);
                }
                com.foobnix.study.StudySession.reloadIfOpen(name);
            };
            // the server's half waits for the sync lock (a full sync holds it until it ends) and
            // for the server: the dialog gives it a few seconds, then it goes on behind
            final java.util.concurrent.CountDownLatch server = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.atomic.AtomicBoolean unreachable = new java.util.concurrent.atomic.AtomicBoolean();
            final java.util.concurrent.atomic.AtomicBoolean late = new java.util.concurrent.atomic.AtomicBoolean();
            boolean serverDone = true;
            if (error == null && webdav) {
                new Thread(() -> {
                    try {
                        unreachable.set(!WebDav.deleteProfileFiles(app, files).errors.isEmpty());
                    } catch (Exception e) {
                        // the files are gone here: the next sync takes them from the server
                        LOG.e(e);
                        unreachable.set(true);
                    } finally {
                        server.countDown();
                    }
                    if (late.get()) {
                        // a sync running meanwhile may have brought a file back before it went again
                        a.runOnUiThread(() -> {
                            try {
                                reload.run();
                            } catch (Exception e) {
                                LOG.e(e);
                            }
                        });
                    }
                }, "@T clear AI server").start();
                try {
                    serverDone = server.await(ClearAiPlan.SERVER_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    serverDone = false;
                }
                late.set(!serverDone);
            }
            final String failed = error;
            final int outcome = ClearAiPlan.outcome(webdav, serverDone, unreachable.get());
            a.runOnUiThread(() -> {
                try {
                    progress.dismiss();
                } catch (Exception e) {
                    LOG.e(e);
                }
                reload.run();
                if (a.isFinishing()) {
                    return;
                }
                if (failed != null) {
                    Toast.makeText(a, a.getString(R.string.clear_ai_failed, failed), Toast.LENGTH_LONG).show();
                    return;
                }
                Toast.makeText(a, outcome == ClearAiPlan.DONE ? R.string.clear_ai_done
                        : outcome == ClearAiPlan.DONE_SERVER ? R.string.clear_ai_done_server
                        : outcome == ClearAiPlan.DONE_SERVER_BACKGROUND ? R.string.clear_ai_done_background
                        : R.string.clear_ai_done_later,
                        Toast.LENGTH_LONG).show();
                if (cleared != null) {
                    cleared.run();
                }
            });
        }, "@T clear AI").start();
    }

    // ---- every book -----------------------------------------------------------------------------

    /**
     * "Clear AI results of all books" (DHP 2026-12-14): asks, then clears every book's AI results
     * here, and with WebDAV on starts a sync that deletes the server's copies. The other devices
     * delete theirs at their next sync and send none back ({@link AiClears#ALL}).
     *
     * @param cleared run on the main thread once the results are gone here; null for nothing
     */
    public static void askAll(final Activity a, final Runnable cleared) {
        if (a == null) {
            return;
        }
        final boolean webdav = WebDav.isEnabled(a);
        final String message = a.getString(R.string.clear_ai_all_confirm) + "\n\n"
                + a.getString(webdav ? R.string.clear_ai_all_confirm_server : R.string.clear_ai_confirm_local) + "\n\n"
                + a.getString(R.string.clear_ai_all_keep);
        show(new AlertDialog.Builder(a)
                .setTitle(R.string.clear_ai_all_title)
                .setMessage(message)
                .setPositiveButton(R.string.clear_ai_all_do, (d, w) -> clearAll(a, cleared))
                .setNegativeButton(R.string.cancel, null));
    }

    private static void clearAll(final Activity a, final Runnable cleared) {
        final Context app = a.getApplicationContext();
        final boolean webdav = WebDav.isEnabled(a);
        final long now = System.currentTimeMillis();
        // nothing may write a result back while the files go
        AiJobs.cancelAll();
        for (String key : AiProgress.busyKeys()) {
            try {
                AiWork.cancel(app, key, false);
            } catch (Exception e) {
                LOG.e(e);
            }
        }
        try {
            androidx.work.WorkManager.getInstance(app).cancelAllWorkByTag(AiWork.TAG);
        } catch (Exception e) {
            LOG.e(e);
        }
        final MyProgressDialog progress = MyProgressDialog.show(a, a.getString(R.string.clear_ai_working));
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            String error = null;
            final java.util.List<String> batches = new java.util.ArrayList<>();
            try {
                final File profile = AppProfile.SYNC_FOLDER_PROFILE;
                AiClears.note(profile, AiClears.ALL, now);
                deleteAllHere(profile, now);
                com.foobnix.android.utils.IO.invalidateCache();
                // the provider's batches: noted, then the device's half-done work goes while the dialog is up
                batches.addAll(batchIds(app));
                deleteTree(AiParts.folder(app));
            } catch (Exception e) {
                LOG.e(e);
                error = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            if (error == null && webdav) {
                // the sync deletes the server's copies and tells the other devices (AiClears);
                // after one running now, which still had the old list
                WebDav.runSyncAfterCurrent(app);
            }
            // and asked to stop behind it (each call may wait for the network)
            new Thread(() -> stopBatches(app, batches), "@T clear all AI batches").start();
            final String failed = error;
            a.runOnUiThread(() -> {
                try {
                    progress.dismiss();
                } catch (Exception e) {
                    LOG.e(e);
                }
                final AiHighlights highlights = AiHighlights.get();
                final String open = highlights.getBook();
                if (open != null) {
                    highlights.reload(open);
                    com.foobnix.study.StudySession.reloadIfOpen(open);
                }
                if (a.isFinishing()) {
                    return;
                }
                if (failed != null) {
                    Toast.makeText(a, a.getString(R.string.clear_ai_failed, failed), Toast.LENGTH_LONG).show();
                    return;
                }
                Toast.makeText(a, webdav ? R.string.clear_ai_all_done_server : R.string.clear_ai_all_done,
                        Toast.LENGTH_LONG).show();
                if (cleared != null) {
                    cleared.run();
                }
            });
        }, "@T clear all AI").start();
    }

    /**
     * Every AI file of the profile here: {@code ai/} and what is in it, the old {@code assist/},
     * {@code study/} and {@code map/}, the per-device {@code device.*}{@code /ai/} of older versions.
     * The library-wide file keeps the reader's settings in it ({@link AiClears#keep}).
     */
    static void deleteAllHere(File profile, long clearedAt) throws IOException {
        if (profile == null) {
            return;
        }
        final java.util.List<File> roots = new java.util.ArrayList<>();
        roots.add(new File(profile, AiStore.FOLDER));
        for (String old : AiFolders.oldFolders()) {
            roots.add(new File(profile, old));
        }
        final File[] children = profile.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory() && child.getName().startsWith(AppProfile.DEVICE_PREFIX)) {
                    roots.add(new File(child, AiStore.FOLDER));
                }
            }
        }
        final String base = profile.getAbsolutePath() + File.separator;
        synchronized (com.foobnix.webdav.FolderSync.LOCAL_FILES) {
            for (File root : roots) {
                for (File f : files(root)) {
                    final String path = f.getAbsolutePath().substring(base.length()).replace(File.separatorChar, '/');
                    if (AiClears.keyOf(path) == null) {
                        // not a book's file (a half-written .tmp, something unknown): left alone
                        continue;
                    }
                    final String kept = AiClears.goneByTime(path) ? null
                            : AiClears.keep(path, readText(f), clearedAt);
                    if (kept != null) {
                        final File temp = new File(f.getParentFile(), f.getName() + ".tmp");
                        try (java.io.OutputStream out = new java.io.FileOutputStream(temp)) {
                            out.write(kept.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        com.foobnix.webdav.FolderSync.replace(temp, f);
                    } else if (!f.delete() && f.exists()) {
                        throw new IOException("cannot delete " + f);
                    }
                }
            }
        }
    }

    private static java.util.List<File> files(File folder) {
        final java.util.List<File> out = new java.util.ArrayList<>();
        final File[] children = folder.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    out.addAll(files(child));
                } else {
                    out.add(child);
                }
            }
        }
        return out;
    }

    private static String readText(File file) throws IOException {
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            final byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    /** The provider's batches still running for this device's tasks. */
    private static java.util.List<String> batchIds(Context app) {
        final java.util.List<String> ids = new java.util.ArrayList<>();
        final File[] files = AiBatches.folder(app).listFiles();
        if (files != null) {
            for (File f : files) {
                try {
                    final AiBatchState s = AiBatchState.load(f);
                    if (s.batchId != null && !s.failed) {
                        ids.add(s.batchId);
                    }
                } catch (Exception e) {
                    LOG.e(e);
                }
            }
        }
        return ids;
    }

    /** Batches still running at the AI provider are stopped: their results would cost and come back. */
    private static void stopBatches(Context app, java.util.List<String> ids) {
        if (ids.isEmpty()) {
            return;
        }
        try {
            final AiBatchClient client = new AiBatchClient(AiSettings.load(app));
            for (String id : ids) {
                AiBatches.cancelQuietly(client, id);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    private static void deleteTree(File file) {
        final File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        if (file.exists() && !file.delete()) {
            LOG.d("ClearAi", "not deleted", file);
        }
    }

    /** This device's own half-done work on the book: the whole-book summary's parts, the tasks' batches. */
    private static void forgetWork(Context app, String name) {
        final File work = AiParts.folder(app);
        delete(new File(work, AiStore.fileName(name)));
        delete(MarkParts.file(MarkParts.folder(work), name));
        AiHold.releaseBook(work, name);
        // tasks of other books that waited for the book's paused task go on (a background thread)
        AiWork.kickWaiters(app, work);
        final File batches = AiBatchState.folder(work);
        for (String kind : AiTask.KINDS) {
            delete(AiBatchState.file(batches, AiTask.key(name, kind)));
        }
    }

    private static void delete(File file) {
        if (file.isFile() && !file.delete()) {
            LOG.d("ClearAi", "not deleted", file);
        }
    }

    /**
     * The book's lines in the library-wide lists that only repeat what its own file said: its
     * review index entry and its open Use it experiments. Removed item by item, so the removal
     * syncs like any other. Connections between two books and topics stay: they are not this
     * book's alone.
     */
    private static void forgetInLibrary(String name) {
        try {
            final AssistStore store = AssistStore.get();
            final Map<String, JSONObject> items = store.items(AssistStore.LIBRARY, null);
            for (Map.Entry<String, JSONObject> e : items.entrySet()) {
                if (ClearAiPlan.isOfBook(e.getKey(), e.getValue().optString("book", null), name)) {
                    store.remove(AssistStore.LIBRARY, e.getKey());
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    private static void show(AlertDialog.Builder b) {
        final AlertDialog d = b.show();
        if (com.foobnix.canvas.CanvasLook.isOn()) {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(d);
        }
    }
}
