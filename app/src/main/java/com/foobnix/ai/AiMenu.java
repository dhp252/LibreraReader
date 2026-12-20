package com.foobnix.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;

import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.view.MyPopupMenu;
import com.foobnix.pdf.info.view.MyProgressDialog;
import com.foobnix.pdf.info.wrapper.DocumentController;

/**
 * The ✦ button at the top of an open book, Layout A (DHP 2026-12-02): one level, every AI tool
 * under the heads This book / This chapter / Remember / Explore / More, then a Danger zone that
 * clears the book's or every book's results ({@link AiMenuRows}). A
 * row whose result is stored ends in a "Ready" pill; a task going on ends in a pill of its state
 * ("3 of 12", "Running", "Waiting", "Queued"); "Running now" at the top names a task going on
 * that has no row here (the book's summary, another book's task) (DHP 2026-12-09: "I want to know
 * which ai task is being done"). Settings for every book are in AI settings.
 */
public final class AiMenu {

    private AiMenu() {
    }

    /** A menu waiting for the book's chapters: a second tap does not open a second one. */
    private static boolean opening;

    /**
     * Opens the menu. Its chapter rows can only say "Ready" once the chapter at the page is known,
     * and that takes the book's table of contents: the first time in a layout it is read here, in
     * the background (a "checking" note if it takes a moment), before the menu shows.
     * <p>
     * DHP 2026-12-02: on first open no chapter row said Ready; after one chapter tool was opened
     * (which read the contents) they all did.
     */
    public static void show(final Activity a, final View anchor, final DocumentController dc) {
        if (dc == null || dc.getCurrentBook() == null || opening) {
            return;
        }
        final AiJobs.Target target = AiJobs.Target.of(dc);
        final BookChapters.Range known = AiJobs.knownChapter(target);
        // a task said to wait whose work is gone is asked about first (DHP 2026-12-10: stuck on "Waiting")
        final boolean stale = AiWork.maybeStale(target.name);
        if (known != null && !stale) {
            build(a, anchor, dc, target, known);
            return;
        }
        opening = true;
        final MyProgressDialog[] wait = {null};
        final Runnable slow = () -> {
            if (!a.isFinishing()) {
                wait[0] = MyProgressDialog.show(a, a.getString(R.string.ai_menu_checking));
            }
        };
        anchor.postDelayed(slow, 400);
        new Thread(() -> {
            if (stale) {
                AiWork.forgetStale(a, target.name);
            }
            final BookChapters.Range chapter = known != null ? known : AiJobs.chapterAt(target);
            a.runOnUiThread(() -> {
                opening = false;
                anchor.removeCallbacks(slow);
                if (wait[0] != null) {
                    wait[0].dismiss();
                }
                if (!a.isFinishing() && dc.getCurrentBook() != null) {
                    build(a, anchor, dc, target, chapter);
                }
            });
        }, "ai-menu-chapter").start();
    }

    private static void build(final Activity a, final View anchor, final DocumentController dc,
                              final AiJobs.Target target, final BookChapters.Range chapter) {
        final AiStore.Book data = AiHighlights.get().data();
        // a result stored here or synced says "Ready" (AiStored)
        final java.util.Set<String> assist = com.foobnix.assist.AssistStore.get().items(target.name, "").keySet();
        final String key = chapter == null ? null : chapter.key;
        final boolean marking = AiHighlightDialog.isBusy(dc);
        // one task key serves a chapter's run and the whole book's: only the row that runs is marked
        final String marks = AiTask.key(target.name, AiTask.HIGHLIGHTS);
        final Boolean marksWholeBook = AiProgress.wholeBook(marks);
        final boolean markingChapter = AiRunning.marksChapter(marking, marksWholeBook);
        final boolean markingBook = AiRunning.marksBook(marking, marksWholeBook);

        // hangs from the reader's top panel (DHP 2026-12-09: it stood apart from it)
        final MyPopupMenu menu = new MyPopupMenu(a, anchor).attachBelow(MyPopupMenu.barOf(anchor));
        running(menu, a, dc, target);
        for (AiMenuRows.Row row : AiMenuRows.main()) {
            switch (row) {
                case HEAD_CHAPTER:
                    head(menu, R.string.wp_ailayout_head_chapter);
                    break;
                case IN_SHORT:
                    // one screen for a shorter chapter: 1 line / summary (F-004) / claims / lean / full
                    row(menu, a, R.drawable.canvas_t15_ic_zoom, R.string.wp_ailayout_in_short, null,
                            AiStored.either(AiStored.chapterItem(assist, com.foobnix.assist.zoom.ZoomData.PREFIX, key),
                                    AiStored.chapterSummary(data, key)),
                            () -> com.foobnix.assist.zoom.ZoomScreen.showHere(a, dc));
                    break;
                case MARK_CHAPTER:
                    // while marking, a tap shows its progress (AiHighlightDialog.start)
                    row(menu, a, R.drawable.ai_ic_mark_chapter, R.string.wp_ailayout_mark_chapter, markingChapter ? marks : null,
                            AiStored.keyPassages(data, key), () -> AiHighlightDialog.start(a, dc, false));
                    break;
                case XRAY:
                    row(menu, a, R.drawable.canvas_t12_ic_xray, R.string.xray_title, null,
                            AiStored.chapterItem(assist, "xray:", key),
                            () -> com.foobnix.assist.xray.XrayScreen.showHere(a, dc));
                    break;
                case LENS:
                    row(menu, a, R.drawable.canvas_t14_ic_lens, R.string.lens_in_your_terms, null,
                            AiStored.chapterItem(assist, com.foobnix.assist.lens.LensBridge.PREFIX, key),
                            () -> com.foobnix.assist.lens.LensBridgeScreen.showHere(a, dc));
                    break;
                case PICTURE:
                    row(menu, a, R.drawable.canvas_t27_ic_picture, R.string.canvas_t27_as_picture, null,
                            AiStored.chapterItem(assist, com.foobnix.assist.pictures.PictureSet.PREFIX, key),
                            () -> com.foobnix.assist.pictures.PictureScreen.showHere(a, dc));
                    break;
                case UPDATED:
                    row(menu, a, R.drawable.canvas_t22_ic_updated, R.string.updated_title, null,
                            AiStored.chapterItem(assist, com.foobnix.assist.updated.UpdatedChapter.PREFIX, key),
                            () -> com.foobnix.assist.updated.UpdatedScreen.showHere(a, dc));
                    break;
                case ANOTHER_WAY:
                    row(menu, a, R.drawable.canvas_t31_ic_another_way, R.string.canvas_t31_menu_help, null, null,
                            () -> com.foobnix.assist.readsyou.ReadsYou.help(a, dc));
                    break;
                case HEAD_BOOK:
                    head(menu, R.string.wp_ailayout_head_book);
                    break;
                case SKELETON:
                    row(menu, a, R.drawable.ai_ic_skeleton, R.string.canvas_t13_skeleton_first, busyKey(dc, target, AiTask.SKELETON),
                            assist.contains(com.foobnix.assist.skeleton.SkeletonData.KEY),
                            () -> com.foobnix.assist.skeleton.SkeletonScreen.show(a, dc));
                    break;
                case BOOK_MAP:
                    row(menu, a, R.drawable.ai_ic_book_map, R.string.book_map, busyKey(dc, target, AiTask.MAP),
                            com.foobnix.bookmap.MapStore.get().has(target.name),
                            () -> com.foobnix.bookmap.BookMapView.show(a, dc));
                    break;
                case STUDY: {
                    // study mode (F-009): its panel once the book is studied; the colour says whether it has its preview
                    final com.foobnix.study.StudySession study = com.foobnix.study.StudySession.of(dc);
                    final boolean previewed = study != null && study.book().hasPreview();
                    final boolean studying = previewed && study.book().on;
                    final boolean previewBusy = AiBusyButton.isBusy(dc, AiTask.STUDY_PREVIEW);
                    row(menu, a, R.drawable.ai_ic_study, studying ? R.string.study_panel : R.string.study_this_book,
                            previewBusy ? AiTask.key(target.name, AiTask.STUDY_PREVIEW) : null, previewed, () -> {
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
                    row(menu, a, R.drawable.canvas_t29_ic_cast, R.string.canvas_t29_whos_who,
                            busyKey(dc, target, AiTask.FICTION_CAST, AiTask.FICTION_TIMELINE),
                            assist.contains(com.foobnix.assist.fiction.FictionCast.KEY),
                            () -> com.foobnix.assist.fiction.FictionScreen.show(a, dc));
                    break;
                case MARK_BOOK:
                    row(menu, a, R.drawable.ai_ic_mark_book, R.string.wp_ailayout_mark_book, markingBook ? marks : null,
                            data.allMarked(), () -> AiHighlightDialog.start(a, dc, true));
                    break;
                case EXPORT_MD:
                    // the book's AI results (and the reader's marks) as one .md file, shared or saved
                    row(menu, a, R.drawable.ai_ic_export, R.string.ai_export_markdown, null, null,
                            () -> com.foobnix.annotation.MarksExport.start(a, dc.getCurrentBook().getPath(), dc));
                    break;
                case HEAD_REMEMBER:
                    head(menu, R.string.wp_ailayout_head_remember);
                    break;
                case RECALL:
                    // Teach-back is a button of Recall (it follows a recall), not a row of its own
                    row(menu, a, R.drawable.ai_ic_recall, R.string.canvas_t17_title, null, null,
                            () -> com.foobnix.assist.recall.RecallScreen.showHere(a, dc));
                    break;
                case REVIEW_CHAPTER:
                    row(menu, a, R.drawable.canvas_t24_ic_add, R.string.canvas_t24_add_chapter, null, null,
                            () -> com.foobnix.assist.review.Review.addChapter(a, dc));
                    break;
                case REVIEW_TODAY:
                    row(menu, a, R.drawable.canvas_t24_ic_review, R.string.canvas_t24_today, null, null,
                            () -> com.foobnix.assist.review.Review.today(a, dc));
                    break;
                case USE_IT:
                    row(menu, a, R.drawable.canvas_t23_ic_useit, R.string.canvas_t23_title, null, null,
                            () -> com.foobnix.assist.useit.UseIt.open(a, dc));
                    break;
                case EDITION:
                    row(menu, a, R.drawable.canvas_t26_ic_edition, R.string.canvas_t26_title, null, null,
                            () -> com.foobnix.assist.edition.Edition.open(a, dc));
                    break;
                case HEAD_EXPLORE:
                    head(menu, R.string.wp_ailayout_head_explore);
                    break;
                case PATH:
                    row(menu, a, R.drawable.ai_ic_path, R.string.canvas_t20_shortest_path, null, null,
                            () -> com.foobnix.assist.path.PathScreen.show(a, dc));
                    break;
                case TOPIC:
                    row(menu, a, R.drawable.ai_ic_topic, R.string.canvas_t21_menu, null, null,
                            () -> com.foobnix.assist.path.TopicScreen.show(a, dc));
                    break;
                case CONNECTIONS:
                    row(menu, a, R.drawable.canvas_t25_ic_link, R.string.canvas_t25_connections, null, null,
                            () -> com.foobnix.assist.review.ReviewLinksScreen.show(a, dc));
                    break;
                case HEAD_MORE:
                    head(menu, R.string.wp_ailayout_head_more);
                    break;
                case KEY_PASSAGE_TOOLS:
                    row(menu, a, R.drawable.ai_ic_key_tools, R.string.wp_ailayout_key_tools, null, null,
                            () -> showTools(a, anchor, dc, target, data, marking));
                    break;
                case HOW_YOU_READ:
                    row(menu, a, R.drawable.canvas_t32_ic_map, R.string.canvas_t32_menu, null, null,
                            () -> com.foobnix.assist.readsyou.ReadsYou.showMap(a, dc));
                    break;
                case STORED:
                    row(menu, a, R.drawable.canvas_t31_ic_stored, R.string.canvas_t31_stored_title, null, null,
                            () -> com.foobnix.assist.readsyou.ReadsYou.showStored(a, dc));
                    break;
                case HEAD_DANGER:
                    head(menu, R.string.danger_zone);
                    break;
                case CLEAR_ALL:
                    // every stored AI result of the book, here and on the WebDAV server; it asks first
                    danger(row(menu, a, R.drawable.ic_annot_eraser, R.string.clear_ai_title, null, null,
                            () -> ClearAi.ask(a, dc.getCurrentBook().getPath(), null)));
                    break;
                case CLEAR_EVERY_BOOK:
                    // every book's, the same way (DHP 2026-12-14); it asks first
                    danger(row(menu, a, R.drawable.ic_annot_eraser, R.string.clear_ai_all_title, null, null,
                            () -> ClearAi.askAll(a, null)));
                    break;
            }
        }
        menu.show();
    }

    private static void head(MyPopupMenu menu, int text) {
        menu.getMenu().add(text).asTitle();
    }

    /**
     * A row: its name and its icon, every icon in the same ink. While its task is queued or runs
     * ({@code busyKey} the task's key, null when idle) it ends in the task's state pill (a tap shows
     * its progress); else a row whose result is stored ({@code stored} true: opening it costs
     * nothing) ends in a "Ready" pill; one that would ask the API, or has no result to keep, has none.
     * <p>
     * DHP 2026-12-02: three shades of icon (accent, ink, faded) did not read as done or not, and
     * the icons came from three sets. One set now, and the state in words (not the ✓ dropped on
     * 2026-12-01). DHP 2026-12-09: "· running…" after the name was cut off; it is a pill now.
     */
    private static MyPopupMenu.Menu row(MyPopupMenu menu, Activity a, int icon, int text, String busyKey, Boolean stored,
                                        Runnable open) {
        final String status = busyKey != null ? pill(a, busyKey)
                : Boolean.TRUE.equals(stored) ? a.getString(R.string.ai_menu_ready) : null;
        return menu.getMenu().add(text)
                .setIcon(icon)
                .status(status)
                .setOnMenuItemClickListener(item -> {
                    open.run();
                    return true;
                });
    }

    /** A row that deletes: name and icon in the danger colour, as on the library's book sheet. */
    private static void danger(MyPopupMenu.Menu row) {
        final int color = com.foobnix.canvas.CanvasLook.danger();
        row.iconColor(color).textColor(color);
    }

    /** The key of the open book's first task of these kinds queued or running, else null. */
    private static String busyKey(DocumentController dc, AiJobs.Target target, String... kinds) {
        for (String kind : kinds) {
            if (AiBusyButton.isBusy(dc, kind)) {
                return AiTask.key(target.name, kind);
            }
        }
        return null;
    }

    /** The pill of a busy task: "3 of 12", "Running", "Waiting" or "Queued". */
    private static String pill(Activity a, String key) {
        final int[] step = AiProgress.stepOf(key);
        switch (AiRunning.pill(AiProgress.state(key), step[0], step[1], AiProgress.status(key))) {
            case STEP:
                return a.getString(R.string.ai_menu_pill_step, step[0], step[1]);
            case RUNNING:
                return a.getString(R.string.ai_menu_pill_running);
            case WAITING:
                return a.getString(R.string.ai_menu_pill_waiting);
            default:
                return a.getString(R.string.ai_menu_pill_queued);
        }
    }

    /**
     * "Running now" at the top, only for a task going on that has no row of its own here: the
     * book's summary, or the task of another book that the book's tasks wait for (a tap asks
     * whether to stop it). A task with a row shows its state there, once.
     * <p>
     * DHP 2026-12-09: "I want to know which ai task is being done" (the ✦ only turned).
     * DHP 2026-12-10: "Mark the whole book · Waiting" was listed twice (here and under This book),
     * and "Waiting for another AI task to finish…" did not say which.
     */
    private static void running(MyPopupMenu menu, Activity a, DocumentController dc, AiJobs.Target target) {
        boolean headed = false;
        if (AiBusyButton.isBusy(dc, AiTask.BOOK_SUMMARY)) {
            head(menu, R.string.ai_menu_running_now);
            headed = true;
            final String key = AiTask.key(target.name, AiTask.BOOK_SUMMARY);
            menu.getMenu().add(AiNotifications.taskName(a, key, target.name))
                    .setIcon(R.drawable.ai_ic_skeleton)
                    .status(pill(a, key))
                    .setOnMenuItemClickListener(item -> {
                        AiSummaryDialog.showBook(a, dc, null);
                        return true;
                    });
        }
        final String other = AiProgress.running();
        if (other != null && !target.name.equals(AiRunning.bookOf(other)) && AiProgress.isBusy(other)) {
            if (!headed) {
                head(menu, R.string.ai_menu_running_now);
            }
            final String name = AiNotifications.taskName(a, other, target.name);
            menu.getMenu().add(name)
                    .setIcon(R.drawable.ic_ai_sparkle)
                    .status(pill(a, other))
                    .setOnMenuItemClickListener(item -> {
                        confirmStop(a, name, other);
                        return true;
                    });
        }
    }

    /** Stops another book's task the reader cannot open from here; its saved steps stay. */
    private static void confirmStop(Activity a, String name, String key) {
        final AlertDialog d = new AlertDialog.Builder(a)
                .setMessage(a.getString(R.string.ai_menu_stop_task, name))
                .setPositiveButton(R.string.ai_menu_stop, (dialog, w) -> AiWork.cancel(a, key))
                .setNegativeButton(R.string.cancel, null)
                .show();
        if (com.foobnix.canvas.CanvasLook.isOn()) {
            com.foobnix.canvas.dialogs.CanvasDialogs.styleBuilt(d);
        }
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
        final MyPopupMenu menu = new MyPopupMenu(a, anchor).attachBelow(MyPopupMenu.barOf(anchor));
        for (AiMenuRows.Tool row : AiMenuRows.keyPassageTools(busy, !data.highlights.isEmpty(), pdfDrawable)) {
            switch (row) {
                case GOAL:
                    // the book's one reading goal (key passages, Study, Chapter in short)
                    menu.getMenu(R.drawable.ai_ic_key_tools, R.string.ai_goal, () -> {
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
