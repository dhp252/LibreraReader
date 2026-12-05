package com.foobnix.canvas.library;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.ResultResponse;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;
import com.foobnix.canvas.dialogs.CanvasDialogs;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.Tags2;
import com.foobnix.pdf.info.Clouds;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.Playlists;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.view.Dialogs;
import com.foobnix.sys.TempHolder;
import com.foobnix.ui2.AppDB;
import com.foobnix.ui2.MainTabs2;
import com.foobnix.ui2.adapter.DefaultListeners;
import com.foobnix.ui2.adapter.FileMetaAdapter;
import com.foobnix.webdav.WebDavClient;
import com.foobnix.webdav.WebDavCovers;
import com.foobnix.webdav.WebDavDownloads;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Selecting several books in the library (DHP 2026-12-05, library idea 8). On the main screen's
 * tabs a long press on a book ticks it ({@link Selection}) and brings up this bar at the foot of
 * the screen: how many are ticked, ✕, and what can be done to all of them at once — Download
 * (books only on the WebDAV server, through the same queue as "Download all"), Remove download
 * (the downloaded copies of WebDAV books, with Undo), Tag, Favorite, Delete (asks once for all),
 * and More (the book's own sheet) while exactly one is ticked. An action that applies to none of
 * the ticked books is not shown.
 * <p>
 * While the bar is up a tap ticks or unticks a book instead of opening it (FileMetaAdapter).
 * Back, ✕, leaving the tab or taking off the last tick ends it. Only in the canvas look: in the
 * Ink theme a long press keeps doing what it did ({@code AppState.defaultLongClick}).
 */
public final class SelectionBar {

    /**
     * The WebDAV tab's part (null elsewhere): which server book an item is, how a book is
     * fetched, and how the tab shows its folder afresh after books changed on this device.
     */
    public interface Host {
        /** The server file behind an item (a server-only book or its downloaded copy); null when there is none. */
        @Nullable
        WebDavClient.Entry entryOf(FileMeta item);

        WebDavDownloads.Fetcher fetcher();

        void refresh();
    }

    /** A {@link Host} made of the WebDAV tab's own pieces. */
    public static final class WebDavHost implements Host {
        private final Function<String, WebDavClient.Entry> entries;
        private final WebDavDownloads.Fetcher fetcher;
        private final Runnable refresh;

        /**
         * @param entries the tab's listed items by item path (a server-only item's "webdav:" path or a local copy's path)
         * @param fetcher what "Download all" fetches a book with
         * @param refresh the tab's populate
         */
        public WebDavHost(Function<String, WebDavClient.Entry> entries, WebDavDownloads.Fetcher fetcher, Runnable refresh) {
            this.entries = entries;
            this.fetcher = fetcher;
            this.refresh = refresh;
        }

        /** As above, from the tab's map of listed items. */
        public WebDavHost(final Map<String, WebDavClient.Entry> entries, WebDavDownloads.Fetcher fetcher, Runnable refresh) {
            this(entries::get, fetcher, refresh);
        }

        @Override
        public WebDavClient.Entry entryOf(FileMeta item) {
            if (item == null || item.getPath() == null) {
                return null;
            }
            final WebDavClient.Entry e = entries.apply(item.getPath());
            return e == null || e.directory ? null : e;
        }

        @Override
        public WebDavDownloads.Fetcher fetcher() {
            return fetcher;
        }

        @Override
        public void refresh() {
            if (refresh != null) {
                refresh.run();
            }
        }
    }

    private static WeakReference<SelectionBar> current;

    private final Activity a;
    private final FileMetaAdapter adapter;
    private final Selection selection;
    @Nullable
    private final Host host;

    private View bar;
    private TextView count;
    private TextView download, removeDownload, tag, favorite, delete, more;
    private boolean shown;

    private SelectionBar(Activity a, FileMetaAdapter adapter, @Nullable Host host) {
        this.a = a;
        this.adapter = adapter;
        this.host = host;
        Selection s = adapter.getSelection();
        if (s == null) {
            s = new Selection();
            adapter.setSelection(s);
        }
        this.selection = s;
        selection.setListener(this::onChanged);
    }

    // ---- entry points --------------------------------------------------------------------------

    /**
     * A long press on {@code meta}: starts selecting with it ticked (or ticks it while selecting).
     *
     * @param host the WebDAV tab's part, null elsewhere
     * @return false when selection does not apply here (not the main screen, the Ink theme, not
     * a book): the caller does what a long press did before
     */
    public static boolean start(Activity a, FileMetaAdapter adapter, FileMeta meta, @Nullable Host host) {
        if (!(a instanceof MainTabs2) || adapter == null || !CanvasLook.isOn() || !isBook(meta)) {
            return false;
        }
        try {
            SelectionBar bar = current == null ? null : current.get();
            if (bar != null && (bar.a != a || bar.adapter != adapter)) {
                bar.selection.end();
                bar = null;
            }
            if (bar == null) {
                bar = new SelectionBar(a, adapter, host);
                current = new WeakReference<>(bar);
            }
            bar.selection.start(meta.getPath());
            return true;
        } catch (Exception e) {
            LOG.e(e);
            return false;
        }
    }

    /**
     * Ends the selection on this screen (Back, a tab left).
     *
     * @return a selection was going on
     */
    public static boolean end(Activity a) {
        final SelectionBar bar = current == null ? null : current.get();
        if (bar == null || bar.a != a || !bar.selection.isActive()) {
            return false;
        }
        bar.selection.end();
        return true;
    }

    /**
     * A book can be ticked: a file on this device or a WebDAV book (not a folder, a tag, a
     * playlist, a book of Dropbox/Drive/OneDrive or one on an SD card reached through Android).
     */
    public static boolean isBook(FileMeta meta) {
        if (meta == null || meta.getPath() == null) {
            return false;
        }
        final Integer type = meta.getCusType();
        if (type != null && type != FileMetaAdapter.DISPLAY_TYPE_FILE) {
            return false;
        }
        final String path = meta.getPath();
        if (WebDavCovers.isItem(path)) {
            return !WebDavCovers.isFolderItem(path);
        }
        if (path.endsWith(Playlists.L_PLAYLIST) || path.startsWith(Clouds.PREFIX_CLOUD) || ExtUtils.isExteralSD(path)) {
            return false;
        }
        return !new File(path).isDirectory();
    }

    // ---- state -----------------------------------------------------------------------------------

    private void onChanged(Selection s) {
        if (!s.isActive()) {
            hide();
            adapter.repaintSelection();
            if (current != null && current.get() == this) {
                current = null;
            }
            return;
        }
        if (!shown) {
            show();
        }
        // every book on screen gets its round, and a book shown twice (in the row of starred books
        // and in the list) its tick in both places
        adapter.repaintSelection();
        update();
    }

    // ---- the list's last rows stay clear of the bar ----------------------------------------------

    private androidx.recyclerview.widget.RecyclerView padded;
    private int paddedBottom;
    private boolean paddedClip;

    /** While selecting the list gets room at its foot for the bar, so its last books can be reached. */
    private void padList() {
        final androidx.recyclerview.widget.RecyclerView list = adapter.getAttachedList();
        if (list == null || bar == null) {
            return;
        }
        if (padded != list) {
            unpadList();
            padded = list;
            paddedBottom = list.getPaddingBottom();
            paddedClip = list.getClipToPadding();
        }
        final View content = a.findViewById(android.R.id.content);
        if (content == null || bar.getHeight() == 0) {
            return;
        }
        final int[] at = new int[2];
        final int[] root = new int[2];
        list.getLocationInWindow(at);
        content.getLocationInWindow(root);
        // how far the bar (where it rests, not where it slides in from) reaches up over the list
        final int over = (at[1] - root[1] + list.getHeight()) - bar.getTop();
        final int bottom = paddedBottom + (over > 0 ? over + CanvasLook.dp(8) : 0);
        if (list.getPaddingBottom() != bottom) {
            list.setClipToPadding(false);
            list.setPadding(list.getPaddingLeft(), list.getPaddingTop(), list.getPaddingRight(), bottom);
        }
    }

    private void unpadList() {
        final androidx.recyclerview.widget.RecyclerView list = padded;
        padded = null;
        if (list != null) {
            list.setPadding(list.getPaddingLeft(), list.getPaddingTop(), list.getPaddingRight(), paddedBottom);
            list.setClipToPadding(paddedClip);
        }
    }

    private void update() {
        if (bar == null) {
            return;
        }
        final int n = selection.count();
        count.setText(a.getResources().getQuantityString(R.plurals.selection_count, n, n));
        final List<FileMeta> metas = ticked();
        visible(download, !toDownload(metas).isEmpty());
        visible(removeDownload, !downloadedCopies(metas).isEmpty());
        final List<FileMeta> local = onDevice(metas);
        visible(tag, !local.isEmpty());
        visible(favorite, !local.isEmpty());
        favorite.setText(Selection.favouriteAddsAll(stars(local)) ? R.string.selection_favorite : R.string.selection_unfavorite);
        visible(delete, !deletable(metas).isEmpty());
        visible(more, n == 1);
    }

    private static void visible(View v, boolean on) {
        v.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** The ticked books, as the list holds them where it does. */
    private List<FileMeta> ticked() {
        final List<FileMeta> res = new ArrayList<>();
        for (String path : selection.paths()) {
            res.add(metaOf(path));
        }
        return res;
    }

    private FileMeta metaOf(String path) {
        for (FileMeta m : adapter.getItemsList()) {
            if (m != null && path.equals(m.getPath())) {
                return m;
            }
        }
        try {
            final FileMeta saved = WebDavCovers.isItem(path) ? null : AppDB.get().load(path);
            if (saved != null) {
                return saved;
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return new FileMeta(path);
    }

    /** Books only on the server, not waiting or coming down already. */
    private List<WebDavClient.Entry> toDownload(List<FileMeta> metas) {
        final List<WebDavClient.Entry> res = new ArrayList<>();
        if (host == null) {
            return res;
        }
        for (FileMeta m : metas) {
            if (!WebDavCovers.isItem(m.getPath())) {
                continue;
            }
            final WebDavClient.Entry e = host.entryOf(m);
            if (e != null && WebDavDownloads.get().stateOf(e.path) == WebDavDownloads.NONE) {
                res.add(e);
            }
        }
        return res;
    }

    /** The WebDAV tab's books that are downloaded copies (the server keeps the book). */
    private List<FileMeta> downloadedCopies(List<FileMeta> metas) {
        final List<FileMeta> res = new ArrayList<>();
        if (host == null) {
            return res;
        }
        for (FileMeta m : metas) {
            if (!WebDavCovers.isItem(m.getPath()) && host.entryOf(m) != null && new File(m.getPath()).isFile()) {
                res.add(m);
            }
        }
        return res;
    }

    /** Books that are files on this device (tags and favorites are kept by file). */
    private static List<FileMeta> onDevice(List<FileMeta> metas) {
        final List<FileMeta> res = new ArrayList<>();
        for (FileMeta m : metas) {
            if (!WebDavCovers.isItem(m.getPath()) && new File(m.getPath()).isFile()) {
                res.add(m);
            }
        }
        return res;
    }

    /**
     * Books Delete takes off this device: not the downloaded copies in the WebDAV tab (Remove
     * download is theirs, and the server keeps them) and nothing only on the server.
     */
    private List<FileMeta> deletable(List<FileMeta> metas) {
        final List<FileMeta> res = new ArrayList<>();
        for (FileMeta m : onDevice(metas)) {
            if (host == null || host.entryOf(m) == null) {
                res.add(m);
            }
        }
        return res;
    }

    private static boolean[] stars(List<FileMeta> metas) {
        final boolean[] res = new boolean[metas.size()];
        for (int i = 0; i < res.length; i++) {
            res[i] = isStar(metas.get(i));
        }
        return res;
    }

    private static boolean isStar(FileMeta m) {
        final Boolean star = m.getIsStar();
        if (star != null) {
            return star;
        }
        try {
            return AppDB.get().isStarFolder(m.getPath());
        } catch (Exception e) {
            return false;
        }
    }

    // ---- the actions -----------------------------------------------------------------------------

    private void onDownload() {
        final List<WebDavClient.Entry> todo = toDownload(ticked());
        if (host == null || todo.isEmpty()) {
            return;
        }
        // the queue of "Download all": its status line counts them and its Stop stops them
        final int added = WebDavDownloads.get().enqueue(todo, host.fetcher());
        selection.end();
        if (added > 0) {
            Toast.makeText(a, a.getResources().getQuantityString(R.plurals.selection_downloading, added, added), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Takes the downloaded copies off this device at once; Undo puts them back. Until the Undo
     * bar goes each copy is only renamed to a hidden name beside it ({@link UndoName}, the same
     * as the book sheet's Remove download: neither listed nor synced, swept when left behind),
     * and deleted when the bar goes without Undo.
     */
    private void onRemoveDownload() {
        final List<FileMeta> copies = downloadedCopies(ticked());
        if (host == null || copies.isEmpty()) {
            return;
        }
        final List<File[]> moved = new ArrayList<>();
        final long now = System.currentTimeMillis();
        final Set<File> swept = new LinkedHashSet<>();
        for (FileMeta m : copies) {
            final File file = new File(m.getPath());
            final File hidden = new File(file.getParentFile(), UndoName.hide(file.getName(), now));
            if (file.getParentFile() != null && swept.add(file.getParentFile())) {
                // copies left hidden by an app closed during an earlier bar
                UndoName.sweep(file.getParentFile(), now);
            }
            if (file.renameTo(hidden)) {
                moved.add(new File[]{file, hidden});
                final WebDavClient.Entry e = host.entryOf(m);
                if (e != null) {
                    // a book fetched a moment ago offers its download badge again at once
                    WebDavDownloads.get().forget(e.path);
                }
            } else {
                LOG.d("Selection cannot remove", file);
            }
        }
        selection.end();
        host.refresh();
        if (moved.isEmpty()) {
            Toast.makeText(a, R.string.can_t_delete_file, Toast.LENGTH_SHORT).show();
            return;
        }
        final AtomicBoolean settled = new AtomicBoolean();
        final Host h = host;
        UndoBar.show(a, a.getResources().getQuantityString(R.plurals.selection_downloads_removed, moved.size(), moved.size()),
                () -> {
                    if (settled.compareAndSet(false, true)) {
                        for (File[] pair : moved) {
                            // downloaded again meanwhile: that copy stays, the hidden one goes
                            if (pair[0].exists() || !pair[1].renameTo(pair[0])) {
                                if (!pair[1].delete()) {
                                    LOG.d("Selection cannot restore", pair[0]);
                                }
                            }
                        }
                        h.refresh();
                    }
                },
                () -> {
                    if (settled.compareAndSet(false, true)) {
                        for (File[] pair : moved) {
                            if (pair[1].exists() && !pair[1].delete()) {
                                LOG.d("Selection cannot delete", pair[1]);
                            }
                        }
                    }
                });
    }

    /**
     * Tags for all ticked books: the tags every one has are ticked; ticking one adds it to all,
     * unticking one they all had takes it off all, one only some have stays as it was.
     */
    private void onTag() {
        final List<FileMeta> books = onDevice(ticked());
        if (books.isEmpty()) {
            return;
        }
        final List<List<String>> perBook = new ArrayList<>();
        for (FileMeta m : books) {
            perBook.add(Tags2.getAllTagsByFile(new File(m.getPath())));
        }
        final Set<String> wereOnAll = Selection.tagsOnAll(perBook);
        final List<String> all = Tags2.getAllTags();
        final Set<String> ticked = new LinkedHashSet<>(wereOnAll);
        final boolean[] checked = new boolean[all.size()];
        for (int i = 0; i < checked.length; i++) {
            checked[i] = wereOnAll.contains(all.get(i));
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(a)
                .setTitle(a.getResources().getQuantityString(R.plurals.selection_tag_title, books.size(), books.size()))
                .setNeutralButton(R.string.selection_create_tag, (d, w) -> Dialogs.addTagsDialog(a, this::onTag))
                .setNegativeButton(R.string.cancel, null);
        if (all.isEmpty()) {
            builder.setMessage(R.string.selection_no_tags);
        } else {
            builder.setMultiChoiceItems(all.toArray(new String[0]), checked, (d, which, on) -> {
                if (on) {
                    ticked.add(all.get(which));
                } else {
                    ticked.remove(all.get(which));
                }
            });
            builder.setPositiveButton(R.string.apply, (d, w) -> {
                for (int i = 0; i < books.size(); i++) {
                    final File file = new File(books.get(i).getPath());
                    Tags2.setTags(file, Selection.tagsAfter(perBook.get(i), wereOnAll, ticked));
                }
                Tags2.updateTagsDB();
                TempHolder.listHash++;
                selection.end();
                adapter.notifyDataSetChanged();
            });
        }
        CanvasDialogs.styleBuilt(builder.show());
    }

    /** Favorite on all: adds them all, or takes them all off when every one is a favorite already. */
    private void onFavorite() {
        final List<FileMeta> books = onDevice(ticked());
        if (books.isEmpty()) {
            return;
        }
        final boolean add = Selection.favouriteAddsAll(stars(books));
        final com.foobnix.android.utils.ResultResponse2<FileMeta, FileMetaAdapter> star = DefaultListeners.getOnStarClick(a);
        for (FileMeta m : books) {
            if (isStar(m) != add) {
                // the heart's own toggle: the favorites list, the book's record, the lists' hash
                m.setIsStar(!add);
                star.onResultRecive(m, null);
            }
        }
        selection.end();
        adapter.notifyDataSetChanged();
        Toast.makeText(a, add ? R.string.add_to_favorites : R.string.remove_from_favorites, Toast.LENGTH_SHORT).show();
    }

    /** Deletes the ticked books' files from this device, after one question for all. */
    private void onDelete() {
        final List<FileMeta> books = deletable(ticked());
        if (books.isEmpty()) {
            return;
        }
        final AlertDialog d = new AlertDialog.Builder(a)
                .setMessage(a.getResources().getQuantityString(R.plurals.selection_delete_confirm, books.size(), books.size()))
                .setPositiveButton(R.string.delete, (dialog, w) -> deleteNow(books))
                .setNegativeButton(R.string.cancel, null)
                .show();
        CanvasDialogs.styleBuilt(d);
    }

    private void deleteNow(List<FileMeta> books) {
        int failed = 0;
        final List<String> gone = new ArrayList<>();
        for (FileMeta m : books) {
            final File file = new File(m.getPath());
            if (file.delete()) {
                gone.add(m.getPath());
                try {
                    AppDB.get().delete(m);
                } catch (Exception e) {
                    LOG.e(e);
                }
                adapter.getItemsList().remove(m);
            } else {
                failed++;
                LOG.d("Selection cannot delete", file);
            }
        }
        if (!gone.isEmpty()) {
            TempHolder.listHash++;
            Tags2.updateTagsDB();
        }
        selection.end();
        adapter.notifyDataSetChanged();
        if (host != null) {
            host.refresh();
        }
        if (failed > 0) {
            Toast.makeText(a, a.getResources().getQuantityString(R.plurals.selection_deleted_failed, failed, failed), Toast.LENGTH_LONG).show();
        }
    }

    /** The one ticked book's own sheet (what ⋮ opens): the WebDAV tab's own, BookSheet elsewhere. */
    private void onMore() {
        final String path = selection.single();
        if (path == null) {
            return;
        }
        final FileMeta meta = metaOf(path);
        selection.end();
        final ResultResponse<FileMeta> menu = adapter.getOnMenuClickListener();
        if (host != null && menu != null) {
            menu.onResultRecive(meta);
            return;
        }
        BookSheet.show(a, meta, () -> {
            // a book deleted or removed from the library leaves the list
            if (!WebDavCovers.isItem(path) && !new File(path).exists()) {
                adapter.getItemsList().remove(meta);
            }
            adapter.notifyDataSetChanged();
        });
    }

    // ---- the bar ---------------------------------------------------------------------------------

    private void show() {
        final View content = a.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) {
            return;
        }
        if (bar == null) {
            bar = build(a);
            // once the bar has its place, and again when the insets move it: after the layout pass
            bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(() -> {
                if (shown) {
                    padList();
                }
            }));
        }
        if (bar.getParent() == null) {
            final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            final int side = CanvasLook.dp(12);
            lp.setMargins(side, 0, side, side + bottomInset(content));
            ((FrameLayout) content).addView(bar, lp);
            ViewCompat.setOnApplyWindowInsetsListener(bar, (v, insets) -> {
                final int bottom = side + insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()).bottom;
                final ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
                if (mlp.bottomMargin != bottom) {
                    mlp.bottomMargin = bottom;
                    v.setLayoutParams(mlp);
                }
                return insets;
            });
        }
        shown = true;
        bar.setVisibility(View.VISIBLE);
        bar.setAlpha(0f);
        bar.setTranslationY(CanvasLook.dp(24));
        bar.animate().alpha(1f).translationY(0).setDuration(160).start();
        bar.announceForAccessibility(a.getString(R.string.selection_selected));
    }

    private static int bottomInset(View content) {
        final WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(content);
        if (insets == null) {
            return 0;
        }
        return insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()).bottom;
    }

    private void hide() {
        shown = false;
        unpadList();
        if (bar == null) {
            return;
        }
        final View v = bar;
        v.animate().cancel();
        if (v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    private View build(Context c) {
        final LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(CanvasParts.round(CanvasLook.surface(), CanvasLook.line(), CanvasLook.dp(CanvasLook.RADIUS_LARGE_DP)));
        card.setElevation(CanvasLook.dp(6));
        card.setPadding(CanvasLook.dp(4), CanvasLook.dp(2), CanvasLook.dp(8), CanvasLook.dp(8));
        // taps on the bar stay on it
        card.setClickable(true);

        final LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        final TextView close = new TextView(c);
        close.setText("✕");
        close.setGravity(Gravity.CENTER);
        close.setTextColor(CanvasLook.ink2());
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setContentDescription(c.getString(R.string.selection_end));
        close.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple()), null,
                CanvasParts.round(0xFF000000, 0, CanvasLook.dp(22))));
        close.setOnClickListener(v -> selection.end());
        final int target = CanvasLook.target();
        head.addView(close, new LinearLayout.LayoutParams(target, target));

        count = new TextView(c);
        CanvasParts.text(count, CanvasLook.TEXT_BODY, 600);
        count.setSingleLine();
        count.setEllipsize(TextUtils.TruncateAt.END);
        count.setPadding(CanvasLook.dp(4), 0, CanvasLook.dp(4), 0);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        head.addView(count, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        final HorizontalScrollView scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout actions = new LinearLayout(c);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(CanvasLook.dp(4), 0, 0, 0);
        scroll.addView(actions);
        card.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        download = action(actions, R.string.selection_download, false, v -> onDownload());
        removeDownload = action(actions, R.string.selection_remove_download, false, v -> onRemoveDownload());
        tag = action(actions, R.string.selection_tag, false, v -> onTag());
        favorite = action(actions, R.string.selection_favorite, false, v -> onFavorite());
        delete = action(actions, R.string.selection_delete, true, v -> onDelete());
        more = action(actions, R.string.selection_more, false, v -> onMore());
        return card;
    }

    /** A pill button: ink on the soft surface (Delete in the look's red, as in the book sheet), a press in ink. */
    private static TextView action(LinearLayout row, int label, boolean warn, View.OnClickListener click) {
        final Context c = row.getContext();
        final TextView b = new TextView(c);
        b.setText(label);
        b.setSingleLine();
        b.setGravity(Gravity.CENTER);
        CanvasParts.text(b, CanvasLook.TEXT_TITLE, 600);
        if (warn) {
            b.setTextColor(CanvasLook.danger());
        }
        final int h = CanvasLook.dp(14);
        b.setPadding(h, 0, h, 0);
        b.setMinHeight(CanvasLook.dp(40));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple()),
                CanvasParts.round(CanvasLook.surface2(), 0, CanvasLook.dp(20)),
                CanvasParts.round(0xFF000000, 0, CanvasLook.dp(20))));
        b.setOnClickListener(click);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, CanvasLook.dp(40));
        lp.setMargins(0, 0, CanvasLook.dp(8), 0);
        row.addView(b, lp);
        return b;
    }

    private static int ripple() {
        return (CanvasLook.ink() & 0x00FFFFFF) | 0x1F000000;
    }
}
