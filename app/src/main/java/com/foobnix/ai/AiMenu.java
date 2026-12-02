package com.foobnix.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;

import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.view.MyPopupMenu;
import com.foobnix.pdf.info.wrapper.DocumentController;

/**
 * The ✦ button at the top of an open book, Layout A (DHP 2026-12-02): one level, every AI tool
 * under the heads This chapter / This book / Remember / Explore / More ({@link AiMenuRows}). The
 * icon colour says whether its result is stored (accent) or opening it asks the API (muted); a
 * task going on says "running…". Settings for every book are in AI settings.
 */
public final class AiMenu {

    private AiMenu() {
    }

    public static void show(final Activity a, final View anchor, final DocumentController dc) {
        if (dc == null || dc.getCurrentBook() == null) {
            return;
        }
        final AiJobs.Target target = AiJobs.Target.of(dc);
        final AiStore.Book data = AiHighlights.get().data();
        final BookChapters.Range chapter = AiJobs.knownChapter(target);
        // accent icon: a result is stored (here or synced), muted: opening it asks the API (AiStored)
        final java.util.Set<String> assist = com.foobnix.assist.AssistStore.get().items(target.name, "").keySet();
        final String key = chapter == null ? null : chapter.key;
        final boolean marking = AiHighlightDialog.isBusy(dc);

        final MyPopupMenu menu = new MyPopupMenu(a, anchor);
        for (AiMenuRows.Row row : AiMenuRows.main()) {
            switch (row) {
                case HEAD_CHAPTER:
                    head(menu, R.string.wp_ailayout_head_chapter);
                    break;
                case IN_SHORT:
                    // one screen for a shorter chapter: 1 line / summary (F-004) / claims / lean / full
                    row(menu, a, R.drawable.canvas_t15_ic_zoom, R.string.wp_ailayout_in_short, false,
                            AiStored.either(AiStored.chapterItem(assist, com.foobnix.assist.zoom.ZoomData.PREFIX, key),
                                    AiStored.chapterSummary(data, key)),
                            () -> com.foobnix.assist.zoom.ZoomScreen.showHere(a, dc));
                    break;
                case MARK_CHAPTER:
                    // while marking, a tap shows its progress (AiHighlightDialog.start)
                    row(menu, a, R.drawable.ic_ai_sparkle, R.string.wp_ailayout_mark_chapter, marking,
                            AiStored.keyPassages(data, key), () -> AiHighlightDialog.start(a, dc, false));
                    break;
                case XRAY:
                    row(menu, a, R.drawable.canvas_t12_ic_xray, R.string.xray_title, false,
                            AiStored.chapterItem(assist, "xray:", key),
                            () -> com.foobnix.assist.xray.XrayScreen.showHere(a, dc));
                    break;
                case LENS:
                    row(menu, a, R.drawable.canvas_t14_ic_lens, R.string.lens_in_your_terms, false,
                            AiStored.chapterItem(assist, com.foobnix.assist.lens.LensBridge.PREFIX, key),
                            () -> com.foobnix.assist.lens.LensBridgeScreen.showHere(a, dc));
                    break;
                case PICTURE:
                    row(menu, a, R.drawable.canvas_t27_ic_picture, R.string.canvas_t27_as_picture, false,
                            AiStored.chapterItem(assist, com.foobnix.assist.pictures.PictureSet.PREFIX, key),
                            () -> com.foobnix.assist.pictures.PictureScreen.showHere(a, dc));
                    break;
                case UPDATED:
                    row(menu, a, R.drawable.canvas_t22_ic_updated, R.string.updated_title, false,
                            AiStored.chapterItem(assist, com.foobnix.assist.updated.UpdatedChapter.PREFIX, key),
                            () -> com.foobnix.assist.updated.UpdatedScreen.showHere(a, dc));
                    break;
                case ANOTHER_WAY:
                    row(menu, a, R.drawable.canvas_t31_ic_another_way, R.string.canvas_t31_menu_help, false, null,
                            () -> com.foobnix.assist.readsyou.ReadsYou.help(a, dc));
                    break;
                case HEAD_BOOK:
                    head(menu, R.string.wp_ailayout_head_book);
                    break;
                case SKELETON:
                    row(menu, a, R.drawable.glyphicons_115_list, R.string.canvas_t13_skeleton_first, false,
                            assist.contains(com.foobnix.assist.skeleton.SkeletonData.KEY),
                            () -> com.foobnix.assist.skeleton.SkeletonScreen.show(a, dc));
                    break;
                case BOOK_MAP:
                    row(menu, a, R.drawable.ic_book_map, R.string.book_map, AiBusyButton.isBusy(dc, AiTask.MAP),
                            com.foobnix.bookmap.MapStore.get().has(target.name),
                            () -> com.foobnix.bookmap.BookMapView.show(a, dc));
                    break;
                case STUDY: {
                    // study mode (F-009): its panel once the book is studied; the colour says whether it has its preview
                    final com.foobnix.study.StudySession study = com.foobnix.study.StudySession.of(dc);
                    final boolean previewed = study != null && study.book().hasPreview();
                    final boolean studying = previewed && study.book().on;
                    final boolean previewBusy = AiBusyButton.isBusy(dc, AiTask.STUDY_PREVIEW);
                    row(menu, a, R.drawable.ic_study, studying ? R.string.study_panel : R.string.study_this_book,
                            previewBusy, previewed, () -> {
                                if (studying && !previewBusy) {
                                    com.foobnix.study.StudyPanel.show(a, dc);
                                } else {
                                    // a preview going on shows its progress
                                    com.foobnix.study.StudyStart.begin(a, dc, false);
                                }
                            });
                    break;
                }
                case WHOS_WHO:
                    row(menu, a, R.drawable.canvas_t29_ic_cast, R.string.canvas_t29_whos_who, false,
                            assist.contains(com.foobnix.assist.fiction.FictionCast.KEY),
                            () -> com.foobnix.assist.fiction.FictionScreen.show(a, dc));
                    break;
                case MARK_BOOK:
                    row(menu, a, R.drawable.glyphicons_589_book_open, R.string.wp_ailayout_mark_book, marking,
                            data.allMarked(), () -> AiHighlightDialog.start(a, dc, true));
                    break;
                case HEAD_REMEMBER:
                    head(menu, R.string.wp_ailayout_head_remember);
                    break;
                case RECALL:
                    // Teach-back is a button of Recall (it follows a recall), not a row of its own
                    row(menu, a, R.drawable.glyphicons_151_square_edit, R.string.canvas_t17_title, false, null,
                            () -> com.foobnix.assist.recall.RecallScreen.showHere(a, dc));
                    break;
                case REVIEW_CHAPTER:
                    row(menu, a, R.drawable.canvas_t24_ic_add, R.string.canvas_t24_add_chapter, false, null,
                            () -> com.foobnix.assist.review.Review.addChapter(a, dc));
                    break;
                case REVIEW_TODAY:
                    row(menu, a, R.drawable.canvas_t24_ic_review, R.string.canvas_t24_today, false, null,
                            () -> com.foobnix.assist.review.Review.today(a, dc));
                    break;
                case USE_IT:
                    row(menu, a, R.drawable.canvas_t23_ic_useit, R.string.canvas_t23_title, false, null,
                            () -> com.foobnix.assist.useit.UseIt.open(a, dc));
                    break;
                case EDITION:
                    row(menu, a, R.drawable.canvas_t26_ic_edition, R.string.canvas_t26_title, false, null,
                            () -> com.foobnix.assist.edition.Edition.open(a, dc));
                    break;
                case HEAD_EXPLORE:
                    head(menu, R.string.wp_ailayout_head_explore);
                    break;
                case PATH:
                    row(menu, a, R.drawable.glyphicons_476_sort_attributes, R.string.canvas_t20_shortest_path, false, null,
                            () -> com.foobnix.assist.path.PathScreen.show(a, dc));
                    break;
                case TOPIC:
                    row(menu, a, R.drawable.glyphicons_422_book_library, R.string.canvas_t21_menu, false, null,
                            () -> com.foobnix.assist.path.TopicScreen.show(a, dc));
                    break;
                case CONNECTIONS:
                    row(menu, a, R.drawable.canvas_t25_ic_link, R.string.canvas_t25_connections, false, null,
                            () -> com.foobnix.assist.review.ReviewLinksScreen.show(a, dc));
                    break;
                case HEAD_MORE:
                    head(menu, R.string.wp_ailayout_head_more);
                    break;
                case KEY_PASSAGE_TOOLS:
                    row(menu, a, R.drawable.glyphicons_66_tag, R.string.wp_ailayout_key_tools, false, null,
                            () -> showTools(a, anchor, dc, target, data, marking));
                    break;
                case HOW_YOU_READ:
                    row(menu, a, R.drawable.canvas_t32_ic_map, R.string.canvas_t32_menu, false, null,
                            () -> com.foobnix.assist.readsyou.ReadsYou.showMap(a, dc));
                    break;
                case STORED:
                    row(menu, a, R.drawable.canvas_t31_ic_stored, R.string.canvas_t31_stored_title, false, null,
                            () -> com.foobnix.assist.readsyou.ReadsYou.showStored(a, dc));
                    break;
            }
        }
        menu.show();
    }

    private static void head(MyPopupMenu menu, int text) {
        menu.getMenu().add(text).asTitle();
    }

    /** A row: its name ("running…" while {@code busy}), its icon in the colour of {@code stored}. */
    private static void row(MyPopupMenu menu, Activity a, int icon, int text, boolean busy, Boolean stored,
                            Runnable open) {
        menu.getMenu().add(mark(a, text, busy))
                .setIcon(icon)
                .iconColor(stored(a, stored))
                .setOnMenuItemClickListener(item -> {
                    open.run();
                    return true;
                });
    }

    /** The icon colour of a row: accent when its result is stored, muted when opening it asks the API. */
    private static Integer stored(Activity a, Boolean stored) {
        if (!com.foobnix.canvas.CanvasLook.isOn()) {
            return AiStored.color(stored, com.foobnix.canvas.CanvasLook.accent(), com.foobnix.canvas.CanvasLook.muted());
        }
        // the menu's own day or night (a reader's page), not the app theme's
        final int[] colors = com.foobnix.canvas.dialogs.CanvasDialogs.storedColors(a);
        return AiStored.color(stored, colors[0], colors[1]);
    }

    /**
     * "running…" while its task is queued or runs (a tap shows its progress); done or not is the
     * icon's colour ({@link AiStored}), no ✓ (DHP 2026-12-01).
     */
    private static String mark(Activity a, int text, boolean busy) {
        return busy ? a.getString(R.string.ai_task_running, a.getString(text)) : a.getString(text);
    }

    /** Before an AI task already done is done again: it costs a new request. */
    public static void confirmRedo(Activity a, int message, Runnable redo) {
        final AlertDialog d = new AlertDialog.Builder(a)
                .setMessage(message)
                .setPositiveButton(R.string.ai_redo, (dialog, w) -> redo.run())
                .setNegativeButton(R.string.cancel, null)
                .show();
        if (com.foobnix.canvas.CanvasLook.isOn()) {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(d);
        }
    }

    /** Key passage tools: the reading goal, and removing them or saving them into the PDF. */
    private static void showTools(Activity a, View anchor, DocumentController dc, AiJobs.Target target,
                                  AiStore.Book data, boolean busy) {
        final boolean pdfDrawable = target.pdf && AppsConfig.isPDF_DRAW_ENABLE() && !dc.isPasswordProtected();
        final MyPopupMenu menu = new MyPopupMenu(a, anchor);
        for (AiMenuRows.Tool row : AiMenuRows.keyPassageTools(busy, !data.highlights.isEmpty(), pdfDrawable)) {
            switch (row) {
                case GOAL:
                    // the book's one reading goal (key passages, Study, Chapter in short)
                    menu.getMenu(R.drawable.glyphicons_66_tag, R.string.ai_goal, () -> {
                        final AiHighlights highlights = AiHighlights.get();
                        final String current = target.name.equals(highlights.getBook()) ? highlights.data().goal : null;
                        AiLegend.askGoal(a, target.name, current, () -> com.foobnix.study.StudyStart.goalChanged(a, dc));
                    });
                    break;
                case REMOVE_CHAPTER:
                    menu.getMenu(R.drawable.ic_annot_eraser, R.string.ai_remove_chapter, () -> confirmRemove(a, dc, false));
                    break;
                case REMOVE_BOOK:
                    menu.getMenu(R.drawable.ic_annot_eraser, R.string.ai_remove_book, () -> confirmRemove(a, dc, true));
                    break;
                case SAVE_INTO_PDF:
                    menu.getMenu(R.drawable.glyphicons_695_text_background, R.string.ai_save_into_pdf, () ->
                            new AiJobs.SaveIntoPdfJob(a, dc).start());
                    break;
            }
        }
        menu.show();
    }

    /** One row removes them, so it asks: they cost requests to get back. */
    private static void confirmRemove(Activity a, DocumentController dc, boolean wholeBook) {
        final AlertDialog d = new AlertDialog.Builder(a)
                .setMessage(wholeBook ? R.string.ai_remove_book_confirm : R.string.ai_remove_chapter_confirm)
                .setPositiveButton(R.string.ai_remove, (dialog, w) -> new AiJobs.RemoveJob(a, AiJobs.Target.of(dc), wholeBook).start())
                .setNegativeButton(R.string.cancel, null)
                .show();
        if (com.foobnix.canvas.CanvasLook.isOn()) {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(d);
        }
    }
}
