package com.foobnix.ui2.fragment;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.util.Pair;
import androidx.recyclerview.widget.RecyclerView;

import com.foobnix.android.utils.LOG;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppProfile;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.library.LibIcons;
import com.foobnix.canvas.library.LibraryTabs;
import com.foobnix.canvas.library.WebDavStateView;
import com.foobnix.canvas.library.WebDavStates;
import com.foobnix.pdf.info.view.MyPopupMenu;
import com.foobnix.pdf.info.view.MyProgressBar;
import com.foobnix.pdf.info.wrapper.PopupHelper;
import com.foobnix.pdf.info.wrapper.UITab;
import com.foobnix.pdf.search.activity.msg.MessageSync;
import com.foobnix.ui2.FileMetaCore;
import com.foobnix.ui2.MainTabs2;
import com.foobnix.ui2.adapter.DefaultListeners;
import com.foobnix.ui2.adapter.FileMetaAdapter;
import com.foobnix.webdav.FolderSync;
import com.foobnix.webdav.WebDav;
import com.foobnix.webdav.WebDavBookMeta;
import com.foobnix.webdav.WebDavClient;
import com.foobnix.webdav.WebDavCoverMaker;
import com.foobnix.webdav.WebDavCovers;
import com.foobnix.webdav.WebDavDialog;
import com.foobnix.webdav.WebDavDownloads;
import com.foobnix.webdav.WebDavListings;
import com.foobnix.webdav.WebDavPicked;
import com.foobnix.webdav.WebDavSort;
import com.foobnix.webdav.WebDavUploadPlan;
import com.foobnix.webdav.WebDavUploadRun;
import com.foobnix.ui2.SortBar;

import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The books on the WebDAV server (its Books folder), shown like the local ones: covers in the
 * Folders tab's grid or list. A book is downloaded into Yggdrasil/Books when first opened; one already
 * on this device is shown and opened as the local book it is. Covers of server-only books come
 * from the server ({@link WebDavCovers}); a book with none gets one made while it is shown
 * ({@link WebDavCoverMaker}).
 */
public class WebDavFragment2 extends UIFragment<FileMeta> {

    public static final Pair<Integer, Integer> PAIR = new Pair<Integer, Integer>(R.string.webdav_tab,
                                                                                 R.drawable.glyphicons_544_cloud);

    private interface Job {
        void run() throws Exception;
    }

    /** WebDAV tab sorts (AppState.webdavSortBy). */
    public static final int SORT_NAME = 0;
    public static final int SORT_DATE = 1;
    public static final int SORT_SIZE = 2;

    /** Covers are made only after the folder has been looked at this long: browsing is not slowed by a book download. */
    private static final long COVERS_AFTER_MS = 1500;
    /** Metadata files fetched at once when a folder is first seen. */
    private static final int META_FETCHES = 4;
    /** A folder listed this recently is not listed again when opened (a subfolder listed ahead, say). */
    private static final long FRESH_MS = 60_000;
    /** The covers folder holds the covers of all folders: listed again at most this often while browsing, and on each sync. */
    private static final long COVERS_FRESH_MS = 5 * 60_000;
    /** Subfolders of the folder shown that are listed ahead of a tap, and how many at once. */
    private static final int PREFETCH_MAX = 30;
    private static final int PREFETCHES = 2;
    /** A folder opened whose items are not there this soon shows empty, not as the folder left. */
    private static final long BLANK_AFTER_MS = 150;

    private FileMetaAdapter adapter;
    private View header;
    private View pathContainer;
    private ImageView onBack;
    private View secondTopPanel;
    private EditText filterLine;
    private TextView countBooks;
    private ImageView cleanFilter, sortBy, onGridList, menu2, downloadAll, uploadHere;
    /** The request code of the Upload button's file picker. */
    private static final int REQUEST_UPLOAD = 4107;
    private static final String STATE_UPLOAD_INTO = "webdavUploadInto";
    /**
     * The server folder shown when Upload was tapped: the picked files go there, wherever the
     * tab is when the picker answers. Kept over a restart of the app behind the picker.
     */
    private String uploadInto;
    /** The upload going on, null when none: the button stops it. */
    private volatile WebDavUploadRun uploadRun;
    /** How many clashing names the Replace / Keep both / Skip dialog lists before "and N more". */
    private static final int CLASHES_SHOWN = 5;
    /** "Date ↓": the bar's short name of the sort; a tap opens the sort menu (DHP 2026-12-05). */
    private TextView sortLabel;
    /** The queue of "Download all" has been shown in the status line: its summary is due when it ends. */
    private boolean queueShown;
    private boolean refreshPending;
    private final WebDavDownloads.Listener downloadListener = path -> ui(() -> {
        if (path != null) {
            openIfWaitedFor(path);
        }
        onDownloads();
    });
    /** Server-only books, by server path: their cover entry (if any) and metadata JSON (if any). */
    private final Map<String, WebDavClient.Entry> coverOfBook = new ConcurrentHashMap<>();
    private final Map<String, String> metaOfBook = new ConcurrentHashMap<>();
    /** Everything listed in the folder; the adapter shows it filtered and sorted. */
    private final List<FileMeta> allItems = new ArrayList<>();
    private TextView pathView;
    private TextView status;
    /** The empty and offline states (idea 14), and the failure of the last listing (null when it went well). */
    private WebDavStateView states;
    private volatile Throwable lastFailure;
    private boolean offline;
    private volatile String folder = WebDav.BOOKS;
    /** The server entry behind each item shown, by the item's path (item path or local path). */
    private final Map<String, WebDavClient.Entry> entries = new ConcurrentHashMap<>();
    /**
     * Books being fetched for a cover tap, by server path: a second tap on the same book does not
     * start it twice, while a tap on another book still works (DHP 2026-12-05: one flag for the
     * whole tab ignored every other tap while one book came down).
     */
    private final java.util.Set<String> opening = ConcurrentHashMap.newKeySet();
    /**
     * Books whose cover was tapped while they were waiting or coming down (from their badge, from
     * "Download all"), by server path, with "open with another app": each opens when it arrives,
     * if the tab is still on screen (DHP 2026-12-05).
     */
    private final Map<String, Pair<WebDavClient.Entry, Boolean>> openWhenHere = new ConcurrentHashMap<>();
    private int mode = -1;
    private final WebDavCoverMaker coverMaker = new WebDavCoverMaker();
    /** The tab is on screen (selected and resumed): covers are made only then. */
    private volatile boolean shown;
    /** Each folder seen, as last listed: shown at once when it is opened again, then refreshed. */
    private final Map<String, List<FileMeta>> listedItems = new HashMap<>();
    /** Where each folder left was scrolled to, so going back returns there. */
    private final Map<String, Parcelable> scrollOf = new HashMap<>();
    /** The folder the list shows now (null before the first one). */
    private String displayedFolder;
    private final Runnable startCovers = this::makeMissingCovers;
    /** The tab's own threads: a listing never waits behind other tabs' loads in the app's shared pool (2 threads). */
    private final ExecutorService lister = Executors.newCachedThreadPool(r -> new Thread(r, "@T WebDAV list"));
    private final ExecutorService ahead = threads(PREFETCHES, "@T WebDAV list ahead");
    /** Folder listings, kept in memory and on disk (see {@link #kept(Context)}). */
    private WebDavListings kept;
    private String keptFor;
    /** Each request's number: an answer older than the one shown is dropped. */
    private final AtomicInteger requests = new AtomicInteger();
    private int shownRequest;
    /** The folders being listed from the server, with how many listings each (the progress bar). */
    private final Map<String, Integer> beingListed = new HashMap<>();
    private final Runnable progressOn = () -> {
        if (MyProgressBar != null && busy()) {
            MyProgressBar.setVisibility(View.VISIBLE);
        }
    };
    private final Runnable blank = () -> {
        if (!folder.equals(displayedFolder)) {
            display(new ArrayList<>());
            setStatus(null);
        }
    };

    /** A folder's items as built from its listing. */
    private static final class Shown {
        final List<FileMeta> items = new ArrayList<>();
        /** Server-only books whose metadata this device has not kept yet: {book, metadata file}. */
        final List<WebDavClient.Entry[]> metaToFetch = new ArrayList<>();
    }

    private static ExecutorService threads(int count, String name) {
        final ThreadPoolExecutor pool = new ThreadPoolExecutor(count, count, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), r -> new Thread(r, name));
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    @Override
    public Pair<Integer, Integer> getNameAndIconRes() {
        return PAIR;
    }

    /** Puts the tab back in the tab bar and restarts the main screen on it, as the tab settings do. */
    public static void showTab(Activity a) {
        UITab.show(UITab.WebDavFragment);
        AppState.get().isWebDavTabShown = true;
        if (a instanceof MainTabs2) {
            restartMainScreen(a, UITab.getCurrentTabIndex(UITab.WebDavFragment));
        }
    }

    /**
     * With WebDAV sync on, puts the tab in the tab bar once in each profile, before the main
     * screen builds its tabs: the tab order is the profile's, so a profile made (or last saved)
     * while the tab was hidden by default had none although the sync was on. Hidden by the reader
     * afterwards, it stays hidden.
     */
    public static void showTabOnce(Context c) {
        try {
            if (WebDav.isEnabled(c) && !AppState.get().isWebDavTabShown) {
                UITab.show(UITab.WebDavFragment);
                AppState.get().isWebDavTabShown = true;
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** WebDAV sync switched on or off: the tab comes or goes with it. */
    public static void onEnabledChanged(Activity a) {
        if (WebDav.isEnabled(a)) {
            showTab(a);
        } else if (a instanceof MainTabs2) {
            restartMainScreen(a, 0);
        }
    }

    private static void restartMainScreen(Activity a, int tab) {
        AppProfile.save(a);
        AppProfile.clear();
        a.finish();
        MainTabs2.startActivity(a, tab);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            uploadInto = savedInstanceState.getString(STATE_UPLOAD_INTO);
        }
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_UPLOAD_INTO, uploadInto);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        final View view = inflater.inflate(R.layout.fragment_webdav, container, false);

        header = view.findViewById(R.id.webdavHeader);
        pathContainer = view.findViewById(R.id.pathContainer);
        onBack = view.findViewById(R.id.onBack);
        downloadAll = view.findViewById(R.id.downloadAll);
        downloadAll.setOnClickListener(v -> downloadAllClicked());
        uploadHere = view.findViewById(R.id.uploadHere);
        uploadHere.setOnClickListener(v -> pickFilesToUpload());
        pathView = view.findViewById(R.id.webdavPath);
        status = view.findViewById(R.id.webdavStatus);
        recyclerView = view.findViewById(R.id.recyclerView);

        MyProgressBar = view.findViewById(R.id.MyProgressBarWebDav);
        MyProgressBar.setVisibility(View.GONE);
        TintUtil.setDrawableTint(MyProgressBar.getIndeterminateDrawable().getCurrent(), TintUtil.color);

        adapter = new FileMetaAdapter();
        bindAdapter(adapter);
        bindAuthorsSeriesAdapter(adapter);
        adapter.setOnItemClickListener(item -> {
            onClick(item);
            return false;
        });
        adapter.setOnItemLongClickListener(item -> {
            // a book starts selecting several (library idea 8); a folder keeps its menu
            if (WebDavCovers.isFolderItem(item.getPath()) || getActivity() == null
                    || !com.foobnix.canvas.library.SelectionBar.start(getActivity(), adapter, item,
                    new com.foobnix.canvas.library.SelectionBar.WebDavHost(entries,
                            fetcher(getActivity().getApplicationContext()), this::populate))) {
                onLongClick(item);
            }
            return true;
        });
        adapter.setOnMenuClickListener(item -> {
            onLongClick(item);
            return true;
        });
        adapter.setOnCloudBadgeClickListener(this::onBadge);
        // favorites are for books on this device; server-only items have no heart
        final com.foobnix.android.utils.ResultResponse2<FileMeta, FileMetaAdapter> star = DefaultListeners.getOnStarClick(getActivity());
        adapter.setOnStarClickListener((item, a) -> !WebDavCovers.isItem(item.getPath()) && star.onResultRecive(item, a));

        secondTopPanel = view.findViewById(R.id.secondTopPanel);
        filterLine = view.findViewById(R.id.filterLine);
        countBooks = view.findViewById(R.id.countBooks);
        cleanFilter = view.findViewById(R.id.cleanFilter);
        sortBy = view.findViewById(R.id.sortBy);
        sortLabel = view.findViewById(R.id.sortLabel);
        onGridList = view.findViewById(R.id.onGridList);
        menu2 = view.findViewById(R.id.menu2);
        // the bar's buttons in the canvas look's outline icons (the Ink theme keeps the glyphicons)
        LibIcons.set(menu2, R.drawable.glyphicons_600_menu);
        LibIcons.set(cleanFilter, R.drawable.glyphicons_599_menu_close);
        LibIcons.set(onBack, R.drawable.glyphicons_223_chevron_left);
        LibIcons.set(downloadAll, R.drawable.glyphicons_302_square_download);
        showUploadButton();
        states = new WebDavStateView(view, () -> WebDavDialog.show(getActivity(), null), () -> {
            setStatus(null);
            request(true);
        });
        // a cover of a book that is only on the server is greyed while the server is out of reach
        recyclerView.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(View child) {
                greyIfCloudOnly(child);
            }

            @Override
            public void onChildViewDetachedFromWindow(View child) {
                child.setAlpha(1f);
            }
        });

        menu2.setOnClickListener(v -> {
            final View drawerButton = v.getRootView().findViewById(R.id.imageMenu1);
            if (drawerButton != null) {
                drawerButton.performClick();
            }
        });
        filterLine.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                showItems();
            }
        });
        cleanFilter.setOnClickListener(v -> filterLine.setText(""));
        sortBy.setOnClickListener(this::sortPopup);
        // as in the Library tab: the button shows which way round, a long press turns it round
        sortBy.setOnLongClickListener(v -> {
            AppState.get().webdavSortAsc = !AppState.get().webdavSortAsc;
            showItems();
            return true;
        });
        if (sortLabel != null) {
            sortLabel.setOnClickListener(this::sortPopup);
            sortLabel.setOnLongClickListener(v -> sortBy.performLongClick());
        }
        onGridList.setOnClickListener(v -> modePopup());

        onBack.setOnClickListener(v -> up());
        status.setOnClickListener(v -> {
            if (!WebDav.isEnabled(getActivity())) {
                WebDavDialog.show(getActivity(), null);
            } else if (lastFailure != null) {
                // a failed listing: the line is the way to try again
                setStatus(null);
                request(true);
            }
        });

        // the folder row sits above the first row and scrolls away with the list; the room for
        // it is kept by the padding UIFragment gives the list (listHeadRoom)
        recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView rv, int dx, int dy) {
                placeHeader();
            }
        });
        recyclerView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeHeader());

        applyMode();
        onTintChanged();
        load(folder);
        return view;
    }

    /** Folders stand in the same columns as the books, on a phone and a tablet alike. */
    @Override
    protected int folderSpan(int num) {
        return 1;
    }

    @Override
    protected int listHeadRoom() {
        return header == null ? 0 : header.getHeight();
    }

    /**
     * Keeps the folder row just above the first row of the list. The list is pulled up under the
     * top bar (UIFragment), so at rest the row stands right below the bar; scrolled, it goes
     * under the bar with the books.
     */
    private void placeHeader() {
        if (header == null || recyclerView == null) {
            return;
        }
        final int height = header.getHeight();
        final int rest = recyclerView.getPaddingTop() - height;
        int y = rest;
        if (adapter != null && adapter.getItemCount() > 0) {
            final RecyclerView.ViewHolder first = recyclerView.findViewHolderForAdapterPosition(0);
            y = first == null ? -height : Math.min(rest, first.itemView.getTop() - height);
        }
        if (header.getTranslationY() != y) {
            header.setTranslationY(y);
        }
    }

    private void applyMode() {
        if (mode != AppState.get().webdavMode) {
            mode = AppState.get().webdavMode;
            onGridList(mode, onGridList, adapter, null);
        }
    }

    private void modePopup() {
        final MyPopupMenu p = new MyPopupMenu(getActivity(), onGridList);
        final int[] names = {R.string.list, R.string.compact, R.string.grid};
        final int[] icons = {R.drawable.my_glyphicons_114_paragraph_justify, R.drawable.my_glyphicons_114_justify_compact,
                R.drawable.glyphicons_157_thumbnails};
        final int[] modes = {AppState.MODE_LIST, AppState.MODE_LIST_COMPACT, AppState.MODE_GRID};
        for (int i = 0; i < names.length; i++) {
            final int chosen = modes[i];
            p.getMenu().add(names[i]).setIcon(icons[i]).setOnMenuItemClickListener((MenuItem item) -> {
                // Picking Grid while on Covers keeps the titles off (DHP 2026-12-05).
                if (chosen != AppState.MODE_GRID || !PopupHelper.isGrid(AppState.get().webdavMode)) {
                    AppState.get().webdavMode = chosen;
                }
                applyMode();
                return false;
            });
        }
        PopupHelper.addTitlesUnderCovers(p, getActivity(), AppState.get().webdavMode, m -> {
            AppState.get().webdavMode = m;
            applyMode();
        });
        p.show();
    }

    private void sortPopup(View anchor) {
        final MyPopupMenu p = new MyPopupMenu(getActivity(), anchor);
        final int[] names = {R.string.by_file_name, R.string.by_date, R.string.by_size};
        final int[] sorts = {SORT_NAME, SORT_DATE, SORT_SIZE};
        for (int i = 0; i < names.length; i++) {
            final int chosen = sorts[i];
            p.getMenu().add(names[i])
                    .setIconSmall(AppState.get().webdavSortBy == chosen ? TintUtil.SORT_CURRENT_ICON : 0)
                    .setOnMenuItemClickListener((MenuItem item) -> {
                        AppState.get().webdavSortBy = chosen;
                        showItems();
                        return false;
                    });
        }
        SortBar.addDirectionRows(p, getActivity(), AppState.get().webdavSortAsc, up -> {
            AppState.get().webdavSortAsc = up;
            showItems();
        });
        // downloaded books above cloud-only ones inside the chosen sort; folders stay first (DHP 2026-12-05)
        p.getMenu().addCheckbox(getString(R.string.sort_on_this_device_first), AppState.get().webdavLocalFirst,
                (buttonView, isChecked) -> {
                    AppState.get().webdavLocalFirst = isChecked;
                    showItems();
                });
        p.show();
    }

    /** The folder's items, filtered by the text in the bar and sorted, folders first. */
    private void showItems() {
        if (adapter == null) {
            return;
        }
        final String filter = filterLine == null ? "" : filterLine.getText().toString().trim().toLowerCase();
        final List<FileMeta> shown = new ArrayList<>();
        int books = 0;
        for (FileMeta item : allItems) {
            if (!filter.isEmpty() && !matches(item, filter)) {
                continue;
            }
            shown.add(item);
            if (!WebDavCovers.isFolderItem(item.getPath())) {
                books++;
            }
        }
        Collections.sort(shown, comparator());
        adapter.getItemsList().clear();
        adapter.getItemsList().addAll(shown);
        adapter.notifyDataSetChanged();

        if (countBooks != null) {
            countBooks.setText(String.valueOf(books));
        }
        if (cleanFilter != null) {
            cleanFilter.setVisibility(filter.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (sortBy != null && getActivity() != null) {
            sortBy.setImageResource(LibIcons.of(AppState.get().webdavSortAsc ? R.drawable.glyphicons_476_sort_attributes
                    : R.drawable.glyphicons_477_sort_attributes_alt));
            final boolean asc = AppState.get().webdavSortAsc;
            final int by = AppState.get().webdavSortBy;
            final int keyRes = by == SORT_DATE ? R.string.by_date : by == SORT_SIZE ? R.string.by_size
                    : R.string.by_file_name;
            final int shortRes = by == SORT_DATE ? R.string.sort_short_date : by == SORT_SIZE
                    ? R.string.sort_short_size : R.string.sort_short_name;
            final String description = getString(R.string.cd_sort_results) + " " + getString(keyRes) + ", "
                    + SortBar.orderName(getActivity(), asc);
            sortBy.setContentDescription(description);
            SortBar.showLabel(sortLabel, getActivity(), shortRes, asc, description);
        }
    }

    /** The filter looks in the file name, the title and the author, as the Library's does. */
    private boolean matches(FileMeta item, String filter) {
        return nameOf(item).toLowerCase().contains(filter)
                || (item.getTitle() != null && item.getTitle().toLowerCase().contains(filter))
                || (item.getAuthor() != null && item.getAuthor().toLowerCase().contains(filter));
    }

    private String nameOf(FileMeta item) {
        final WebDavClient.Entry entry = entries.get(item.getPath());
        return entry != null ? entry.getName() : (item.getPathTxt() != null ? item.getPathTxt() : item.getPath());
    }

    private Comparator<FileMeta> comparator() {
        // the order itself lives in WebDavSort, which has a unit test: folders first, then (with
        // "On this device first") downloaded before cloud-only, then the key, then the name
        final int by = AppState.get().webdavSortBy;
        final boolean asc = AppState.get().webdavSortAsc;
        final boolean localFirst = AppState.get().webdavLocalFirst;
        return (a, b) -> WebDavSort.compare(new SortRow(a), new SortRow(b), by, asc, localFirst);
    }

    /** A row of the list seen by {@link WebDavSort}: its listing entry, and whether it is on the device. */
    private final class SortRow implements WebDavSort.Item {
        private final FileMeta item;
        private final WebDavClient.Entry entry;

        SortRow(FileMeta item) {
            this.item = item;
            this.entry = entries.get(item.getPath());
        }

        @Override
        public boolean isFolder() {
            return WebDavCovers.isFolderItem(item.getPath());
        }

        @Override
        public boolean isLocal() {
            // a downloaded book is a file on the device; a cloud-only one has a webdav: path
            return !WebDavCovers.isItem(item.getPath());
        }

        @Override
        public String name() {
            return nameOf(item);
        }

        @Override
        public boolean hasInfo() {
            return entry != null;
        }

        @Override
        public long date() {
            return entry == null ? 0 : entry.lastModified;
        }

        @Override
        public long size() {
            return entry == null ? 0 : entry.size;
        }
    }

    @Override
    public void populate() {
        request(false);
    }

    /**
     * Shows {@link #folder}: at once from its listing kept, then listed from the server when that
     * is older than {@link #FRESH_MS} (the covers folder: {@link #COVERS_FRESH_MS}), or always with
     * {@code again} (a sync, pull to refresh). Runs on the tab's own threads, never waiting for
     * another listing; an answer for a folder no longer open is only kept.
     */
    private void request(boolean again) {
        final Activity a = getActivity();
        if (a == null) {
            return;
        }
        final Context c = a.getApplicationContext();
        final String path = folder;
        final int id = requests.incrementAndGet();
        lister.execute(() -> list(c, path, id, again));
    }

    /**
     * The tab came into view. Every tab is built when the app starts, so the folder was listed
     * then, perhaps long ago and perhaps empty: it is asked again when what is kept is empty or
     * older than {@link #FRESH_MS}, as {@link #list} decides for a screen built anew. A listing
     * still fresh is left as shown, and so is a folder being listed now (scan 2026-12-07: "No
     * books on the server yet" stayed over a folder that had books until a pull to refresh).
     */
    private void requestWhenOld() {
        final Activity a = getActivity();
        if (a == null || adapter == null) {
            return;
        }
        final Context c = a.getApplicationContext();
        final String path = folder;
        lister.execute(() -> {
            try {
                if (!WebDav.isEnabled(c) || !path.equals(folder)) {
                    return;
                }
                synchronized (beingListed) {
                    if (beingListed.containsKey(path)) {
                        return;
                    }
                }
                final WebDavListings.Listing listed = kept(c).get(path);
                if (listed != null && !listed.askAgain(FRESH_MS, System.currentTimeMillis())) {
                    return;
                }
                list(c, path, requests.incrementAndGet(), false);
            } catch (Exception e) {
                LOG.e(e);
            }
        });
    }

    private void list(Context c, String path, int id, boolean again) {
        if (!WebDav.isEnabled(c)) {
            answer(path, id, new Shown(), c.getString(R.string.webdav_tab_off), true);
            return;
        }
        final WebDavListings kept = kept(c);
        WebDavListings.Listing listed = kept.get(path);
        WebDavListings.Listing covers = kept.get(WebDavCovers.COVERS);
        final long now = System.currentTimeMillis();
        final boolean folderAgain = again || listed == null || listed.askAgain(FRESH_MS, now);
        final boolean coversAgain = again || covers == null || covers.olderThan(COVERS_FRESH_MS, now);
        final boolean known = listed != null && covers != null;
        if (known) {
            answer(path, id, build(c, listed, covers), null, !folderAgain && !coversAgain);
        }
        if (!folderAgain && !coversAgain) {
            return;
        }
        listingStep(path, 1);
        try {
            // one client for the tab: its connections and login stay open between folders
            final WebDavClient client = WebDavCovers.sharedClient(c);
            // the covers folder (one for all folders) is listed beside the folder, not after it
            FutureTask<List<WebDavClient.Entry>> coversListing = null;
            if (coversAgain) {
                coversListing = new FutureTask<>(() -> listOrEmpty(client, WebDavCovers.COVERS));
                lister.execute(coversListing);
            }
            if (folderAgain) {
                listed = kept.put(path, listOrEmpty(client, path), now);
            }
            if (coversListing != null) {
                try {
                    covers = kept.put(WebDavCovers.COVERS, coversListing.get(), now);
                } catch (ExecutionException e) {
                    throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
                }
            }
            lastFailure = null;
            answer(path, id, build(c, listed, covers), null, true);
        } catch (Exception e) {
            LOG.e(e);
            lastFailure = e;
            // what the listing kept showed stays
            answer(path, id, known ? null : new Shown(), c.getString(R.string.fail) + ": " + e.getMessage(), true);
        } finally {
            listingStep(path, -1);
        }
    }

    /** The items of a folder listing, each book as this device has it, with its cover and metadata. */
    private Shown build(Context c, WebDavListings.Listing listed, WebDavListings.Listing coversListed) {
        final Shown shown = new Shown();
        final FolderSync books = WebDav.books(c, WebDavCovers.sharedClient(c));
        final Map<String, WebDavClient.Entry> covers = new HashMap<>();
        for (WebDavClient.Entry cover : coversListed.entries) {
            covers.put(cover.getName(), cover);
        }
        // folders first, then by name
        final List<WebDavClient.Entry> sorted = new ArrayList<>(listed.entries);
        Collections.sort(sorted, (x, y) -> x.directory != y.directory
                ? (x.directory ? -1 : 1)
                : x.getName().compareToIgnoreCase(y.getName()));

        for (WebDavClient.Entry entry : sorted) {
            if (entry.getName().startsWith(".")) {
                continue;
            }
            final FileMeta item;
            if (entry.directory) {
                item = new FileMeta(WebDavCovers.folderItem(entry.path));
                item.setCusType(FileMetaAdapter.DISPLAY_TYPE_DIRECTORY);
                item.setTitle(entry.getName());
                item.setPathTxt(entry.getName());
            } else {
                final File local = books.localFileOf(entry);
                if (local != null && local.isFile()) {
                    // a book on this device: the local book, with its cover, progress and heart
                    item = FileMetaCore.createMetaIfNeed(local.getPath(), false);
                } else {
                    final WebDavClient.Entry cover = covers.get(WebDavCovers.coverNameOf(entry.getName()));
                    final WebDavClient.Entry metaEntry = covers.get(WebDavBookMeta.metaNameOf(entry.getName()));
                    // only what this device keeps: the rest is fetched once the folder shows
                    final String meta = metaEntry == null ? null : WebDavCovers.cachedMetaJson(c, metaEntry);
                    if (metaEntry != null && meta == null) {
                        shown.metaToFetch.add(new WebDavClient.Entry[]{entry, metaEntry});
                    }
                    // what each book has is read afresh: a file replaced on the server needs both again
                    if (cover != null) {
                        coverOfBook.put(entry.path, cover);
                    } else {
                        coverOfBook.remove(entry.path);
                    }
                    if (meta != null) {
                        metaOfBook.put(entry.path, meta);
                    } else {
                        metaOfBook.remove(entry.path);
                    }
                    item = remoteBook(entry, cover, meta);
                }
            }
            entries.put(item.getPath(), entry);
            shown.items.add(item);
        }
        return shown;
    }

    private static List<WebDavClient.Entry> listOrEmpty(WebDavClient client, String path) throws Exception {
        try {
            return client.list(path);
        } catch (WebDavClient.WebDavException e) {
            if (e.code != 404) {
                throw e;
            }
            return new ArrayList<>();
        }
    }

    /** A server-only book as an item: file details, then its shared metadata when there is some. */
    private static FileMeta remoteBook(WebDavClient.Entry entry, WebDavClient.Entry cover, String meta) {
        final FileMeta item = new FileMeta(WebDavCovers.bookItem(entry.path, cover));
        item.setCusType(FileMetaAdapter.DISPLAY_TYPE_FILE);
        item.setTitle(entry.getName());
        item.setPathTxt(entry.getName());
        item.setExt(ExtUtils.getFileExtension(entry.getName()));
        item.setSize(entry.size);
        item.setSizeTxt(ExtUtils.readableFileSize(entry.size));
        if (entry.lastModified > 0) {
            item.setDate(entry.lastModified);
            item.setDateTxt(ExtUtils.getDateFormat(entry.lastModified));
        }
        if (meta != null) {
            WebDavBookMeta.apply(meta, item);
        }
        return item;
    }

    /**
     * Shows an answer for the folder open, unless a newer one is shown: {@code shown} null keeps
     * what is shown (the listing kept, when the server failed); {@code last} when no newer listing
     * of the folder is coming from this request.
     */
    private void answer(String path, int id, Shown shown, String error, boolean last) {
        ui(() -> {
            if (adapter == null || !path.equals(folder) || id < shownRequest) {
                return;
            }
            shownRequest = id;
            if (shown != null) {
                if (error == null) {
                    listedItems.put(path, new ArrayList<>(shown.items));
                }
                display(shown.items);
            }
            if (error != null) {
                showFailure(error);
                return;
            }
            // the kept listing shown ahead of the server's answer does not say the server is back:
            // the Offline chip and the greyed covers stay until the answer itself comes
            if (last || !offline) {
                showOffline(false);
                if (states != null) {
                    states.hide();
                }
            }
            if (last) {
                fetchMissingMeta(shown.metaToFetch);
                prefetch();
            }
            // "nothing here" is the server's answer, never the kept listing shown ahead of it
            setStatus(shown.items.isEmpty() && last
                    ? getString(WebDav.BOOKS.equals(path) ? R.string.webdav_empty : R.string.webdav_folder_empty)
                    : null);
        });
    }

    /**
     * A listing failed or sync is off (idea 14): never a blank list. Not set up shows the centred
     * explanation with "Set up WebDAV"; offline keeps the last listing with an Offline chip and a
     * Retry (the cloud-only covers greyed); with nothing kept the empty state offers Retry.
     */
    private void showFailure(String error) {
        final Activity a = getActivity();
        final Throwable failure = lastFailure != null ? lastFailure : new java.io.IOException(error);
        final WebDavStates.State state = WebDavStates.of(a != null && WebDav.isEnabled(a), failure);
        final int items = allItems.size();
        showOffline(state == WebDavStates.State.OFFLINE);
        if (states == null || a == null) {
            setStatus(error);
            return;
        }
        states.show(a, state, items, error);
        // the status line keeps the words only for a failure with a listing on screen
        setStatus(state == WebDavStates.State.SERVER_ERROR && items > 0 ? error : null);
    }

    /** Greys the covers of books that are only on the server while it cannot be reached. */
    private void showOffline(boolean on) {
        offline = on;
        if (recyclerView != null) {
            for (int i = 0; i < recyclerView.getChildCount(); i++) {
                greyIfCloudOnly(recyclerView.getChildAt(i));
            }
        }
    }

    private void greyIfCloudOnly(View child) {
        final int position = recyclerView == null || adapter == null ? RecyclerView.NO_POSITION
                : recyclerView.getChildAdapterPosition(child);
        boolean cloudOnly = false;
        if (offline && position >= 0 && position < adapter.getItemsList().size()) {
            final String path = adapter.getItemsList().get(position).getPath();
            cloudOnly = WebDavCovers.isItem(path) && !WebDavCovers.isFolderItem(path);
        }
        child.setAlpha(cloudOnly ? 0.45f : 1f);
    }

    /**
     * Lists the subfolders of the folder shown ahead of a tap, a few at a time, so the one opened
     * next shows at once; stops when another folder is opened or the tab is left.
     */
    private void prefetch() {
        final Activity a = getActivity();
        if (a == null || !shown) {
            return;
        }
        final Context c = a.getApplicationContext();
        final WebDavListings kept = kept(c);
        final String forFolder = folder;
        final List<String> subfolders = new ArrayList<>();
        for (FileMeta item : allItems) {
            if (WebDavCovers.isFolderItem(item.getPath()) && subfolders.size() < PREFETCH_MAX) {
                subfolders.add(WebDavCovers.serverPathOf(item.getPath()));
            }
        }
        for (String sub : subfolders) {
            ahead.execute(() -> {
                if (!shown || !forFolder.equals(folder)) {
                    return;
                }
                final WebDavListings.Listing known = kept.get(sub);
                final long now = System.currentTimeMillis();
                if (known != null && !known.olderThan(FRESH_MS, now)) {
                    return;
                }
                try {
                    kept.put(sub, listOrEmpty(WebDavCovers.sharedClient(c), sub), now);
                } catch (Exception e) {
                    LOG.d("WebDAV list ahead", sub, e.getMessage());
                }
            });
        }
    }

    /** The listings kept for the server and user set now: another server's never show. */
    private synchronized WebDavListings kept(Context c) {
        final String account = WebDav.getUrl(c) + "|" + WebDav.getUser(c);
        if (kept == null || !account.equals(keptFor)) {
            kept = new WebDavListings(new File(c.getCacheDir(), "webdav-listings"), account);
            keptFor = account;
        }
        return kept;
    }

    /** Counts the server listings of each folder going on, for the progress bar. */
    private void listingStep(String path, int step) {
        synchronized (beingListed) {
            final Integer before = beingListed.get(path);
            final int now = (before == null ? 0 : before) + step;
            if (now > 0) {
                beingListed.put(path, now);
            } else {
                beingListed.remove(path);
            }
        }
        ui(this::showProgress);
    }

    private boolean busy() {
        synchronized (beingListed) {
            return !opening.isEmpty() || beingListed.containsKey(folder);
        }
    }

    /**
     * The progress bar shows while the folder open is listed from the server or a book downloads,
     * after a moment: an answer that comes at once never flashes it.
     */
    private void showProgress() {
        if (recyclerView == null || MyProgressBar == null) {
            return;
        }
        recyclerView.removeCallbacks(progressOn);
        if (busy()) {
            recyclerView.postDelayed(progressOn, 100);
        } else {
            MyProgressBar.setVisibility(View.GONE);
        }
    }

    /** Shows the items of {@link #folder}, scrolled where it was left (at the top when new). */
    private void display(List<FileMeta> items) {
        recyclerView.removeCallbacks(blank);
        final RecyclerView.LayoutManager layout = recyclerView == null ? null : recyclerView.getLayoutManager();
        final boolean other = !folder.equals(displayedFolder);
        if (other && displayedFolder != null && layout != null) {
            scrollOf.put(displayedFolder, layout.onSaveInstanceState());
        }
        allItems.clear();
        allItems.addAll(items);
        showItems();
        showFolder();
        if (other && layout != null) {
            final Parcelable scroll = scrollOf.get(folder);
            if (scroll != null) {
                layout.onRestoreInstanceState(scroll);
            } else {
                recyclerView.scrollToPosition(0);
            }
        }
        displayedFolder = folder;
        recyclerView.post(this::placeHeader);
    }

    /**
     * Fetches the metadata files of the listing that this device has not kept, a few at a time,
     * each book updated as its file comes; covers are started after them.
     */
    private void fetchMissingMeta(List<WebDavClient.Entry[]> todo) {
        final Activity a = getActivity();
        if (todo.isEmpty() || a == null) {
            scheduleCovers();
            return;
        }
        final Context c = a.getApplicationContext();
        final String forFolder = folder;
        final ExecutorService pool = Executors.newFixedThreadPool(META_FETCHES);
        for (WebDavClient.Entry[] pair : todo) {
            pool.execute(() -> {
                if (!forFolder.equals(folder)) {
                    return;
                }
                final String json = WebDavCovers.metaJson(c, pair[1]);
                if (json != null) {
                    ui(() -> {
                        if (forFolder.equals(folder)) {
                            onMade(pair[0], null, json);
                        }
                    });
                }
            });
        }
        pool.shutdown();
        new Thread(() -> {
            try {
                pool.awaitTermination(2, TimeUnit.MINUTES);
            } catch (InterruptedException e) {
                LOG.d("WebDAV metadata", e.getMessage());
            }
            ui(() -> {
                if (forFolder.equals(folder)) {
                    scheduleCovers();
                }
            });
        }, "@T WebDAV metadata").start();
    }

    /** Covers are made once the folder has stayed on screen a moment, not while browsing through it. */
    private void scheduleCovers() {
        if (recyclerView == null) {
            return;
        }
        recyclerView.removeCallbacks(startCovers);
        recyclerView.postDelayed(startCovers, COVERS_AFTER_MS);
    }

    /** Starts making the covers and metadata the books shown lack (replacing a run for another folder). */
    private void makeMissingCovers() {
        final Activity a = getActivity();
        if (a == null || adapter == null || !shown || !WebDav.isEnabled(a)) {
            coverMaker.stop();
            return;
        }
        final List<WebDavCoverMaker.Need> todo = new ArrayList<>();
        for (FileMeta item : adapter.getItemsList()) {
            if (!WebDavCovers.isItem(item.getPath()) || WebDavCovers.isFolderItem(item.getPath())) {
                continue;
            }
            final WebDavClient.Entry entry = entries.get(item.getPath());
            if (entry == null) {
                continue;
            }
            final boolean cover = !WebDavCovers.hasCover(item.getPath());
            final boolean meta = !metaOfBook.containsKey(entry.path);
            if (cover || meta) {
                todo.add(new WebDavCoverMaker.Need(entry, cover, meta));
            }
        }
        if (todo.isEmpty()) {
            coverMaker.stop();
            return;
        }
        final String madeFor = folder;
        final Context c = a.getApplicationContext();
        coverMaker.start(a, todo, () -> shown && madeFor.equals(folder), (book, cover, metaEntry, meta) -> {
            for (WebDavClient.Entry made : new WebDavClient.Entry[]{cover, metaEntry}) {
                if (made != null) {
                    kept(c).replace(WebDavCovers.COVERS, made.path, made);
                }
            }
            ui(() -> onMade(book, cover, meta));
        });
    }

    /**
     * A cover and/or metadata was made: the book's item is rebuilt with them (a new cover tag, so
     * Glide fetches the cover).
     */
    private void onMade(WebDavClient.Entry book, WebDavClient.Entry madeCover, String madeMeta) {
        if (madeCover != null) {
            coverOfBook.put(book.path, madeCover);
        }
        if (madeMeta != null) {
            metaOfBook.put(book.path, madeMeta);
        }
        final FileMeta item = remoteBook(book, coverOfBook.get(book.path), metaOfBook.get(book.path));
        entries.put(item.getPath(), book);
        final List<FileMeta> items = adapter.getItemsList();
        for (int i = 0; i < items.size(); i++) {
            if (isItemOf(items.get(i), book)) {
                items.set(i, item);
                adapter.notifyItemChanged(i);
            }
        }
        for (int i = 0; i < allItems.size(); i++) {
            if (isItemOf(allItems.get(i), book)) {
                allItems.set(i, item);
            }
        }
        listedItems.put(folder, new ArrayList<>(allItems));
    }

    private static boolean isItemOf(FileMeta item, WebDavClient.Entry book) {
        final String path = item.getPath();
        return WebDavCovers.isItem(path) && !WebDavCovers.isFolderItem(path) && book.path.equals(WebDavCovers.serverPathOf(path));
    }

    @Override
    public void onTabShown(boolean selected) {
        setShown(selected && isResumed());
    }

    @Override
    public void onResume() {
        super.onResume();
        WebDavDownloads.get().removeListener(downloadListener);
        WebDavDownloads.get().addListener(downloadListener);
        // a book tapped while it came down that arrived (or stopped) while the tab was away does not open now
        for (String path : new ArrayList<>(openWhenHere.keySet())) {
            if (WebDavDownloads.get().stateOf(path) == WebDavDownloads.NONE) {
                openWhenHere.remove(path);
            }
        }
        onDownloads();
        setShown(getActivity() instanceof MainTabs2 && ((MainTabs2) getActivity()).isCurrentTab(this));
    }

    @Override
    public void onPause() {
        super.onPause();
        // the queue goes on without the tab; only this screen stops listening
        WebDavDownloads.get().removeListener(downloadListener);
        setShown(false);
    }

    private void setShown(boolean now) {
        final boolean was = shown;
        shown = now;
        if (now && !was) {
            requestWhenOld();
            makeMissingCovers();
            prefetch();
        } else if (!now) {
            coverMaker.stop();
        }
    }

    private void setStatus(String text) {
        if (status == null) {
            return;
        }
        status.setText(text);
        status.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    private void showFolder() {
        if (pathView == null) {
            return;
        }
        pathView.setText(folder.replace("/", " / "));
        onBack.setVisibility(WebDav.BOOKS.equals(folder) ? View.INVISIBLE : View.VISIBLE);
    }

    private void load(String path) {
        folder = path;
        coverMaker.stop();
        if (recyclerView != null) {
            recyclerView.removeCallbacks(startCovers);
            recyclerView.removeCallbacks(blank);
        }
        final List<FileMeta> known = listedItems.get(path);
        if (states != null) {
            // another folder: the last one's empty or offline state does not stay over it
            states.hide();
        }
        if (known != null) {
            display(known);
            setStatus(null);
        } else {
            showFolder();
            // the folder left stays a moment only: a tap must show, even with the folder row scrolled away
            if (recyclerView != null) {
                recyclerView.postDelayed(blank, BLANK_AFTER_MS);
            }
        }
        showProgress();
        populate();
    }

    private void up() {
        if (!WebDav.BOOKS.equals(folder)) {
            load(WebDavClient.parentOf(folder));
        }
    }

    @Override
    public boolean isBackPressed() {
        if (WebDav.BOOKS.equals(folder)) {
            return false;
        }
        up();
        return true;
    }

    private void onClick(FileMeta item) {
        if (WebDavCovers.isFolderItem(item.getPath())) {
            load(WebDavCovers.serverPathOf(item.getPath()));
            return;
        }
        final WebDavClient.Entry entry = entries.get(item.getPath());
        if (entry == null) {
            if (new File(item.getPath()).isFile()) {
                ExtUtils.showDocumentWithoutDialog(getActivity(), new File(item.getPath()), null);
            }
            return;
        }
        openBook(entry, false);
    }

    private void onLongClick(final FileMeta item) {
        final WebDavClient.Entry entry = entries.get(item.getPath());
        if (entry == null || getActivity() == null) {
            return;
        }
        final Activity a = getActivity();
        if (entry.directory) {
            onFolderLongClick(a, entry);
            return;
        }
        final File local = WebDav.books(a, WebDavCovers.sharedClient(a)).localFileOf(entry);
        final boolean onDevice = local != null && local.isFile();
        if (CanvasLook.isOn()) {
            // library idea 7: the same book sheet as the other tabs, with the WebDAV actions added
            final com.foobnix.canvas.library.BookSheet.Extras extras = new com.foobnix.canvas.library.BookSheet.Extras();
            extras.name = entry.getName();
            extras.open = () -> openBook(entry, false);
            extras.openWith = () -> openBook(entry, true);
            extras.removeDownload = onDevice ? () -> removeDownload(entry, local) : null;
            extras.deleteFromServer = () -> confirmDelete(entry);
            com.foobnix.canvas.library.BookSheet.show(a, item, () -> {
                if (adapter != null) {
                    adapter.notifyDataSetChanged();
                }
            }, null, extras);
            return;
        }
        final List<String> actions = new ArrayList<>();
        actions.add(a.getString(R.string.webdav_open));
        actions.add(a.getString(R.string.open_with));
        if (onDevice) {
            actions.add(a.getString(R.string.webdav_remove_local));
        }
        // the reader's own marks of the downloaded copy (not the AI's, not those inside a PDF)
        if (onDevice) {
            actions.add(a.getString(R.string.erase_marks_row));
        }
        actions.add(a.getString(R.string.webdav_delete_server));

        new AlertDialog.Builder(a)
                .setTitle(entry.getName())
                .setItems(actions.toArray(new String[0]), (d, which) -> {
                    final String action = actions.get(which);
                    if (action.equals(a.getString(R.string.webdav_open))) {
                        openBook(entry, false);
                    } else if (action.equals(a.getString(R.string.open_with))) {
                        openBook(entry, true);
                    } else if (action.equals(a.getString(R.string.webdav_remove_local))) {
                        removeDownload(entry, local);
                    } else if (action.equals(a.getString(R.string.erase_marks_row))) {
                        com.foobnix.annotation.EraseMarks.ask(a, local.getPath());
                    } else {
                        confirmDelete(entry);
                    }
                })
                .show();
    }

    /**
     * Remove download (library idea 11): only the downloaded copy, the next sync keeps the server
     * file (on demand). It goes from the list at once but is only hidden (UndoName) until the Undo
     * bar is gone; Undo gives it its name back, the end of the bar deletes it.
     */
    private void removeDownload(final WebDavClient.Entry entry, final File local) {
        final Activity a = getActivity();
        if (a == null || local == null || !local.isFile()) {
            return;
        }
        final File folder = local.getParentFile();
        final File hidden = new File(folder, com.foobnix.canvas.library.UndoName.hide(local.getName(), System.currentTimeMillis()));
        if (!local.renameTo(hidden)) {
            LOG.d("WebDAV cannot hide", local);
            android.widget.Toast.makeText(a, R.string.can_t_delete_file, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        // copies left hidden by an app closed during an earlier bar
        com.foobnix.canvas.library.UndoName.sweep(folder, System.currentTimeMillis());
        // a book fetched a moment ago offers its download badge again at once
        WebDavDownloads.get().forget(entry.path);
        populate();
        com.foobnix.canvas.library.UndoBar.show(a, getString(R.string.undo_download_removed), () -> {
            // downloaded again meanwhile: that copy stays, the hidden one goes
            if (local.exists() || !hidden.renameTo(local)) {
                if (!hidden.delete()) {
                    LOG.d("WebDAV cannot delete", hidden);
                }
            }
            ui(this::populate);
        }, () -> {
            if (hidden.exists() && !hidden.delete()) {
                LOG.d("WebDAV cannot delete", hidden);
            }
        });
    }

    /** A folder's long press (DHP 2026-12-02): open it, or download every book in it that is not here yet. */
    private void onFolderLongClick(final Activity a, final WebDavClient.Entry entry) {
        final List<String> actions = new ArrayList<>();
        actions.add(a.getString(R.string.webdav_open));
        actions.add(a.getString(R.string.webdav_download_all));
        final int left = WebDavDownloads.get().queuePending();
        if (left > 0) {
            actions.add(getString(R.string.webdav_download_stop_row, left));
        }
        new AlertDialog.Builder(a)
                .setTitle(entry.getName())
                .setItems(actions.toArray(new String[0]), (d, which) -> {
                    if (which == 0) {
                        load(entry.path);
                    } else if (which == 1) {
                        downloadAllIn(entry.path);
                    } else {
                        WebDavDownloads.get().cancelAll();
                    }
                })
                .show();
    }

    private void confirmDelete(final WebDavClient.Entry entry) {
        new AlertDialog.Builder(getActivity())
                .setMessage(getString(R.string.webdav_delete_confirm, entry.getName()))
                .setPositiveButton(R.string.delete, (d, w) -> background(() -> {
                    final Context c = getActivity().getApplicationContext();
                    final WebDavClient client = WebDavCovers.sharedClient(c);
                    client.delete(entry.path);
                    kept(c).replace(WebDavClient.parentOf(entry.path), entry.path, null);
                    // the cover and metadata go at the next sync: a book of the same name elsewhere may share them
                    final File local = WebDav.books(c, client).localFileOf(entry);
                    if (local != null && local.isFile() && !local.delete()) {
                        LOG.d("WebDAV cannot delete", local);
                    }
                    ui(this::populate);
                }))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /**
     * Opens the local copy, downloading it first when this device has none yet.
     *
     * @param otherApp in an app the reader picks (Android's "Open with") instead of Yggdrasil
     */
    private void openBook(final WebDavClient.Entry entry, final boolean otherApp) {
        final Activity a = getActivity();
        if (a == null) {
            return;
        }
        final FolderSync books = WebDav.books(a, WebDavCovers.sharedClient(a));
        final File local = books.localFileOf(entry);
        if (local != null && local.isFile()) {
            show(a, local, otherApp);
            return;
        }
        if (opening.contains(entry.path)) {
            // this book's tap is being answered already; other books' taps are not held up
            return;
        }
        final WebDavDownloads downloads = WebDavDownloads.get();
        if (downloads.stateOf(entry.path) != WebDavDownloads.NONE) {
            // coming down already (its badge, Download all): it opens when it arrives instead of
            // being fetched twice, and one still waiting goes first (DHP 2026-12-05)
            openWhenHere.put(entry.path, new Pair<>(entry, otherApp));
            downloads.hurry(entry.path);
            setStatus(getString(R.string.webdav_badge_open_when_here, entry.getName()));
            return;
        }
        opening.add(entry.path);
        setStatus(getString(R.string.download) + ": " + entry.getName() + " …");
        showProgress();
        final Context c = a.getApplicationContext();
        background(() -> {
            try {
                // the same fetch and the same progress as the queue's, so the cover shows it
                if (downloads.fetchNow(entry, fetcher(c))) {
                    final File downloaded = books.localFileOf(entry);
                    ui(() -> {
                        setStatus(null);
                        populate();
                        show(getActivity(), downloaded, otherApp);
                    });
                } else if (downloads.stateOf(entry.path) != WebDavDownloads.NONE) {
                    // the queue took it up just before: it opens when it arrives
                    openWhenHere.put(entry.path, new Pair<>(entry, otherApp));
                    ui(() -> openIfWaitedFor(entry.path));
                } else {
                    // cancelled from its badge: nothing opens, and there is nothing to report
                    ui(() -> {
                        setStatus(null);
                        if (downloads.arrivedAgo(entry.path) >= 0) {
                            // cancelled on its last chunk: the file is here all the same, so the
                            // list must show the local book, not a cloud item without a badge
                            populate();
                        }
                    });
                }
            } finally {
                opening.remove(entry.path);
                ui(this::showProgress);
            }
        });
    }

    /**
     * A book tapped while it was coming down has arrived or stopped: it opens now if it arrived
     * and the tab is still on screen; otherwise the wish is dropped (the book stays downloaded).
     */
    private void openIfWaitedFor(String serverPath) {
        final WebDavDownloads downloads = WebDavDownloads.get();
        if (!openWhenHere.containsKey(serverPath) || downloads.stateOf(serverPath) != WebDavDownloads.NONE) {
            return;
        }
        final Pair<WebDavClient.Entry, Boolean> waiting = openWhenHere.remove(serverPath);
        final Activity a = getActivity();
        if (waiting == null || a == null) {
            return;
        }
        setStatus(null);
        if (downloads.arrivedAgo(serverPath) < 0) {
            // cancelled, or failed (its badge's outcome or the run's summary says so)
            return;
        }
        populate();
        if (!shown) {
            return;
        }
        final File local = WebDav.books(a, WebDavCovers.sharedClient(a)).localFileOf(waiting.first);
        if (local != null && local.isFile()) {
            show(a, local, Boolean.TRUE.equals(waiting.second));
        }
    }

    /**
     * The download badge on a cloud-only cover (DHP 2026-12-05): ↓ fetches the book without
     * opening it, a tap on a book waiting or coming down cancels it (and a tap on its cover meant
     * to open it is forgotten with it).
     */
    private void onBadge(String serverPath) {
        final Activity a = getActivity();
        if (a == null || serverPath == null) {
            return;
        }
        final WebDavDownloads downloads = WebDavDownloads.get();
        if (downloads.stateOf(serverPath) != WebDavDownloads.NONE) {
            if (openWhenHere.remove(serverPath) != null) {
                // its "opens when it is downloaded" line would stay for a book that no longer comes
                setStatus(null);
            }
            downloads.cancel(serverPath);
            return;
        }
        final WebDavClient.Entry entry = entryOf(serverPath);
        if (entry == null) {
            LOG.d("WebDAV badge: not in the listing", serverPath);
            return;
        }
        // not part of "Download all": the cover shows its progress, the status line only a failure
        downloads.download(entry, fetcher(a.getApplicationContext()), (book, arrived, error) -> ui(() -> {
            if (arrived) {
                // the dimmed cover becomes the local book (its tick shows a moment first)
                populate();
            } else if (error != null) {
                setStatus(getString(R.string.webdav_badge_failed, book.getName(), error));
            }
        }));
    }

    /** The listed book at a server path, null when the folder shown does not hold it. */
    private WebDavClient.Entry entryOf(String serverPath) {
        for (WebDavClient.Entry e : entries.values()) {
            if (!e.directory && serverPath.equals(e.path)) {
                return e;
            }
        }
        return null;
    }

    /** Fetches a server book into the books folder and makes its library entry; holds the application context only. */
    private static WebDavDownloads.Fetcher fetcher(final Context app) {
        return new WebDavDownloads.Fetcher() {
            @Override
            public void fetch(WebDavClient.Entry entry, WebDavClient.Progress progress, WebDavClient.Cancel cancel) throws java.io.IOException {
                final FolderSync books = WebDav.books(app, WebDavCovers.sharedClient(app));
                // cancelled: an IOException and no file left (WebDavClient.download deletes its .part)
                final File downloaded = books.downloadOnDemand(entry, cancel, progress);
                FileMetaCore.createMetaIfNeed(downloaded.getPath(), true);
            }

            /** The path of the book's local item in the tab (build: createMetaIfNeed(local.getPath())), for its arrival tick. */
            @Override
            public String localPathOf(WebDavClient.Entry entry) {
                try {
                    final File local = WebDav.books(app, WebDavCovers.sharedClient(app)).localFileOf(entry);
                    return local == null ? null : local.getPath();
                } catch (RuntimeException e) {
                    LOG.e(e, "WebDAV local path of", entry.path);
                    return null;
                }
            }
        };
    }

    // ---- Download all --------------------------------------------------------------------------

    /** The queue's state on this screen: the button, the status line, and the list as books arrive. */
    private void onDownloads() {
        if (downloadAll == null) {
            return;
        }
        final WebDavDownloads queue = WebDavDownloads.get();
        final int left = queue.queuePending();
        // "Download all" is on a folder's long press; the button only stops a running download
        downloadAll.setVisibility(left > 0 ? View.VISIBLE : View.GONE);
        downloadAll.setImageResource(LibIcons.of(left > 0 ? R.drawable.glyphicons_599_menu_close : R.drawable.glyphicons_302_square_download));
        downloadAll.setContentDescription(getString(left > 0 ? R.string.webdav_download_stop : R.string.webdav_download_all));
        if (left > 0) {
            queueShown = true;
            final String active = queue.activeQueuedPath();
            final int total = queue.totalInRun();
            final int number = Math.min(total, queue.doneInRun() + queue.failedInRun() + 1);
            setStatus(getString(R.string.webdav_download_progress, number, total,
                    active == null ? "" : active.substring(active.lastIndexOf('/') + 1)));
            // books that arrived lose their dimming: the list is read again now and then
            if (!refreshPending && recyclerView != null) {
                refreshPending = true;
                recyclerView.postDelayed(() -> {
                    refreshPending = false;
                    populate();
                }, 4000);
            }
        } else if (queueShown) {
            queueShown = false;
            final int done = queue.doneInRun();
            final int failed = queue.failedInRun();
            setStatus(failed > 0
                    ? getString(R.string.webdav_download_finished_failed, done, failed, queue.lastError() == null ? "" : queue.lastError())
                    : getString(queue.totalInRun() > done ? R.string.webdav_download_stopped : R.string.webdav_download_finished, done));
            populate();
        }
    }

    /** The button, shown only while books are coming down: it stops them. */
    private void downloadAllClicked() {
        final Activity a = getActivity();
        if (a == null) {
            return;
        }
        final WebDavDownloads queue = WebDavDownloads.get();
        if (queue.queuePending() > 0) {
            new AlertDialog.Builder(a)
                    .setMessage(getString(R.string.webdav_download_stop_confirm, queue.queuePending()))
                    .setPositiveButton(R.string.webdav_download_stop, (d, w) -> queue.cancelAll())
                    .setNegativeButton(R.string.webdav_download_keep, null)
                    .show();
        }
    }

    /** Asks to download the books of the server folder {@code path} that are not on this device. */
    private void downloadAllIn(final String path) {
        final Activity a = getActivity();
        if (a == null) {
            return;
        }
        final Context c = a.getApplicationContext();
        setStatus(getString(R.string.webdav_download_listing_folder));
        background(() -> {
            final WebDavClient client = WebDavCovers.sharedClient(c);
            final FolderSync books = WebDav.books(c, client);
            final WebDavListings.Listing listed = kept(c).get(path);
            // a folder never opened on this device is listed now
            final List<WebDavClient.Entry> entriesHere = listed != null ? listed.entries : client.list(path);
            ui(() -> setStatus(null));
            boolean sub = false;
            for (WebDavClient.Entry e : entriesHere) {
                sub |= e.directory && !e.getName().startsWith(".");
            }
            final List<WebDavClient.Entry> todo = notOnDevice(books, entriesHere);
            final boolean hasSub = sub;
            ui(() -> askDownloadAll(path, todo, hasSub, false));
        });
    }

    /** The books among {@code entries} this device does not have (folders and hidden files left out). */
    private static List<WebDavClient.Entry> notOnDevice(FolderSync books, List<WebDavClient.Entry> entries) {
        final List<WebDavClient.Entry> todo = new ArrayList<>();
        for (WebDavClient.Entry e : entries) {
            if (e.directory || e.getName().startsWith(".")) {
                continue;
            }
            final File local = books.localFileOf(e);
            if (local != null && !local.isFile()) {
                todo.add(e);
            }
        }
        return todo;
    }

    /** Asks with the count and the size (when the server said them); {@code withSub}: the answer came from the subfolders too. */
    private void askDownloadAll(final String path, final List<WebDavClient.Entry> todo, boolean hasSub, boolean withSub) {
        final Activity a = getActivity();
        if (a == null) {
            return;
        }
        long bytes = 0;
        for (WebDavClient.Entry e : todo) {
            bytes += Math.max(0, e.size);
        }
        final AlertDialog.Builder dialog = new AlertDialog.Builder(a).setTitle(R.string.webdav_download_all_title);
        if (todo.isEmpty()) {
            dialog.setMessage(R.string.webdav_download_none);
        } else {
            final String size = ExtUtils.readableFileSize(bytes);
            dialog.setMessage(bytes > 0
                    ? getString(withSub ? R.string.webdav_download_all_sub_confirm : R.string.webdav_download_all_confirm, todo.size(), size)
                    : getString(withSub ? R.string.webdav_download_all_sub_confirm_nosize : R.string.webdav_download_all_confirm_nosize, todo.size()));
            final Context c = a.getApplicationContext();
            dialog.setPositiveButton(R.string.download, (d, w) -> {
                WebDavDownloads.get().enqueue(todo, fetcher(c));
                onDownloads();
            });
        }
        if (hasSub && !withSub) {
            dialog.setNeutralButton(R.string.webdav_download_with_subfolders, (d, w) -> {
                setStatus(getString(R.string.webdav_download_listing));
                final Context c = a.getApplicationContext();
                background(() -> {
                    final WebDavClient client = WebDavCovers.sharedClient(c);
                    final List<WebDavClient.Entry> all = notOnDevice(WebDav.books(c, client), client.listRecursive(path));
                    ui(() -> {
                        setStatus(null);
                        askDownloadAll(path, all, false, true);
                    });
                });
            });
        }
        dialog.setNegativeButton(R.string.cancel, null).show();
    }

    // ---- Upload ---------------------------------------------------------------------------------

    /**
     * The Upload button: the system's file picker, for files to put into the folder shown.
     * While an upload goes it is a cross that stops it.
     */
    private void pickFilesToUpload() {
        final WebDavUploadRun running = uploadRun;
        if (running != null) {
            running.cancel();
            return;
        }
        uploadInto = folder;
        try {
            startActivityForResult(WebDavPicked.picker(), REQUEST_UPLOAD);
        } catch (ActivityNotFoundException e) {
            LOG.e(e);
            uploadInto = null;
            setStatus(getString(R.string.webdav_upload_no_picker));
        }
    }

    /** The picker's answer: nothing on Back, else the picked files for {@link #uploadInto}. */
    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_UPLOAD) {
            return;
        }
        final String into = uploadInto;
        uploadInto = null;
        final Activity a = getActivity();
        if (resultCode != Activity.RESULT_OK || data == null || into == null || a == null) {
            return;
        }
        final ContentResolver resolver = a.getContentResolver();
        // each file's name is asked of its provider: off the UI thread
        background(() -> {
            final List<WebDavPicked> picked = WebDavPicked.read(resolver, data);
            if (!picked.isEmpty()) {
                ui(() -> onFilesPicked(into, picked));
            }
        });
    }

    /** The button as the upload arrow, or as the cross that stops the upload going on. */
    private void showUploadButton() {
        if (uploadHere == null) {
            return;
        }
        final boolean running = uploadRun != null;
        uploadHere.setImageResource(LibIcons.of(running ? R.drawable.glyphicons_599_menu_close : R.drawable.glyphicons_301_square_upload));
        uploadHere.setContentDescription(getString(running ? R.string.webdav_upload_stop : R.string.webdav_upload));
    }

    /**
     * The files picked for the server folder {@code into}. The folder is looked at afresh, on
     * the server and on this device, so the plan knows every name it holds now.
     */
    private void onFilesPicked(final String into, final List<WebDavPicked> picked) {
        final Activity a = getActivity();
        if (a == null || uploadRun != null) {
            return;
        }
        final Context c = a.getApplicationContext();
        setStatus(getString(R.string.webdav_upload_checking));
        // a server out of reach ends here, with its error on the status line: nothing is copied
        background(() -> {
            final WebDavClient client = WebDavCovers.sharedClient(c);
            final List<String> existing = new ArrayList<>();
            for (WebDavClient.Entry entry : listOrEmpty(client, into)) {
                existing.add(entry.getName());
            }
            final File here = WebDav.books(c, client).localFileOf(into);
            final String[] onDevice = here == null ? null : here.list();
            if (onDevice != null) {
                existing.addAll(Arrays.asList(onDevice));
            }
            final List<WebDavUploadPlan.Item> items = WebDavUploadPlan.plan(WebDavPicked.names(picked), existing);
            ui(() -> askAboutClashes(into, picked, items, existing));
        });
    }

    /** Uploads at once when no picked name is in the folder; else asks Replace, Keep both or Skip, once for all. */
    private void askAboutClashes(final String into, final List<WebDavPicked> picked,
                                 final List<WebDavUploadPlan.Item> items, final List<String> existing) {
        final Activity a = getActivity();
        if (a == null) {
            return;
        }
        if (!WebDavUploadPlan.hasClash(items)) {
            upload(into, picked, items, WebDavUploadPlan.SKIP, existing);
            return;
        }
        final StringBuilder names = new StringBuilder();
        int clashes = 0;
        for (WebDavUploadPlan.Item item : items) {
            if (item.clash && clashes++ < CLASHES_SHOWN) {
                names.append(names.length() == 0 ? "" : "\n").append(item.name);
            }
        }
        if (clashes > CLASHES_SHOWN) {
            names.append('\n').append(getString(R.string.webdav_upload_clash_more, clashes - CLASHES_SHOWN));
        }
        // Replace cannot be undone: it stands apart, and Keep both is where the thumb lands
        new AlertDialog.Builder(a)
                .setTitle(R.string.webdav_upload_clash_title)
                .setMessage(getString(R.string.webdav_upload_clash, names.toString()))
                .setPositiveButton(R.string.webdav_upload_keep_both, (d, w) -> upload(into, picked, items, WebDavUploadPlan.KEEP_BOTH, existing))
                .setNegativeButton(R.string.webdav_upload_skip, (d, w) -> upload(into, picked, items, WebDavUploadPlan.SKIP, existing))
                .setNeutralButton(R.string.webdav_upload_replace, (d, w) -> upload(into, picked, items, WebDavUploadPlan.REPLACE, existing))
                .setOnCancelListener(d -> setStatus(null))
                .show();
    }

    /** Sends the planned files one after the other, the status line saying which, then shows the folder as it is now. */
    private void upload(final String into, final List<WebDavPicked> picked, List<WebDavUploadPlan.Item> items,
                        int choice, List<String> existing) {
        final Activity a = getActivity();
        if (a == null || uploadRun != null) {
            return;
        }
        final List<WebDavUploadPlan.Target> targets = WebDavUploadPlan.targets(items, choice, existing);
        int refusedNames = 0;
        for (WebDavUploadPlan.Item item : items) {
            if (item.refused) {
                refusedNames++;
            }
        }
        final int refused = refusedNames;
        if (targets.isEmpty()) {
            setStatus(uploadSummary(null, refused));
            return;
        }
        final Context c = a.getApplicationContext();
        final ContentResolver resolver = a.getContentResolver();
        final WebDavUploadRun run = new WebDavUploadRun();
        uploadRun = run;
        showUploadButton();
        new Thread(() -> {
            WebDavUploadRun.Summary summary = null;
            String error = null;
            try {
                final WebDavClient client = WebDavCovers.sharedClient(c);
                final FolderSync books = WebDav.books(c, client);
                summary = run.run(targets, (target, cancel) -> {
                    try (InputStream in = resolver.openInputStream(picked.get(target.index).uri)) {
                        if (in == null) {
                            throw new IOException("cannot read " + target.name);
                        }
                        final File copy = books.uploadOnDemand(books.relativeToRoot(into + "/" + target.name), in, target.replaces, cancel);
                        // a book of the library from now on, as a downloaded one is
                        FileMetaCore.createMetaIfNeed(copy.getPath(), true);
                    }
                }, (number, total, name) -> ui(() -> setStatus(getString(R.string.webdav_upload_progress, number, total, name))));
                // the folder as it is now: the tab shows what went up without waiting for its next listing
                kept(c).put(into, listOrEmpty(client, into), System.currentTimeMillis());
            } catch (Exception e) {
                // the run itself counts its files' failures: this is the run not starting, or the last listing
                LOG.e(e);
                error = e.getMessage();
            } finally {
                uploadRun = null;
                final WebDavUploadRun.Summary ended = summary;
                final String notStarted = error;
                // getString needs the tab on screen: only inside ui()
                ui(() -> {
                    showUploadButton();
                    setStatus(ended == null ? getString(R.string.fail) + ": " + notStarted : uploadSummary(ended, refused));
                    if (into.equals(folder)) {
                        populate();
                    }
                });
            }
        }, "@T WebDAV upload").start();
    }

    /** The status line after an upload: what went up, then what was left out and why. */
    private String uploadSummary(WebDavUploadRun.Summary run, int refused) {
        final StringBuilder text = new StringBuilder();
        if (run == null || (run.done + run.failed == 0 && !run.stopped)) {
            text.append(getString(R.string.webdav_upload_nothing));
        } else if (run.stopped) {
            text.append(getString(R.string.webdav_upload_stopped, run.done, run.total));
        } else if (run.failed > 0) {
            text.append(getString(R.string.webdav_upload_finished_failed, run.done, run.failed, run.lastError));
        } else {
            text.append(getResources().getQuantityString(R.plurals.webdav_upload_finished, run.done, run.done));
        }
        if (run != null && run.taken > 0) {
            text.append(' ').append(getString(R.string.webdav_upload_taken, run.taken));
        }
        if (refused > 0) {
            text.append(' ').append(getString(R.string.webdav_upload_refused, refused));
        }
        return text.toString();
    }

    private static void show(Activity a, File book, boolean otherApp) {
        if (otherApp) {
            ExtUtils.openWith(a, book);
        } else {
            ExtUtils.showDocumentWithoutDialog(a, book, null);
        }
    }

    private void ui(Runnable r) {
        final Activity a = getActivity();
        if (a != null) {
            a.runOnUiThread(() -> {
                if (isAdded()) {
                    r.run();
                }
            });
        }
    }

    private void background(final Job job) {
        new Thread(() -> {
            try {
                job.run();
            } catch (Exception e) {
                LOG.e(e);
                ui(() -> setStatus(getString(R.string.fail) + ": " + e.getMessage()));
            }
        }, "@T WebDAV tab").start();
    }

    /** A sync has finished (pull to refresh, app start, a book closed): the folder may have changed. */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onSync(MessageSync msg) {
        if (msg.state == MessageSync.STATE_SUCCESS || msg.state == MessageSync.STATE_FAILE) {
            request(true);
        }
    }

    @Override
    public void onTintChanged() {
        if (secondTopPanel == null) {
            return;
        }
        // as the Library tab draws its bar
        TintUtil.setBackgroundFillColor(secondTopPanel, TintUtil.color);
        final boolean dark = AppState.get().appTheme == AppState.THEME_DARK_OLED || AppState.get().appTheme == AppState.THEME_DARK;
        TintUtil.setTintImageNoAlpha(menu2, dark ? Color.WHITE : TintUtil.color);
        final int colorTheme = ColorUtils.setAlphaComponent(TintUtil.getColorInDayNighth(), 230);
        TintUtil.setUITextColor(countBooks, colorTheme);
        TintUtil.setTintImageNoAlpha(cleanFilter, colorTheme);
        TintUtil.setTintImageNoAlpha(onBack, colorTheme);
        TintUtil.setTintImageNoAlpha(downloadAll, colorTheme);
        TintUtil.setTintImageNoAlpha(uploadHere, colorTheme);
        TintUtil.setUITextColor(pathView, colorTheme);
        if (AppState.get().appTheme == AppState.THEME_DARK_OLED || (AppState.get().appTheme == AppState.THEME_DARK && TintUtil.color == Color.BLACK)) {
            filterLine.setBackgroundResource(R.drawable.bg_search_edit_night);
            menu2.setBackgroundResource(R.drawable.bg_search_edit_night);
        } else {
            filterLine.setBackgroundResource(R.drawable.bg_search_edit);
            menu2.setBackgroundResource(R.drawable.bg_search_edit);
        }
        TintUtil.setStrokeColor(filterLine, TintUtil.color);
        if (states != null) {
            states.paint();
        }
        if (LibraryTabs.isOn(getActivity())) {
            LibraryTabs.webdav(filterLine, countBooks, cleanFilter, pathContainer, onBack, pathView, MyProgressBar, status);
            downloadAll.setColorFilter(null);
            downloadAll.setImageTintList(ColorStateList.valueOf(CanvasLook.ink2()));
            uploadHere.setColorFilter(null);
            uploadHere.setImageTintList(ColorStateList.valueOf(CanvasLook.ink2()));
        }
    }

    @Override
    public void notifyFragment() {
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void resetFragment() {
        applyMode();
        populate();
    }
}
