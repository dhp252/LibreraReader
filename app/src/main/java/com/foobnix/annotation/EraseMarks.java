package com.foobnix.annotation;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.view.MyProgressDialog;
import com.foobnix.sys.YggdrasilAppGlideModule;

import java.io.File;

/**
 * "Erase my annotations" on a book's long-press menu. Two kinds go (DHP 2026-12-02):
 * <ul>
 * <li>the marks made in this app and kept beside the book ({@link MarksStore}): the deletion
 * syncs like any other, so each mark is gone on every device;</li>
 * <li>for a PDF, the annotations saved in the file that can still be taken off (highlights,
 * pen strokes, notes, shapes; {@link HighlightRemoval.Scope#USER_MARKS}), whichever app made
 * them: the file is rewritten as "Remove highlights from this PDF" does
 * ({@link RemoveHighlights#replaceWithCleaned}), and the books sync carries the cleaned file.</li>
 * </ul>
 * Never the AI's highlights (AiStore, or ones in the file the AI signed), and never what is
 * printed on the page itself.
 */
public final class EraseMarks {

    private EraseMarks() {
    }

    /** How many marks the reader made on the book at {@code path} in this app; 0 when none or unreadable. */
    public static int count(String path) {
        try {
            return path == null ? 0 : MarksStore.get().load(MarksLayer.bookName(path)).size();
        } catch (Exception e) {
            LOG.e(e);
            return 0;
        }
    }

    /** Counts both kinds (the file is read in the background), asks with the counts, then erases. */
    public static void ask(final Activity a, final String path) {
        if (a == null || path == null) {
            return;
        }
        final int own = count(path);
        final File file = new File(path);
        if (!RemoveHighlights.canEdit(file)) {
            confirm(a, path, own, 0);
            return;
        }
        final MyProgressDialog progress = MyProgressDialog.show(a, a.getString(R.string.erase_marks_looking));
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            final int inFile = Math.max(0, RemoveHighlights.userMarks(file));
            a.runOnUiThread(() -> {
                progress.dismiss();
                if (!a.isFinishing()) {
                    confirm(a, path, own, inFile);
                }
            });
        }, "erase-marks-scan").start();
    }

    private static void confirm(final Activity a, final String path, final int own, final int inFile) {
        if (own == 0 && inFile == 0) {
            // the row is always there, so say why nothing happens
            show(new AlertDialog.Builder(a)
                    .setTitle(R.string.erase_marks_title)
                    .setMessage(R.string.erase_marks_none)
                    .setPositiveButton(android.R.string.ok, null));
            return;
        }
        final StringBuilder message = new StringBuilder(a.getString(R.string.erase_marks_confirm_head));
        if (own > 0) {
            message.append("\n• ").append(a.getResources().getQuantityString(R.plurals.erase_marks_app, own, own));
        }
        if (inFile > 0) {
            message.append("\n• ").append(a.getResources().getQuantityString(R.plurals.erase_marks_file, inFile, inFile));
        }
        message.append("\n\n").append(a.getString(R.string.erase_marks_keep));
        if (inFile > 0) {
            message.append(' ').append(a.getString(R.string.erase_marks_keep_file));
        }
        show(new AlertDialog.Builder(a)
                .setTitle(R.string.erase_marks_title)
                .setMessage(message)
                .setPositiveButton(R.string.erase_marks_do, (d, w) -> erase(a, path, own, inFile))
                .setNegativeButton(R.string.cancel, null));
    }

    private static void erase(final Activity a, final String path, final int own, final int inFile) {
        if (own > 0) {
            MarkEdits.apply(MarksLayer.bookName(path), marks -> marks.clear(), error -> {
                if (inFile == 0) {
                    toast(a, error == null ? R.string.erase_marks_done : R.string.erase_marks_failed);
                }
            });
        }
        if (inFile == 0) {
            return;
        }
        final MyProgressDialog progress = MyProgressDialog.show(a, a.getString(R.string.erase_marks_title));
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            final int removed = RemoveHighlights.replaceWithCleaned(new File(path), HighlightRemoval.Scope.USER_MARKS);
            a.runOnUiThread(() -> {
                progress.dismiss();
                if (removed > 0) {
                    // a page or cover already drawn would show the old marks
                    YggdrasilAppGlideModule.forgetLastPage();
                    IMG.clearMemoryCache();
                }
                if (removed < 0) {
                    toast(a, own > 0 ? R.string.erase_marks_file_failed : R.string.erase_marks_failed);
                } else {
                    toast(a, R.string.erase_marks_done);
                }
            });
        }, "erase-marks").start();
    }

    private static void toast(Activity a, int text) {
        if (!a.isFinishing()) {
            Toast.makeText(a, text, Toast.LENGTH_LONG).show();
        }
    }

    private static void show(AlertDialog.Builder b) {
        final AlertDialog d = b.show();
        if (com.foobnix.canvas.CanvasLook.isOn()) {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(d);
        }
    }
}
