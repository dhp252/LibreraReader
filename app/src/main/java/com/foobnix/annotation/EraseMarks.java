package com.foobnix.annotation;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.R;

/**
 * "Erase my annotations" on a book's long-press menu (DHP 2026-12-02): every mark the reader made
 * on it (highlights, underlines, strike-outs, pen strokes, notes) leaves {@link MarksStore}. Not
 * the AI's highlights (AiStore) and not annotations written into a PDF file (RemoveHighlights).
 * The deletion syncs like any other: each mark is gone on every device.
 */
public final class EraseMarks {

    private EraseMarks() {
    }

    /** How many marks the reader made on the book at {@code path}; 0 when none or unreadable. */
    public static int count(String path) {
        try {
            return path == null ? 0 : MarksStore.get().load(MarksLayer.bookName(path)).size();
        } catch (Exception e) {
            LOG.e(e);
            return 0;
        }
    }

    /** Asks first, with the count, then erases them. */
    public static void ask(final Activity a, final String path) {
        if (a == null) {
            return;
        }
        final int n = count(path);
        if (n == 0) {
            // the row is always there, so say why nothing happens
            new AlertDialog.Builder(a)
                    .setTitle(R.string.erase_marks_title)
                    .setMessage(R.string.erase_marks_none)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        final String book = MarksLayer.bookName(path);
        new AlertDialog.Builder(a)
                .setTitle(R.string.erase_marks_title)
                .setMessage(a.getResources().getQuantityString(R.plurals.erase_marks_confirm, n, n))
                .setPositiveButton(R.string.erase_marks_do, (d, w) -> MarkEdits.apply(book, marks -> marks.clear(), error -> {
                    if (!a.isFinishing()) {
                        Toast.makeText(a, error == null ? R.string.erase_marks_done : R.string.erase_marks_failed,
                                Toast.LENGTH_SHORT).show();
                    }
                }))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
