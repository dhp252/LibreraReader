package com.foobnix.canvas.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.foobnix.android.utils.Keyboards;
import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;
import com.foobnix.canvas.CanvasSheet;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppData;
import com.foobnix.model.AppProfile;
import com.foobnix.model.SimpleMeta;
import com.foobnix.model.Tags2;
import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.pdf.info.Clouds;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.Playlists;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.view.AlertDialogs;
import com.foobnix.pdf.info.view.Dialogs;
import com.foobnix.pdf.info.view.DialogsPlaylist;
import com.foobnix.pdf.info.widget.FileInformationDialog;
import com.foobnix.pdf.info.widget.ShareDialog;
import com.foobnix.pdf.search.activity.msg.UpdateAllFragments;
import com.foobnix.sys.TempHolder;
import com.foobnix.ui2.AppDB;
import com.foobnix.ui2.MainTabs2;
import com.foobnix.ui2.adapter.DefaultListeners;
import com.foobnix.webdav.WebDavCovers;

import org.ebookdroid.BookType;
import org.greenrobot.eventbus.EventBus;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * One options sheet for a book in every library tab (library idea 7): the book on top (cover,
 * title, author, type, size, progress), four quick actions (Favourite, Share, Open with, Info),
 * the rows grouped (Organise; Notes and text), and the destructive ones last in red (Reset reading
 * progress, Erase my annotations, Remove from library, Delete file). The WebDAV tab adds Open,
 * Remove download and Delete from server through {@link Extras}; the Recent tab adds Remove from Recent.
 * <p>
 * It keeps every action the old book menu (ShareDialog) offered for a library book. Reset reading
 * progress, Remove from library and Remove download act at once with an {@link UndoBar} (idea 11);
 * Delete file and Delete from server keep their confirm. In the reader (not MainTabs2) and in the
 * Ink theme the old menu shows as before.
 */
public final class BookSheet {

    /** What a tab adds to the sheet (WebDAV, Recent); each null when it does not apply. */
    public static final class Extras {
        /** Opens the book, downloading it first when this device has none yet. */
        public Runnable open;
        /** Opens it in another app (downloading first); replaces the sheet's own Open with. */
        public Runnable openWith;
        /** Deletes the downloaded copy (the server keeps the book), with Undo. */
        public Runnable removeDownload;
        /** Deletes the book on the server, after a confirm. */
        public Runnable deleteFromServer;
        /** The book's name when the item has no title (a server-only book). */
        public String name;
        /** The Recent tab: takes the book out of the Recent list (the file stays), as the row's ✕ does. */
        public Runnable removeFromRecent;

        /** The WebDAV tab's own actions are among these. */
        boolean webdav() {
            return open != null || openWith != null || removeDownload != null || deleteFromServer != null;
        }
    }

    private BookSheet() {
    }

    /**
     * The sheet for a book of a library list.
     *
     * @param onChanged runs after an action changed the book (list refresh); may be null
     */
    public static void show(Activity a, FileMeta meta, @Nullable Runnable onChanged) {
        show(a, meta, onChanged, null, null);
    }

    /**
     * @param onDelete deletes the file once the confirm was answered (DefaultListeners: and takes it
     *                 out of the list); null: the sheet's own delete
     * @param extras   the WebDAV tab's actions; null elsewhere
     */
    public static void show(final Activity a, final FileMeta meta, @Nullable final Runnable onChanged,
                            @Nullable final Runnable onDelete, @Nullable final Extras extras) {
        if (a == null || meta == null || meta.getPath() == null) {
            return;
        }
        final String path = meta.getPath();
        File file = new File(path);
        if (Clouds.isCloud(path) && Clouds.isCacheFileExist(path)) {
            file = Clouds.getCacheFile(path);
        }
        // the sheet's own delete takes a file off this device; a Dropbox/Drive/OneDrive book is
        // deleted in its cloud by the list's delete only, so without one Delete is not offered
        // (a null action hides it in the book's Info too)
        final boolean deletable = onDelete != null || !Clouds.isCloud(path);
        final Runnable deleteAction = onDelete != null ? onDelete : deletable ? ownDelete(a, meta, onChanged) : null;

        if (!(a instanceof MainTabs2) || !CanvasLook.isOn()) {
            legacy(a, file, path, deleteAction);
            return;
        }
        final boolean serverOnly = WebDavCovers.isItem(path);
        final boolean sd = ExtUtils.isExteralSD(path);
        final boolean local = !serverOnly && (sd || file.isFile());
        final boolean webdav = extras != null && extras.webdav();
        if (!local && !webdav && (extras == null || extras.removeFromRecent == null)) {
            // the file has gone: the old menu said so too
            ExtUtils.doifFileExists(a, path);
            return;
        }
        if (local && !webdav && !sd && ExtUtils.isNotSupportedFile(file)) {
            // an archive: its own short menu (convert, open with, send, delete, info)
            ShareDialog.showArchive(a, file, deleteAction);
            return;
        }
        try {
            build(a, meta, file, local, onChanged, deleteAction, deletable, extras);
        } catch (Exception e) {
            LOG.e(e);
            legacy(a, file, path, deleteAction);
        }
    }

    /** The old menus, as DefaultListeners.getOnMenuClick showed them. */
    private static void legacy(Activity a, File file, String path, Runnable deleteAction) {
        if (ExtUtils.isExteralSD(path)) {
            ShareDialog.show(a, file, deleteAction, -1, null, null);
        } else if (ExtUtils.doifFileExists(a, path)) {
            if (ExtUtils.isNotSupportedFile(file)) {
                ShareDialog.showArchive(a, file, deleteAction);
            } else {
                ShareDialog.show(a, file, deleteAction, -1, null, null);
            }
        }
    }

    /** Delete file without a list to take it out of: the file, its library entry, its recent entry. */
    private static Runnable ownDelete(final Activity a, final FileMeta meta, @Nullable final Runnable onChanged) {
        return () -> {
            final String path = meta.getPath();
            boolean deleted;
            try {
                if (ExtUtils.isExteralSD(path)) {
                    final androidx.documentfile.provider.DocumentFile doc =
                            androidx.documentfile.provider.DocumentFile.fromSingleUri(a, android.net.Uri.parse(path));
                    deleted = doc != null && doc.delete();
                } else {
                    deleted = new File(path).delete();
                }
            } catch (Exception e) {
                LOG.e(e);
                deleted = false;
            }
            if (deleted) {
                TempHolder.listHash++;
                AppDB.get().delete(meta);
                Tags2.updateTagsDB();
                BookActions.refresh(onChanged);
            } else {
                Toast.makeText(a, R.string.can_t_delete_file, Toast.LENGTH_LONG).show();
            }
        };
    }

    private static BookSheetPlan.Flags flags(Activity a, File file, boolean local, boolean deletable, @Nullable Extras extras) {
        final String fp = file.getPath();
        final boolean sd = ExtUtils.isExteralSD(fp);
        final boolean cloud = Clouds.isCloud(fp);
        final BookSheetPlan.Flags f = new BookSheetPlan.Flags();
        f.local = local;
        f.canOpenWith = local || (extras != null && extras.openWith != null);
        if (extras != null) {
            f.webdavOpen = extras.open != null;
            f.webdavRemoveDownload = local && extras.removeDownload != null;
            f.webdavDeleteServer = extras.deleteFromServer != null;
            f.removeFromRecent = extras.removeFromRecent != null;
        }
        if (!local) {
            return f;
        }
        f.canStar = !sd && !cloud;
        f.canSend = true;
        f.showInfo = !sd;
        f.isTxt = BookType.TXT.is(fp);
        f.canTag = !sd && !cloud;
        f.isPlaylist = file.getName().endsWith(Playlists.L_PLAYLIST);
        f.excluded = AppData.get().getAllExcluded().contains(new SimpleMeta(fp));
        f.canCopy = !sd && !cloud;
        f.syncOffered = ShareDialog.isSyncOffered(a, file);
        f.cloudsEnabled = AppsConfig.isCloudsEnable;
        f.canExportNotes = com.foobnix.annotation.AnnotationSession.supports(fp);
        f.isPdf = BookType.PDF.is(fp);
        f.canDelete = deletable && (sd || cloud || file.canWrite()) && !fp.contains(AppProfile.PROFILE_PREFIX);
        f.hasAiResults = com.foobnix.ai.ClearAi.hasResults(fp);
        return f;
    }

    // drawing

    private static void build(final Activity a, final FileMeta meta, final File file, final boolean local,
                              @Nullable final Runnable onChanged, final Runnable deleteAction,
                              final boolean deletable, @Nullable final Extras extras) {
        final BookSheetPlan plan = BookSheetPlan.of(flags(a, file, local, deletable, extras));
        final Dialog[] dialog = new Dialog[1];

        final LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.addView(header(a, meta, file, local, extras));

        final FileMeta starMeta = plan.quick.contains(BookSheetPlan.FAVOURITE) ? ShareDialog.starMeta(file) : null;
        final boolean starred = starMeta != null && Boolean.TRUE.equals(starMeta.getIsStar());

        final Act act = action -> {
            if (dialog[0] != null) {
                dialog[0].dismiss();
            }
            try {
                run(a, action, meta, file, starMeta, onChanged, deleteAction, extras);
            } catch (Exception e) {
                LOG.e(e);
            }
        };

        if (!plan.quick.isEmpty()) {
            final LinearLayout quick = new LinearLayout(a);
            quick.setOrientation(LinearLayout.HORIZONTAL);
            final LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qlp.topMargin = CanvasLook.dp(16);
            for (int action : plan.quick) {
                quick.addView(tile(a, action, starred, act), new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            body.addView(quick, qlp);
        }
        group(a, body, R.string.book_sheet_group_organise, plan.organise, false, act);
        group(a, body, R.string.book_sheet_group_notes, plan.notes, false, act);
        group(a, body, 0, plan.danger, true, act);

        final ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog[0] = CanvasSheet.show(a, scroll);
        dialog[0].setOnDismissListener(d -> Keyboards.hideNavigation(a));
    }

    private interface Act {
        void on(int action);
    }

    private static View header(Activity a, FileMeta meta, File file, boolean local, @Nullable Extras extras) {
        final LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        final ImageView cover = new ImageView(a);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(CanvasParts.round(CanvasLook.surface2(), CanvasLook.line(), CanvasLook.dp(6)));
        cover.setClipToOutline(true);
        cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        final LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(CanvasLook.dp(56), CanvasLook.dp(84));
        clp.rightMargin = CanvasLook.dp(14);
        row.addView(cover, clp);
        try {
            IMG.getCoverPageWithEffect(a, meta.getPath(), null).into(cover);
        } catch (Exception e) {
            LOG.e(e);
        }

        final LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView title = new TextView(a);
        CanvasParts.text(title, CanvasLook.TEXT_BODY + 2, 600);
        title.setMaxLines(3);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(titleOf(meta, file, extras));
        words.addView(title);

        final String author = meta.getAuthor();
        if (!TextUtils.isEmpty(author)) {
            final TextView by = new TextView(a);
            CanvasParts.text(by, CanvasLook.TEXT_SMALL + 1, 400);
            by.setTextColor(CanvasLook.ink2());
            by.setMaxLines(2);
            by.setEllipsize(TextUtils.TruncateAt.END);
            by.setText(author);
            words.addView(by, topMargin(2));
        }

        final TextView details = new TextView(a);
        CanvasParts.secondary(details);
        details.setText(detailsOf(meta, file, local));
        words.addView(details, topMargin(4));

        // not on this device: a server-only WebDAV book, or (from Recent) a file that has gone
        final String progress = local ? progressOf(a, meta)
                : a.getString(extras != null && extras.webdav() ? R.string.book_sheet_on_server : R.string.file_not_found);
        if (progress != null) {
            final TextView line = new TextView(a);
            CanvasParts.secondary(line);
            line.setText(progress);
            words.addView(line, topMargin(2));
        }
        return row;
    }

    private static String titleOf(FileMeta meta, File file, @Nullable Extras extras) {
        if (!TextUtils.isEmpty(meta.getTitle())) {
            return meta.getTitle();
        }
        if (extras != null && !TextUtils.isEmpty(extras.name)) {
            return extras.name;
        }
        return file.getName();
    }

    /** "EPUB · 1.2 MB". */
    private static String detailsOf(FileMeta meta, File file, boolean local) {
        String ext = meta.getExt();
        if (TextUtils.isEmpty(ext)) {
            ext = ExtUtils.getFileExtension(file.getName());
        }
        String size = meta.getSizeTxt();
        if (TextUtils.isEmpty(size)) {
            if (meta.getSize() != null && meta.getSize() > 0) {
                size = ExtUtils.readableFileSize(meta.getSize());
            } else if (local && file.isFile()) {
                size = ExtUtils.readableFileSize(file.length());
            }
        }
        final StringBuilder s = new StringBuilder();
        if (!TextUtils.isEmpty(ext)) {
            s.append(ext.toUpperCase(Locale.getDefault()));
        }
        if (!TextUtils.isEmpty(size)) {
            if (s.length() > 0) {
                s.append(" · ");
            }
            s.append(size);
        }
        return s.toString();
    }

    /** "42% · page 61 of 146", "42%" when the page count is not known, Finished, Not started. */
    private static String progressOf(Activity a, FileMeta meta) {
        final Float progress = meta.getIsRecentProgress();
        final int percent = CoverState.percent(progress);
        if (percent <= 0) {
            return a.getString(R.string.book_sheet_not_started);
        }
        if (CoverState.fraction(progress) >= CoverState.FINISHED_AT) {
            return a.getString(R.string.book_sheet_finished);
        }
        final Integer pages = meta.getPages();
        if (pages != null && pages > 0) {
            final int page = Math.max(1, Math.min(pages, Math.round(CoverState.fraction(progress) * pages)));
            return a.getString(R.string.book_sheet_percent_page, percent, page, pages);
        }
        return a.getString(R.string.book_sheet_percent, percent);
    }

    private static View tile(Activity a, final int action, boolean starred, final Act act) {
        final int icon;
        final int label;
        switch (action) {
            case BookSheetPlan.OPEN:
                icon = R.drawable.book_sheet_ic_open;
                label = R.string.book_sheet_open;
                break;
            case BookSheetPlan.FAVOURITE:
                icon = starred ? R.drawable.book_sheet_ic_heart_on : R.drawable.book_sheet_ic_heart;
                label = starred ? R.string.book_sheet_favourited : R.string.book_sheet_favourite;
                break;
            case BookSheetPlan.SHARE:
                icon = R.drawable.book_sheet_ic_share;
                label = R.string.book_sheet_share;
                break;
            case BookSheetPlan.OPEN_WITH:
                icon = R.drawable.book_sheet_ic_open_with;
                label = R.string.book_sheet_open_with;
                break;
            default:
                icon = R.drawable.book_sheet_ic_info;
                label = R.string.book_sheet_info;
                break;
        }
        final LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, CanvasLook.dp(6), 0, CanvasLook.dp(6));
        t.setBackground(CanvasParts.ripple(null));
        t.setMinimumHeight(CanvasLook.target());

        final ImageView image = new ImageView(a);
        image.setImageResource(icon);
        image.setScaleType(ImageView.ScaleType.CENTER);
        final boolean on = action == BookSheetPlan.FAVOURITE && starred;
        image.setBackground(CanvasParts.round(on ? CanvasLook.accentTint() : CanvasLook.surface2(), 0, CanvasLook.dp(24)));
        image.setImageTintList(ColorStateList.valueOf(on ? CanvasLook.accent() : CanvasLook.ink2()));
        image.setImageTintMode(PorterDuff.Mode.SRC_IN);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        t.addView(image, new LinearLayout.LayoutParams(CanvasLook.dp(48), CanvasLook.dp(48)));

        final TextView text = new TextView(a);
        CanvasParts.text(text, CanvasLook.TEXT_SMALL, 500);
        text.setTextColor(CanvasLook.ink2());
        text.setGravity(Gravity.CENTER);
        text.setMaxLines(2);
        text.setText(label);
        t.addView(text, topMargin(6));

        t.setOnClickListener(v -> act.on(action));
        return t;
    }

    private static void group(Activity a, LinearLayout body, int label, List<Integer> actions, boolean danger, Act act) {
        if (actions.isEmpty()) {
            return;
        }
        if (label != 0) {
            final TextView head = new TextView(a);
            CanvasParts.label(head, false);
            head.setText(label);
            head.setPadding(CanvasLook.dp(4), 0, 0, 0);
            androidx.core.view.ViewCompat.setAccessibilityHeading(head, true);
            body.addView(head, topMargin(18));
        }
        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(CanvasParts.card());
        card.setClipToOutline(true);
        for (int i = 0; i < actions.size(); i++) {
            if (i > 0) {
                final View rule = new View(a);
                rule.setBackgroundColor(CanvasLook.line());
                final LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, CanvasLook.dp(1)));
                rlp.leftMargin = CanvasLook.dp(50);
                card.addView(rule, rlp);
            }
            card.addView(row(a, actions.get(i), danger, act));
        }
        body.addView(card, topMargin(label != 0 ? 6 : 18));
    }

    private static View row(Activity a, final int action, boolean danger, final Act act) {
        final LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(CanvasLook.dp(48));
        r.setPadding(CanvasLook.dp(16), 0, CanvasLook.dp(16), 0);
        r.setBackground(CanvasParts.ripple(null));
        final int color = danger ? danger() : CanvasLook.ink();

        final ImageView icon = new ImageView(a);
        icon.setImageResource(rowIcon(action));
        icon.setColorFilter(danger ? danger() : CanvasLook.ink2(), PorterDuff.Mode.SRC_ATOP);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        final LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(CanvasLook.dp(20), CanvasLook.dp(20));
        ilp.rightMargin = CanvasLook.dp(14);
        r.addView(icon, ilp);

        final TextView text = new TextView(a);
        CanvasParts.text(text, CanvasLook.TEXT_BODY, 500);
        text.setTextColor(color);
        text.setText(rowLabel(action));
        r.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        r.setOnClickListener(v -> act.on(action));
        return r;
    }

    /** Destructive rows: the look's red (the selection bar's Delete has the same). */
    static int danger() {
        return CanvasLook.danger();
    }

    private static int rowLabel(int action) {
        switch (action) {
            case BookSheetPlan.EDIT:
                return R.string.edit;
            case BookSheetPlan.TAGS:
                return R.string.add_tags;
            case BookSheetPlan.PLAYLIST:
                return R.string.add_to_playlist;
            case BookSheetPlan.ADD_TO_LIBRARY:
                return R.string.book_sheet_add_back;
            case BookSheetPlan.COPY:
                return R.string.copy;
            case BookSheetPlan.SYNC:
                return R.string.sync_book;
            case BookSheetPlan.UPLOAD:
                return R.string.upload_to_cloud;
            case BookSheetPlan.REMOVE_FROM_RECENT:
                return R.string.book_sheet_remove_from_recent;
            case BookSheetPlan.EXPORT_NOTES:
                return R.string.marks_export;
            case BookSheetPlan.REFLOW:
                return R.string.make_text_reflow;
            case BookSheetPlan.RESET_PROGRESS:
                return R.string.book_sheet_reset_progress;
            case BookSheetPlan.ERASE_MARKS:
                return R.string.erase_marks_row;
            case BookSheetPlan.CLEAR_AI:
                return R.string.clear_ai_title;
            case BookSheetPlan.REMOVE_DOWNLOAD:
                return R.string.book_sheet_remove_download;
            case BookSheetPlan.REMOVE_FROM_LIBRARY:
                return R.string.book_sheet_remove_from_library;
            case BookSheetPlan.DELETE_FILE:
                return R.string.book_sheet_delete_file;
            default:
                return R.string.book_sheet_delete_server;
        }
    }

    private static int rowIcon(int action) {
        switch (action) {
            case BookSheetPlan.EDIT:
                return R.drawable.glyphicons_151_square_edit;
            case BookSheetPlan.TAGS:
                return R.drawable.glyphicons_67_tags;
            case BookSheetPlan.PLAYLIST:
                return R.drawable.glyphicons_160_playlist;
            case BookSheetPlan.ADD_TO_LIBRARY:
                return R.drawable.glyphicons_631_circle_plus;
            case BookSheetPlan.COPY:
                return R.drawable.glyphicons_614_copy;
            case BookSheetPlan.SYNC:
                return R.drawable.glyphicons_761_sync;
            case BookSheetPlan.UPLOAD:
                return R.drawable.glyphicons_545_cloud_upload;
            case BookSheetPlan.REMOVE_FROM_RECENT:
                return R.drawable.lib_ic_close;
            case BookSheetPlan.EXPORT_NOTES:
                return R.drawable.glyphicons_301_square_upload;
            case BookSheetPlan.REFLOW:
                return R.drawable.glyphicons_114_paragraph_justify;
            case BookSheetPlan.RESET_PROGRESS:
                return R.drawable.glyphicons_885_step_back;
            case BookSheetPlan.ERASE_MARKS:
                return R.drawable.ic_annot_eraser;
            case BookSheetPlan.CLEAR_AI:
                return R.drawable.ic_ai_sparkle;
            case BookSheetPlan.REMOVE_DOWNLOAD:
                return R.drawable.glyphicons_302_square_download;
            case BookSheetPlan.REMOVE_FROM_LIBRARY:
                return R.drawable.glyphicons_632_circle_minus;
            case BookSheetPlan.DELETE_FILE:
                return R.drawable.glyphicons_17_bin;
            default:
                return R.drawable.glyphicons_544_cloud;
        }
    }

    // actions

    private static void run(final Activity a, int action, FileMeta meta, final File file, @Nullable FileMeta starMeta,
                            @Nullable final Runnable onChanged, Runnable deleteAction, @Nullable Extras extras) {
        switch (action) {
            case BookSheetPlan.OPEN:
                if (extras != null && extras.open != null) {
                    extras.open.run();
                }
                break;
            case BookSheetPlan.FAVOURITE:
                if (starMeta != null) {
                    DefaultListeners.getOnStarClick(a).onResultRecive(starMeta, null);
                    if (starMeta != meta && meta.getPath().equals(starMeta.getPath())) {
                        // the list's own copy shows the heart at once
                        meta.setIsStar(starMeta.getIsStar());
                    }
                    BookActions.refresh(onChanged);
                }
                break;
            case BookSheetPlan.SHARE:
                ExtUtils.sendFileTo(a, file);
                break;
            case BookSheetPlan.OPEN_WITH:
                if (extras != null && extras.openWith != null) {
                    extras.openWith.run();
                } else {
                    ExtUtils.openWith(a, file);
                }
                break;
            case BookSheetPlan.INFO:
                FileInformationDialog.showFileInfoDialog(a, file, deleteAction);
                break;
            case BookSheetPlan.EDIT:
                AlertDialogs.editFileTxt(a, file, AppProfile.DOWNLOADS_DIR, string -> {
                    ExtUtils.openFile(a, new FileMeta(string));
                    return false;
                });
                break;
            case BookSheetPlan.TAGS:
                Dialogs.showTagsDialog(a, file, false, () -> {
                    Tags2.updateTagsDB();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                });
                break;
            case BookSheetPlan.PLAYLIST:
                DialogsPlaylist.showPlaylistsDialog(a, null, file);
                break;
            case BookSheetPlan.ADD_TO_LIBRARY:
                BookActions.addToLibrary(file.getPath(), onChanged);
                break;
            case BookSheetPlan.COPY:
                TempHolder.get().copyFromPath = file.getPath();
                Toast.makeText(a, R.string.copy, Toast.LENGTH_SHORT).show();
                EventBus.getDefault().post(new UpdateAllFragments());
                break;
            case BookSheetPlan.SYNC:
                ShareDialog.syncBook(a, file);
                break;
            case BookSheetPlan.UPLOAD:
                ShareDialog.showAddToCloudDialog(a, file);
                break;
            case BookSheetPlan.EXPORT_NOTES:
                com.foobnix.annotation.MarksExport.start(a, file.getPath(), null);
                break;
            case BookSheetPlan.REFLOW:
                // as the old menu: page -1 + 1, the reflow opens at its start
                ExtUtils.openPDFInTextReflow(a, file, 0, null);
                break;
            case BookSheetPlan.REMOVE_FROM_RECENT:
                if (extras != null && extras.removeFromRecent != null) {
                    extras.removeFromRecent.run();
                }
                break;
            case BookSheetPlan.RESET_PROGRESS:
                BookActions.resetProgress(a, file.getPath(), onChanged);
                break;
            case BookSheetPlan.ERASE_MARKS:
                com.foobnix.annotation.EraseMarks.ask(a, file.getPath());
                break;
            case BookSheetPlan.CLEAR_AI:
                com.foobnix.ai.ClearAi.ask(a, file.getPath(), onChanged);
                break;
            case BookSheetPlan.REMOVE_DOWNLOAD:
                if (extras != null && extras.removeDownload != null) {
                    extras.removeDownload.run();
                }
                break;
            case BookSheetPlan.REMOVE_FROM_LIBRARY:
                BookActions.removeFromLibrary(a, file.getPath(), onChanged);
                break;
            case BookSheetPlan.DELETE_FILE:
                FileInformationDialog.dialogDelete(a, file, deleteAction);
                break;
            case BookSheetPlan.DELETE_SERVER:
                if (extras != null && extras.deleteFromServer != null) {
                    extras.deleteFromServer.run();
                }
                break;
            default:
                break;
        }
    }

    private static LinearLayout.LayoutParams topMargin(int dp) {
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = CanvasLook.dp(dp);
        return lp;
    }
}
