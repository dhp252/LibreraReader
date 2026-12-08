package com.foobnix.ui2.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.MenuItem.OnMenuItemClickListener;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.util.Pair;
import androidx.recyclerview.widget.RecyclerView;

import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.library.BookSheet;
import com.foobnix.canvas.library.ContinueCard;
import com.foobnix.ui2.adapter.DefaultListeners;
import com.foobnix.android.utils.ResultResponse;
import com.foobnix.android.utils.TxtUtils;
import com.foobnix.dao2.FileMeta;
import com.foobnix.ext.CacheZipUtils;
import com.foobnix.model.AppData;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.Playlists;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;
import com.foobnix.pdf.info.view.AlertDialogs;
import com.foobnix.pdf.info.view.MyPopupMenu;
import com.foobnix.pdf.info.wrapper.PopupHelper;
import com.foobnix.sys.TempHolder;
import com.foobnix.ui2.AppDB;
import com.foobnix.ui2.adapter.FileMetaAdapter;

import java.io.File;
import java.util.Arrays;
import java.util.List;

public class RecentFragment2 extends UIFragment<FileMeta> {
    public static final Pair<Integer, Integer> PAIR = new Pair<Integer, Integer>(R.string.recent, R.drawable.glyphicons_422_book_library);
    FileMetaAdapter recentAdapter;
    ImageView onListGrid;
    View panelRecent;
    TextView recentName;
    ContinueCard continueCard;
    ResultResponse<FileMeta> onDeleteRecentClick = new ResultResponse<FileMeta>() {

        @Override
        public boolean onResultRecive(FileMeta result) {
            result.setIsRecent(false);
            AppDB.get().update(result);

            if (result.getPath().startsWith(CacheZipUtils.CACHE_RECENT.getPath())) {
                new File(result.getPath()).delete();
                LOG.d("Delete cache recent file", result.getPath());
            }


            AppData.get().removeRecent(result);

            populate();


            return false;
        }
    };
    Runnable clearAllRecent = new Runnable() {

        @Override
        public void run() {
            AppDB.get().clearAllRecent();


            CacheZipUtils.removeFiles(CacheZipUtils.CACHE_RECENT.listFiles());

            AppData.get().clearRecents();

            populate();
        }
    };
    int count = 0;

    @Override
    public Pair<Integer, Integer> getNameAndIconRes() {
        return PAIR;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_recent, container, false);

        recyclerView = (RecyclerView) view.findViewById(R.id.recyclerView);
        panelRecent = view.findViewById(R.id.panelRecent);
        recentName = view.findViewById(R.id.recentName);

        onListGrid = (ImageView) view.findViewById(R.id.onListGrid);
        onListGrid.setOnClickListener(new OnClickListener() {

            @Override
            public void onClick(View v) {
                popupMenu(onListGrid);
            }
        });

        // Continue reading: the book read last, as a card above the list (library idea 13)
        continueCard = new ContinueCard(getActivity(), book ->
                DefaultListeners.getOnItemClickListener(getActivity()).onResultRecive(book));
        if (view instanceof ViewGroup) {
            ((ViewGroup) view).addView(continueCard.getView(), 1);
        }

        recentAdapter = new FileMetaAdapter();
        recentAdapter.tempValue = FileMetaAdapter.TEMP_VALUE_FOLDER_PATH;
        bindAdapter(recentAdapter);
        bindAuthorsSeriesAdapter(recentAdapter);

        recentAdapter.setOnDeleteClickListener(onDeleteRecentClick);
        // the card's book is not a row any more: a long press on the card opens its options
        continueCard.setOnLongPress(book -> recentMenu().onResultRecive(book));
        // the book sheet opened in this tab can take the book out of Recent (the card has no ✕ of a row)
        recentAdapter.setOnMenuClickListener(book -> recentMenu().onResultRecive(book));

        onGridList();
        populate();

        TintUtil.setBackgroundFillColor(panelRecent, TintUtil.color);

        return view;
    }

    @Override
    public void onTintChanged() {
        TintUtil.setBackgroundFillColor(panelRecent, TintUtil.color);
    }

    public boolean onBackAction() {
        return false;
    }

    @Override
    public List<FileMeta> prepareDataInBackground() {
        LOG.d("RecentFragment2","prepareDataInBackground");
        List<FileMeta> allRecent = AppData.get().getAllRecent(true);
        int oldSize = allRecent.size();
        ExtUtils.removeReadBooks(allRecent);
        count = oldSize - allRecent.size();
        firstStarted = true;
        try {
            if (!allRecent.isEmpty() && allRecent.get(0) != null && allRecent.get(0).getPath() != null) {
                // read here, off the main thread (the records are in memory after the list's refresh)
                final com.foobnix.model.AppBook record =
                        org.ebookdroid.common.settings.books.SharedBooks.load(allRecent.get(0).getPath());
                firstStarted = com.foobnix.canvas.library.ContinueLine.started(record.p, record.t);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return allRecent;
    }

    /**
     * Whether the first book of the list has a reading position (set by
     * {@link #prepareDataInBackground}): a book whose progress was reset stays in the list as a
     * row, but "Continue reading" is not offered on a book with nowhere to continue from.
     */
    private volatile boolean firstStarted = true;

    @Override
    public void populateDataInUI(List<FileMeta> items) {
        // the last book moves up into the Continue card; the rest of the list stays as it was
        FileMeta last = null;
        if (continueCard != null && CanvasLook.isOn() && !items.isEmpty() && firstStarted && isContinuable(items.get(0))) {
            last = items.get(0);
        }
        if (continueCard != null) {
            continueCard.bind(last);
        }
        if (recentAdapter != null) {
            recentAdapter.getItemsList().clear();
            recentAdapter.getItemsList().addAll(last == null ? items : items.subList(1, items.size()));
            recentAdapter.notifyDataSetChanged();
        }
        if (AppState.get().isHideReadBook) {
            recentName.setText(getString(R.string.recent) + "  " + (items.size() + count) + "/" + count);
        } else {
            recentName.setText(getString(R.string.recent) + "  " + items.size());
        }
    }

    /** The book menu of this tab: the library's, with Remove from Recent in the book sheet. */
    private ResultResponse<FileMeta> recentMenu() {
        return DefaultListeners.getOnMenuClick(getActivity(), recentAdapter, book -> {
            final BookSheet.Extras extras = new BookSheet.Extras();
            extras.removeFromRecent = () -> onDeleteRecentClick.onResultRecive(book);
            return extras;
        });
    }

    /** A book that can be continued: a file with a path, not a folder or a playlist. */
    private static boolean isContinuable(FileMeta m) {
        return m != null && TxtUtils.isNotEmpty(m.getPath()) && !m.getPath().endsWith(Playlists.L_PLAYLIST)
                && !AppDB.get().isFolder(m);
    }

    public void onGridList() {
        LOG.d("onGridList");
        onGridList(AppState.get().recentMode, onListGrid, recentAdapter, null);
    }

    private void popupMenu(final ImageView onGridList) {
        MyPopupMenu p = new MyPopupMenu(getActivity(), onGridList);
        PopupHelper.addPROIcon(p, getActivity());

        List<Integer> names = Arrays.asList(R.string.list, R.string.compact, R.string.grid);
        final List<Integer> icons = Arrays.asList(R.drawable.my_glyphicons_114_paragraph_justify, R.drawable.my_glyphicons_114_justify_compact, R.drawable.glyphicons_157_thumbnails);
        final List<Integer> actions = Arrays.asList(AppState.MODE_LIST, AppState.MODE_LIST_COMPACT, AppState.MODE_GRID);


        p.getMenu().addCheckbox(getString(R.string.hide_read_books), AppState.get().isHideReadBook, new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                AppState.get().isHideReadBook = isChecked;
                TempHolder.listHash++;

                populate();
            }
        });

        for (int i = 0; i < names.size(); i++) {
            final int index = i;
            p.getMenu().add(names.get(i)).setIcon(icons.get(i)).setOnMenuItemClickListener(new OnMenuItemClickListener() {

                @Override
                public boolean onMenuItemClick(MenuItem item) {
                    // Picking Grid while on Covers keeps the titles off (DHP 2026-12-05).
                    if (actions.get(index) != AppState.MODE_GRID || !PopupHelper.isGrid(AppState.get().recentMode)) {
                        AppState.get().recentMode = actions.get(index);
                    }
                    onGridList.setImageResource(com.foobnix.canvas.library.LibIcons.of(icons.get(index)));
                    onGridList();
                    return false;
                }
            });
        }

        PopupHelper.addTitlesUnderCovers(p, getActivity(), AppState.get().recentMode, m -> {
            AppState.get().recentMode = m;
            onGridList();
        });

        // Emptying the shelf is not something to leave a tap away in the bar, and it asks
        // before it does anything.
        p.getMenu().add(R.string.clear_all).setIcon(R.drawable.glyphicons_17_bin).setOnMenuItemClickListener(new OnMenuItemClickListener() {

            @Override
            public boolean onMenuItemClick(MenuItem item) {
                AlertDialogs.showDialog(getActivity(),
                                        getString(R.string.do_you_want_to_clear_everything_),
                                        getString(R.string.ok),
                                        clearAllRecent);
                return false;
            }
        });


        p.show();
    }



    @Override
    public void notifyFragment() {
        LOG.d("RecentFragment2","notifyFragment");
        populate();
    }

    @Override
    public void resetFragment() {
        LOG.d("RecentFragment2","resetFragment");
        onGridList();
        populate();
    }

}
