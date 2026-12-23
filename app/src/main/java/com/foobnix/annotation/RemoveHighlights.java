package com.foobnix.annotation;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.foobnix.ai.AiCategory;
import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.IO;
import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.model.AnnotationType;
import com.foobnix.pdf.info.view.MyProgressDialog;
import com.foobnix.pdf.info.wrapper.DocumentController;
import com.foobnix.sys.ImageExtractor;
import com.foobnix.sys.YggdrasilAppGlideModule;

import org.ebookdroid.BookType;
import org.ebookdroid.core.codec.Annotation;
import org.ebookdroid.core.codec.AnnotationLook;
import org.ebookdroid.core.codec.CodecDocument;
import org.ebookdroid.core.codec.CodecPage;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Remove highlights from this PDF…" in the reader's more-menu. The file is never edited in place:
 * a copy is edited and saved with its own MuPDF document (not the reader's), checked, and then
 * moved over the original with one rename. The reader is then reopened, so the pages are redrawn
 * from the new file.
 */
public final class RemoveHighlights {

    private RemoveHighlights() {
    }

    /** Same condition as "Save into PDF", and the file and its folder can be written (a rename is needed). */
    public static boolean canOffer(DocumentController dc) {
        if (dc == null || dc.getCurrentBook() == null) {
            return false;
        }
        final File file = dc.getCurrentBook();
        final File folder = file.getParentFile();
        return BookType.PDF.is(file.getPath()) && AppsConfig.isPDF_DRAW_ENABLE() && !dc.isPasswordProtected()
                && !dc.isTextFormat() && file.canWrite() && folder != null && folder.canWrite();
    }

    /**
     * A PDF this app may rewrite, found from the file alone (no open reader): annotations are
     * enabled, and the file and its folder can be written (a rename is needed).
     */
    public static boolean canEdit(File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        final File folder = file.getParentFile();
        return BookType.PDF.is(file.getPath()) && AppsConfig.isPDF_DRAW_ENABLE()
                && file.canWrite() && folder != null && folder.canWrite();
    }

    /** How many marks of {@link HighlightRemoval.Scope#USER_MARKS} the PDF holds; -1 when it cannot be read. */
    public static int userMarks(File file) {
        final int[] counts = scan(file);
        return counts == null ? -1 : counts[2];
    }

    private static Set<Integer> aiColors() {
        final Set<Integer> colors = new HashSet<>();
        for (AiCategory category : AiCategory.values()) {
            colors.add(category.color);
        }
        return colors;
    }

    /** Step 1: the reader's own unsaved annotations go into the file, then the PDF is looked through. */
    public static void start(final Activity a, final DocumentController dc) {
        if (!canOffer(dc)) {
            return;
        }
        final File file = dc.getCurrentBook();
        final MyProgressDialog progress = MyProgressDialog.show(a, a.getString(R.string.remove_highlights_scanning));
        progress.setCancelable(false);
        progress.show();
        // the copy made below must hold what the reader holds
        dc.saveAnnotationsNow(saved -> {
            if (!saved) {
                progress.dismiss();
                Toast.makeText(a, R.string.remove_highlights_save_first, Toast.LENGTH_LONG).show();
                return false;
            }
            new Thread(() -> {
                final int[] counts = scan(file);
                a.runOnUiThread(() -> {
                    progress.dismiss();
                    if (a.isFinishing()) {
                        return;
                    }
                    if (counts == null) {
                        Toast.makeText(a, R.string.remove_highlights_failed, Toast.LENGTH_LONG).show();
                    } else if (counts[1] == 0) {
                        Toast.makeText(a, R.string.remove_highlights_none, Toast.LENGTH_LONG).show();
                    } else {
                        ask(a, dc, file, counts[0], counts[1]);
                    }
                });
            }, "remove-highlights-scan").start();
            return false;
        });
    }

    /** Step 2: the choice and the warning. */
    private static void ask(final Activity a, final DocumentController dc, final File file, int ai, int all) {
        final int pad = Dips.dpToPx(20);
        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, Dips.dpToPx(12), pad, 0);

        final RadioGroup group = new RadioGroup(a);
        final RadioButton onlyAi = new RadioButton(a);
        onlyAi.setId(View.generateViewId());
        onlyAi.setText(a.getString(R.string.remove_highlights_ai, ai));
        final RadioButton everything = new RadioButton(a);
        everything.setId(View.generateViewId());
        everything.setText(a.getString(R.string.remove_highlights_all, all));
        group.addView(onlyAi, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        group.addView(everything, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // the safer choice first; with no AI highlights only the other one is left
        onlyAi.setEnabled(ai > 0);
        group.check(ai > 0 ? onlyAi.getId() : everything.getId());
        box.addView(group);

        final TextView warning = new TextView(a);
        warning.setText(R.string.remove_highlights_warning);
        warning.setPadding(0, Dips.dpToPx(12), 0, Dips.dpToPx(4));
        box.addView(warning);

        final AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(R.string.remove_highlights_title)
                .setView(box)
                .setPositiveButton(R.string.remove_highlights_do, (dialog, w) ->
                        run(a, dc, file, group.getCheckedRadioButtonId() == everything.getId()
                                ? HighlightRemoval.Scope.ALL_MARKUP : HighlightRemoval.Scope.AI_ONLY))
                .setNegativeButton(R.string.cancel, null)
                .show();
        if (com.foobnix.canvas.CanvasLook.isOn()) {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(d);
        }
    }

    /** Step 3: edit a copy, check it, replace the file with one rename, reopen the book. */
    private static void run(final Activity a, final DocumentController dc, final File file, final HighlightRemoval.Scope scope) {
        final MyProgressDialog progress = MyProgressDialog.show(a, a.getString(R.string.remove_highlights_working));
        progress.setCancelable(false);
        progress.show();
        new Thread(() -> {
            final int removed = replaceWithCleaned(file, scope);
            a.runOnUiThread(() -> {
                progress.dismiss();
                if (removed < 0) {
                    Toast.makeText(a, R.string.remove_highlights_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                Toast.makeText(a, a.getString(R.string.remove_highlights_done, removed), Toast.LENGTH_LONG).show();
                if (removed > 0 && !a.isFinishing()) {
                    // a page already made would show the old marks (see F-002, "Redrawing a page")
                    YggdrasilAppGlideModule.forgetLastPage();
                    IMG.clearMemoryCache();
                    dc.restartActivity();
                }
            });
        }, "remove-highlights").start();
    }

    /**
     * What the PDF holds: {AI highlights, all highlights, underlines and strike-outs, every mark
     * of the reader's (USER_MARKS)}; null when it cannot be read.
     */
    static int[] scan(File file) {
        final CodecDocument doc = ImageExtractor.singleCodecContext(file.getPath(), "");
        if (doc == null) {
            return null;
        }
        try {
            final Set<Integer> ai = aiColors();
            int aiCount = 0;
            int allCount = 0;
            int userCount = 0;
            final int pages = doc.getPageCount();
            for (int i = 0; i < pages; i++) {
                final CodecPage page = doc.getPageInner(i);
                if (page == null) {
                    continue;
                }
                try {
                    final List<HighlightRemoval.Item> items = items(page);
                    aiCount += HighlightRemoval.count(items, HighlightRemoval.Scope.AI_ONLY, ai);
                    allCount += HighlightRemoval.count(items, HighlightRemoval.Scope.ALL_MARKUP, ai);
                    userCount += HighlightRemoval.count(items, HighlightRemoval.Scope.USER_MARKS, ai);
                } finally {
                    page.recycle();
                }
            }
            return new int[]{aiCount, allCount, userCount};
        } catch (Exception e) {
            LOG.e(e);
            return null;
        } finally {
            doc.recycle();
        }
    }

    private static List<HighlightRemoval.Item> items(CodecPage page) {
        final List<Annotation> annotations = page.getAnnotationsImpl();
        if (annotations == null || annotations.isEmpty()) {
            return new ArrayList<>();
        }
        final List<AnnotationType> types = new ArrayList<>(annotations.size());
        for (Annotation annotation : annotations) {
            types.add(annotation.type);
        }
        final List<Integer> colors = new ArrayList<>();
        final List<AnnotationLook> looks = page.getAnnotationLooks();
        if (looks != null) {
            for (AnnotationLook look : looks) {
                colors.add(look == null ? 0 : look.color);
            }
        }
        return HighlightRemoval.items(types, colors, page.getAnnotationAuthors());
    }

    /**
     * Copies the file beside itself, deletes the annotations in the copy, saves it, checks that it
     * opens with the same pages and nothing of the scope left, and renames it over the file.
     *
     * @return how many annotations went; -1 when the file was left as it was
     */
    static int replaceWithCleaned(File file, HighlightRemoval.Scope scope) {
        final File temp = new File(file.getParentFile(), "." + file.getName() + ".cleaning.pdf");
        try {
            if (!IO.copyFile(file, temp)) {
                return -1;
            }
            final Set<Integer> ai = aiColors();
            int removed = 0;
            int pages;
            final CodecDocument doc = ImageExtractor.singleCodecContext(temp.getPath(), "");
            if (doc == null) {
                return -1;
            }
            try {
                pages = doc.getPageCount();
                for (int i = 0; i < pages; i++) {
                    final CodecPage page = doc.getPageInner(i);
                    if (page == null) {
                        continue;
                    }
                    try {
                        // one at a time, the page listed again after each: deleting a mark can
                        // take its pop-up note with it, which would shift the indexes of the rest
                        int left = HighlightRemoval.indexesToDelete(items(page), scope, ai).size();
                        for (int guard = left + 8; left > 0 && guard > 0; guard--) {
                            final List<Integer> indexes = HighlightRemoval.indexesToDelete(items(page), scope, ai);
                            if (indexes.isEmpty()) {
                                break;
                            }
                            doc.deleteAnnotation(page.getPageHandle(), indexes.get(0));
                            removed++;
                            left = indexes.size() - 1;
                        }
                    } finally {
                        page.recycle();
                    }
                }
                if (removed == 0) {
                    return 0;
                }
                // the copy is the document's own file, so the save is made as for any PDF
                doc.saveAnnotations(temp.getPath());
            } finally {
                doc.recycle();
            }
            if (!isCleaned(temp, pages, scope, ai)) {
                return -1;
            }
            // one rename: the file is the old one or the new one, never half written
            if (!temp.renameTo(file)) {
                return -1;
            }
            return removed;
        } catch (Exception e) {
            LOG.e(e);
            return -1;
        } finally {
            if (temp.exists()) {
                temp.delete();
            }
        }
    }

    private static boolean isCleaned(File saved, int pages, HighlightRemoval.Scope scope, Set<Integer> ai) {
        final CodecDocument doc = ImageExtractor.singleCodecContext(saved.getPath(), "");
        if (doc == null) {
            return false;
        }
        try {
            if (doc.getPageCount() != pages) {
                return false;
            }
            for (int i = 0; i < pages; i++) {
                final CodecPage page = doc.getPageInner(i);
                if (page == null) {
                    return false;
                }
                try {
                    if (HighlightRemoval.count(items(page), scope, ai) != 0) {
                        return false;
                    }
                } finally {
                    page.recycle();
                }
            }
            return true;
        } finally {
            doc.recycle();
        }
    }
}
