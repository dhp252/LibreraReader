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
                AiWork.cancel(app, AiTask.key(name, kind));
            } catch (Exception e) {
                LOG.e(e);
            }
        }
        final MyProgressDialog progress = MyProgressDialog.show(a, a.getString(R.string.clear_ai_working));
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            final java.util.List<String> files = ClearAiPlan.files(name);
            String error = null;
            try {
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

    /** This device's own half-done work on the book: the whole-book summary's parts, the tasks' batches. */
    private static void forgetWork(Context app, String name) {
        final File work = AiParts.folder(app);
        delete(new File(work, AiStore.fileName(name)));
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
