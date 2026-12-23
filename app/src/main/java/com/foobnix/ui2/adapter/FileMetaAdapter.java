package com.foobnix.ui2.adapter;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.MenuItem.OnMenuItemClickListener;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewGroup;
import android.view.ViewGroup.LayoutParams;
import android.widget.ImageView;
import android.widget.ImageView.ScaleType;
import android.text.TextUtils;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;

import com.foobnix.android.utils.Apps;
import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.ResultResponse;
import com.foobnix.android.utils.ResultResponse2;
import com.foobnix.android.utils.StringDB;
import com.foobnix.android.utils.TxtUtils;
import com.foobnix.canvas.library.CloudCoverBadge;
import com.foobnix.canvas.library.CoverMarks;
import com.foobnix.canvas.library.CoverOverlays;
import com.foobnix.canvas.library.CoverState;
import com.foobnix.canvas.library.LibraryRows;
import com.foobnix.canvas.library.Selection;
import com.foobnix.canvas.library.SelectionBar;
import com.foobnix.canvas.library.SelectionTick;
import androidx.core.view.ViewCompat;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppData;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.Clouds;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.Playlists;
import androidx.cardview.widget.CardView;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;
import com.foobnix.pdf.info.view.Dialogs;
import com.foobnix.pdf.info.view.MyPopupMenu;
import com.foobnix.pdf.info.wrapper.PopupHelper;
import com.foobnix.ui2.AppDB;
import com.foobnix.ui2.AppDB.SEARCH_IN;
import com.foobnix.ui2.AppDB.SORT_BY;
import com.foobnix.ui2.AppRecycleAdapter;
import com.foobnix.pdf.info.wrapper.MagicHelper;
import com.foobnix.ui2.MainTabs2;
import com.foobnix.ui2.adapter.AuthorsAdapter2.AuthorViewHolder;
import com.foobnix.ui2.fast.FastScroller;
import com.foobnix.webdav.WebDavCovers;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class FileMetaAdapter extends AppRecycleAdapter<FileMeta, RecyclerView.ViewHolder> implements FastScroller.SectionIndexer {

    public static final int DISPLAY_TYPE_FILE = 2;
    public static final int DISPLAY_TYPE_DIRECTORY = 3;
    public static final int DISPALY_TYPE_LAYOUT_STARS = 4;
    public static final int DISPLAY_TYPE_PLAYLIST = 11;
    public static final int DISPLAY_TYPE_NONE = -1;
    public static final int DISPALY_TYPE_LAYOUT_TITLE_FOLDERS = 5;
    public static final int DISPALY_TYPE_LAYOUT_TITLE_BOOKS = 6;
    public static final int DISPALY_TYPE_SERIES = 7;
    public static final int DISPALY_TYPE_LAYOUT_TITLE_NONE = 8;
    public static final int DISPALY_TYPE_LAYOUT_TAG = 9;
    public static final int DISPALY_TYPE_LAYOUT_TITLE_DIVIDER = 10;
    public static final int ADAPTER_LIST = 0;
    public static final int ADAPTER_GRID = 1;
    public static final int ADAPTER_COVERS = 3;
    public static final int ADAPTER_LIST_COMPACT = 4;
    public static final int TEMP_VALUE_NONE = 0;
    public static final int TEMP_VALUE_FOLDER_PATH = 1;
    public static final int TEMP_VALUE_STAR_GRID_ITEM = 2;
    public static final int TEMP_VALUE_SERIES = 3;
    public static final int TEMP2_NONE = 0;
    public static final int TEMP2_RECENT_FROM_BOOK = 1;
    public Fragment fragment;
    public int tempValue = TEMP_VALUE_NONE;
    public int tempValue2 = TEMP2_NONE;

    private int adapterType = ADAPTER_LIST;
    private ResultResponse<FileMeta> onMenuClickListener;
    private ResultResponse<FileMeta> onDeleteClickListener;
    private ResultResponse<String> onAuthorClickListener;
    private ResultResponse<String> onSeriesClickListener;
    private ResultResponse<String> onTagClickListner;
    private ResultResponse2<FileMeta, FileMetaAdapter> onStarClickListener;
    private Runnable clearAllStarredFolders;
    private Runnable clearAllStarredBooks;
    private ResultResponse<ImageView> onGridOrList;


    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        View itemView;

        if (viewType == DISPALY_TYPE_SERIES) {
            return new AuthorsAdapter2().onCreateViewHolder(parent, viewType);
        }

        if (viewType == DISPALY_TYPE_LAYOUT_STARS) {
            itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.layout_stars, parent, false);
            return new StarsLayoutViewHolder(itemView);
        }

        if (viewType == DISPALY_TYPE_LAYOUT_TITLE_FOLDERS) {
            itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.fragment_starred_title_folders, parent, false);
            return new StarsTitleViewHolder(itemView);
        }

        if (viewType == DISPALY_TYPE_LAYOUT_TITLE_BOOKS) {
            itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.fragment_starred_title_books, parent, false);
            return new StarsTitleViewHolder(itemView);
        }
        if (viewType == DISPALY_TYPE_LAYOUT_TITLE_NONE) {
            itemView = new View(parent.getContext());
            return new NoneHolder(itemView);
        }

        if (viewType == DISPLAY_TYPE_DIRECTORY) {
            // in a grid a folder is a tile like a cover, with its name below; in a list a row
            final boolean grid = adapterType == ADAPTER_GRID || adapterType == ADAPTER_COVERS;
            itemView = LayoutInflater.from(parent.getContext()).inflate(grid ? R.layout.browse_dir_grid : R.layout.browse_dir, parent, false);
            if (grid && tempValue == TEMP_VALUE_STAR_GRID_ITEM) {
                itemView.getLayoutParams().width = ViewGroup.LayoutParams.WRAP_CONTENT;
            }
            return new DirectoryViewHolder(itemView);
        }
        if (viewType == DISPLAY_TYPE_PLAYLIST) {
            itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.browse_dir, parent, false);
            return new DirectoryViewHolder(itemView);
        }

        if (viewType == DISPALY_TYPE_LAYOUT_TAG) {
            itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.browse_tag, parent, false);
            return new TagViewHolder(itemView);
        }

        if (viewType == DISPALY_TYPE_LAYOUT_TITLE_DIVIDER) {
            itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.layout_meta_item_divider, parent, false);
            return new NameDividerViewHolder(itemView);
        }

        if (viewType == DISPLAY_TYPE_FILE) {
            if (adapterType == ADAPTER_LIST || adapterType == ADAPTER_LIST_COMPACT) {
                itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.browse_item_list, parent, false);
            } else {
                itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.browse_item_grid, parent, false);
                if (tempValue == TEMP_VALUE_STAR_GRID_ITEM || tempValue == TEMP_VALUE_SERIES) {
                    itemView.getLayoutParams().width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    // itemView.getLayoutParams().height = itemView.getLayoutParams().width * 2;
                }
            }
            return new FileMetaViewHolder(itemView);
        }
        return null;
    }

    @Override
    public void onViewRecycled(ViewHolder holderAll) {
        super.onViewRecycled(holderAll);
        if (holderAll instanceof FileMetaViewHolder) {
            final FileMetaViewHolder holder = (FileMetaViewHolder) holderAll;
            //ImageLoader.getInstance().cancelDisplayTask(holder.image);
            //ImageLoader.getInstance().cancelDisplayTask(holder.image);
            //LOG.d("onViewRecycled");
            IMG.clear(holder.image);
        }

    }

    @Override
    public void onBindViewHolder(final RecyclerView.ViewHolder holderAll, final int position) {
        final FileMeta fileMeta = getItem(position);


        if (holderAll instanceof StarsTitleViewHolder) {
            final StarsTitleViewHolder holder = (StarsTitleViewHolder) holderAll;
            if (holder.clearAllFolders != null) {
                TxtUtils.underlineTextView(holder.clearAllFolders).setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        clearAllStarredFolders.run();
                    }
                });
            }

            if (holder.clearAllBooks != null) {
                TxtUtils.underlineTextView(holder.clearAllBooks).setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        clearAllStarredBooks.run();
                    }
                });
            }

            if (holder.onGridList != null) {
                PopupHelper.updateGridOrListIcon(holder.onGridList, AppState.get().starsMode);
                holder.onGridList.setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        onGridOrList.onResultRecive(holder.onGridList);
                    }
                });
            }

            TintUtil.setBackgroundFillColor(holder.parent, TintUtil.color);
            if (LibraryRows.isOn(holder.parent)) {
                LibraryRows.section(holder.parent, holder.clearAllFolders, holder.clearAllBooks);
            }
        }
        if (holderAll instanceof FileMetaViewHolder) {

            final FileMetaViewHolder holder = (FileMetaViewHolder) holderAll;

            holder.parent.setContentDescription(holder.getString(R.string.book) + " " + fileMeta.getAuthor() + " " + fileMeta.getTitle() + " " + fileMeta.getExt());

            if (!AppState.get().isShowImages && adapterType == ADAPTER_COVERS) {
                adapterType = ADAPTER_GRID;
            }

            LOG.d("bindFileMetaView-1", items.get(position).getTitle());
            bindFileMetaView(holder, position);

            boolean needRefresh = TxtUtils.isEmpty(fileMeta.getPathTxt());

            //if (needRefresh) {
            //FileMetaCore.reUpdateIfNeed(fileMeta);
            // TempHolder.listHash++;
            //AppDB.get().getDao().detach(fileMeta);
            //}

            IMG.getCoverPageWithEffect(holder.image.getContext(), fileMeta.getPath(), bitmap -> {

                try {
                    // the cover comes later: by then the list may have changed (a file deleted,
                    // a new sort), so the row is asked where it is now and whether it still
                    // shows this book. The position it was bound at put the book over another.
                    final int at = holder.getBindingAdapterPosition();
                    if (needRefresh && at != RecyclerView.NO_POSITION && at < items.size() && items.get(at) == fileMeta) {
                        FileMeta it = AppDB.get().load(fileMeta.getPath());

                        if (it != null) {
                            items.set(at, it);
                            bindFileMetaView(holder, at);
                        }
                    }
                } catch (Exception e) {
                    LOG.e(e);
                }

            }).into(holder.image);

            // a grid tile keeps its cover frame without images, as a short strip: the type and the
            // book menu live on it now (bindFileMetaView)
            holder.imageParent.setVisibility(AppState.get().isShowImages || holder.coverMarks != null ? View.VISIBLE : View.GONE);

            String path = fileMeta.getPath();
            Clouds.showHideCloudImage(holder.cloudImage, path);
            if (holder.cloudBadge != null) {
                holder.cloudBadge.bind(WebDavCovers.isItem(path) && !WebDavCovers.isFolderItem(path) ? WebDavCovers.serverPathOf(path) : null);
                holder.cloudBadge.wire(onCloudBadgeClickListener, onCloudBadgeClickListener == null ? null : path);
            }

        } else if (holderAll instanceof TagViewHolder) {
            final TagViewHolder holder = (TagViewHolder) holderAll;
            holder.image.setImageResource(R.drawable.glyphicons_67_tags);
            String tagText = fileMeta.getPathTxt();
            int t1 = tagText == null ? -1 : tagText.lastIndexOf("(");
            int t2 = tagText == null ? -1 : tagText.lastIndexOf(")");
            if (t1 > 0 && t2 > t1) {
                holder.title.setText(tagText.substring(0, t1).trim());
                bindCountBadge(holder.count, tagText.substring(t1 + 1, t2));
            } else {
                holder.title.setText(tagText);
                bindCountBadge(holder.count, null);
            }
            // The tag mark is drawn in the colour every other mark on a row is - the folder and
            // the playlist marks take the same one, so all three read as one set.
            TintUtil.setTintImageWithAlpha(holder.image, accentColor(holder.image));
            bindItemClickAndLongClickListeners(holder.parent, fileMeta);

            TxtUtils.setInkTextView(holder.title);

            if (AppState.get().appTheme == AppState.THEME_DARK_OLED && tempValue2 != TEMP2_RECENT_FROM_BOOK) {
                paintRow(holder.parent, Color.BLACK);
            }
            if (LibraryRows.isOn(holder.parent)) {
                LibraryRows.tag(holder, adapterType == ADAPTER_GRID || adapterType == ADAPTER_COVERS);
            }


        } else if (holderAll instanceof NameDividerViewHolder) {
            final NameDividerViewHolder holder = (NameDividerViewHolder) holderAll;
            holder.title.setText(TxtUtils.formatTitle(fileMeta));
            if (LibraryRows.isOn(holder.parent)) {
                LibraryRows.divider(holder.title, holder.image);
            }
            // bindItemClickAndLongClickListeners(holder.parent, fileMeta);

        } else if (holderAll instanceof DirectoryViewHolder) {
            final DirectoryViewHolder holder = (DirectoryViewHolder) holderAll;
            holder.parent.setContentDescription(holder.getString(R.string.folder) + " " + fileMeta.getTitle());

            holder.play.setVisibility(View.GONE);
            holder.title.setText(fileMeta.getPathTxt());
            holder.path.setText(fileMeta.getPath());



            holder.starIcon.setVisibility(ExtUtils.isExteralSD(fileMeta.getPath()) || WebDavCovers.isItem(fileMeta.getPath()) ? View.GONE : View.VISIBLE);

            holder.imageCloud.setVisibility(View.GONE);
            //holder.imageCloud.setImageResource(R.drawable.glyphicons_sync);
            //TintUtil.setTintImageNoAlpha(holder.imageCloud, TintUtil.color);

            //holder.imageCloud.setVisibility(Clouds.isYggdrasilSyncFile(fileMeta.getPath()) && !fileMeta.getPath().endsWith(Playlists.L_PLAYLIST) ? View.VISIBLE : View.GONE);

            //Clouds.showHideCloudImage(holder.imageCloud, fileMeta.getPath());


            bindItemClickAndLongClickListeners(holder.parent, fileMeta);

            if (!AppState.get().isBorderAndShadow) {
                paintRow(holder.parent, Color.TRANSPARENT);
            }

            if (fileMeta.getIsStar() != null && fileMeta.getIsStar()) {
                holder.starIcon.setImageResource(R.drawable.glyphicons_13_heart);
            } else {
                holder.starIcon.setImageResource(R.drawable.glyphicons_9_heart_empty);
            }

            TintUtil.setNoTintImage(holder.image);

            if (AppState.get().isFolderPreview && fileMeta.getFilesCount() != null && fileMeta.getFilesCount() > 0) {
                bindCountBadge(holder.count, AppState.get().isHideReadBook ?
                        fileMeta.getFilesCount() + "/" + fileMeta.getReadCount() : "" + fileMeta.getFilesCount());
            } else {
                holder.count.setVisibility(View.GONE);
            }

            // A recycled row may have held a cover: the folder mark is drawn whole and held off
            // the edge of the card.
            final View coverFrame = (View) holder.image.getParent();
            coverFrame.setPadding(Dips.DP_2, Dips.DP_2, Dips.DP_2, Dips.DP_2);
            holder.image.setScaleType(ScaleType.FIT_CENTER);

            if (new File(fileMeta.getPath(), "Fonts").isDirectory()) {
                holder.image.setImageDrawable(Apps.getApplicationImage(holder.image.getContext()));
            } else {
                if (AppState.get().isFolderPreview) {
                    IMG.updateImageSizeSmallDir(holder.image);
                    // The cover a folder shows sits flush into the corner of the card, as a
                    // book's does: no air round it, and the card cuts it to its own round.
                    coverFrame.setPadding(0, 0, 0, 0);
                    holder.image.setScaleType(ScaleType.CENTER_CROP);
                    IMG.getCoverPageWithEffect(holder.image.getContext(), fileMeta.getPath(),  new IMG.ResourceReady() {
                        @Override
                        public void onResourceReady(Bitmap bitmap) {
                            try {
                                FileMeta meta = AppDB.get().load(fileMeta.getPath());

                                // as above: where the row is now, not where it was bound
                                final int at = holder.getBindingAdapterPosition();
                                if (meta != null && at != RecyclerView.NO_POSITION && at < items.size()
                                        && items.get(at) == fileMeta) {
                                    items.set(at, meta);
                                    if (AppState.get().isFolderPreview && meta.getFilesCount() != null && meta.getFilesCount() > 0) {
                                        holder.count.setVisibility(View.VISIBLE);
                                        holder.count.setText("" + meta.getFilesCount());
                                        if (AppState.get().isHideReadBook) {
                                            holder.count.setText("" + meta.getFilesCount() + "/" + meta.getReadCount());
                                        }
                                    } else {
                                        holder.count.setVisibility(View.GONE);
                                    }
                                }
                            } catch (Exception e) {
                                LOG.e(e);
                            }


                        }
                    }).into(holder.image);
                } else {
                    holder.image.setImageResource(R.drawable.glyphicons_145_folder_open);
                    TintUtil.setTintImageWithAlpha(holder.image, holder.image.getContext() instanceof MainTabs2 ? TintUtil.getColorInDayNighth() : TintUtil.getColorInDayNighthBook());
                }

            }

            TintUtil.setTintImageWithAlpha(holder.starIcon, holder.starIcon.getContext() instanceof MainTabs2 ? TintUtil.getColorInDayNighth() : TintUtil.getColorInDayNighthBook());


            if (onStarClickListener != null) {
                holder.starIcon.setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        onStarClickListener.onResultRecive(fileMeta, FileMetaAdapter.this);
                    }
                });
            }

            if (adapterType == ADAPTER_GRID || adapterType == ADAPTER_COVERS) {
                // holder.image.setVisibility(View.GONE);
                holder.path.setVisibility(View.GONE);
            } else {
                // holder.image.setVisibility(View.VISIBLE);
                if (tempValue == TEMP_VALUE_FOLDER_PATH) {
                    holder.path.setVisibility(View.VISIBLE);
                } else {
                    holder.path.setVisibility(View.GONE);
                }
            }

            if (fileMeta.getCusType() != null && fileMeta.getCusType() == DISPLAY_TYPE_PLAYLIST) {
                holder.image.setImageResource(R.drawable.glyphicons_160_playlist);
                holder.starIcon.setVisibility(View.GONE);
                holder.path.setVisibility(View.GONE);
                holder.play.setVisibility(View.VISIBLE);

                holder.play.setText(holder.play.getText().toString().toUpperCase(Locale.US));
                int i1 = fileMeta.getPathTxt().indexOf("(");
                int i2 = fileMeta.getPathTxt().indexOf(")");

                if (i1 > 0 && i2 > i1) {
                    holder.title.setText(fileMeta.getPathTxt().subSequence(0, i1));
                    bindCountBadge(holder.count, fileMeta.getPathTxt().subSequence(i1 + 1, i2));
                } else {
                    holder.count.setVisibility(View.GONE);
                }

                int accent = accentColor(holder.play);
                TintUtil.setRingColor(holder.play, accent);
                holder.play.setTextColor(accent);

                holder.play.setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        onItemLongClickListener.onResultRecive(fileMeta);
                    }
                });
                if (TEMP_VALUE_STAR_GRID_ITEM == tempValue || new File(fileMeta.getPath()).length() == 0) {
                    holder.play.setVisibility(View.GONE);
                }
            }

            if (AppState.get().appTheme == AppState.THEME_DARK_OLED && tempValue2 != TEMP2_RECENT_FROM_BOOK) {
                paintRow(holder.parent, Color.BLACK);
            }

            final boolean folderCover = AppState.get().isFolderPreview && !new File(fileMeta.getPath(), "Fonts").isDirectory()
                    && !(fileMeta.getCusType() != null && fileMeta.getCusType() == DISPLAY_TYPE_PLAYLIST);
            if (holder.tile != null) {
                layOutFolderTile(holder, folderCover);
            } else if (holder.parent.getContext() instanceof MainTabs2 && (adapterType == ADAPTER_LIST || adapterType == ADAPTER_LIST_COMPACT)) {
                alignFolderRow(holder);
            }

            TxtUtils.setInkTextView(holder.title, holder.path, holder.play, holder.count);
            if (LibraryRows.isOn(holder.parent)) {
                LibraryRows.folder(holder, adapterType == ADAPTER_GRID || adapterType == ADAPTER_COVERS);
            }

        } else if (holderAll instanceof StarsLayoutViewHolder) {
            final StarsLayoutViewHolder holder = (StarsLayoutViewHolder) holderAll;
            final FileMetaAdapter adapter = new FileMetaAdapter();
            adapter.setOnItemClickListener(onItemClickListener);
            adapter.setOnItemLongClickListener(onItemLongClickListener);
            // the row of starred books ticks with the list it sits in (library idea 8)
            adapter.setSelection(selection);

            adapter.setOnMenuClickListener(onMenuClickListener);
            adapter.setOnStarClickListener(onStarClickListener);

            adapter.setOnAuthorClickListener(onAuthorClickListener);
            adapter.setOnSeriesClickListener(onSeriesClickListener);

            adapter.setAdapterType(FileMetaAdapter.ADAPTER_GRID);
            adapter.tempValue = TEMP_VALUE_STAR_GRID_ITEM;
            adapter.tempValue2 = tempValue2;
            holder.recyclerView.setAdapter(adapter);

            adapter.getItemsList().clear();

            TintUtil.setBackgroundFillColor(holder.panelRecent, TintUtil.color);
            TintUtil.setBackgroundFillColor(holder.panelStars, TintUtil.color);

            List<FileMeta> allStars = AppData.get().getAllFavoriteFiles(false);

            final List<FileMeta> playlists = Playlists.getAllPlaylistsMeta(holder.c);

            final String STARRED = holder.getString(R.string.starred).toUpperCase(Locale.US) + " (" + allStars.size() + ")";

            holder.recentName.setText(holder.getString(R.string.recent) + " (" + (getItemCount() - 1) + ")");
            holder.starredNameIcon.setImageResource(R.drawable.glyphicons_13_heart);
            TintUtil.setTintImageNoAlpha(holder.starredNameIcon, onPanel(holder.starredNameIcon));

            holder.starredName.setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(final View v) {
                    MyPopupMenu menu = new MyPopupMenu(v.getContext(), v);

                    menu.getMenu().add(STARRED).setIcon(R.drawable.glyphicons_13_heart).setOnMenuItemClickListener(new OnMenuItemClickListener() {

                        @Override
                        public boolean onMenuItemClick(MenuItem item) {
                            AppState.get().recentTag = "";
                            holder.starredNameIcon.setImageResource(R.drawable.glyphicons_13_heart);
                            TintUtil.setTintImageNoAlpha(holder.starredNameIcon, onPanel(holder.starredNameIcon));

                            holder.starredName.setText(STARRED);

                            adapter.getItemsList().clear();
                            List<FileMeta> allStars = AppData.get().getAllFavoriteFiles(false);
                            adapter.getItemsList().addAll(allStars);
                            adapter.notifyDataSetChanged();

                            return false;
                        }
                    });
                    List<String> tags = AppDB.get().getAll(SEARCH_IN.TAGS);
                    Collections.sort(tags);
                    for (final String tag : tags) {
                        int count = AppDB.get().getAllWithTag(tag).size();
                        final String nameName = tag + " (" + count + ")";
                        menu.getMenu().add(nameName).setIcon(R.drawable.glyphicons_67_tags).setOnMenuItemClickListener(new OnMenuItemClickListener() {

                            @Override
                            public boolean onMenuItemClick(MenuItem item) {
                                AppState.get().recentTag = tag;
                                holder.starredNameIcon.setImageResource(R.drawable.glyphicons_67_tags);
                                TintUtil.setTintImageNoAlpha(holder.starredNameIcon, onPanel(holder.starredNameIcon));

                                holder.starredName.setText(nameName);

                                adapter.getItemsList().clear();
                                List<FileMeta> allTags = AppDB.get().searchBy("@tags " + tag, SORT_BY.FILE_NAME, false);
                                adapter.getItemsList().addAll(allTags);
                                adapter.notifyDataSetChanged();

                                return false;
                            }
                        });
                    }

                    final String nameName = holder.getString(R.string.playlists) + " (" + playlists.size() + ")";
                    menu.getMenu().add(nameName).setIcon(R.drawable.glyphicons_160_playlist).setOnMenuItemClickListener(new OnMenuItemClickListener() {

                        @Override
                        public boolean onMenuItemClick(MenuItem item) {
                            AppState.get().recentTag = Playlists.L_PLAYLIST;
                            holder.starredNameIcon.setImageResource(R.drawable.glyphicons_160_playlist);
                            TintUtil.setTintImageNoAlpha(holder.starredNameIcon, onPanel(holder.starredNameIcon));
                            holder.starredName.setText(nameName);

                            adapter.getItemsList().clear();
                            adapter.getItemsList().addAll(playlists);
                            adapter.notifyDataSetChanged();

                            return false;
                        }
                    });

                    menu.show();

                }
            });
            adapter.getItemsList().clear();
            if (TxtUtils.isEmpty(AppState.get().recentTag)) {
                holder.starredNameIcon.setImageResource(R.drawable.glyphicons_13_heart);
                TintUtil.setTintImageNoAlpha(holder.starredNameIcon, onPanel(holder.starredNameIcon));

                holder.starredName.setText(STARRED);
                adapter.getItemsList().addAll(allStars);

            } else if (Playlists.L_PLAYLIST.equals(AppState.get().recentTag)) {
                final String nameName = holder.getString(R.string.playlists) + " (" + playlists.size() + ")";

                holder.starredNameIcon.setImageResource(R.drawable.glyphicons_160_playlist);
                TintUtil.setTintImageNoAlpha(holder.starredNameIcon, onPanel(holder.starredNameIcon));

                holder.starredName.setText(nameName);
                adapter.getItemsList().addAll(playlists);

            } else {

                holder.starredNameIcon.setImageResource(R.drawable.glyphicons_67_tags);
                TintUtil.setTintImageNoAlpha(holder.starredNameIcon, onPanel(holder.starredNameIcon));

                List<FileMeta> allTags = AppDB.get().searchBy("@tags " + AppState.get().recentTag, SORT_BY.FILE_NAME, false);
                adapter.getItemsList().addAll(allTags);

                holder.starredName.setText(AppState.get().recentTag + " (" + allTags.size() + ")");


            }
            adapter.notifyDataSetChanged();
            if (LibraryRows.isOn(holder.panelStars)) {
                LibraryRows.section(holder.panelStars, holder.starredName);
                LibraryRows.section(holder.panelRecent);
            }

        } else if (holderAll instanceof AuthorViewHolder) {
            AuthorViewHolder aHolder = (AuthorViewHolder) holderAll;
            final String sequence = fileMeta.getSequence().replace(",", "");
            aHolder.onBindViewHolder(aHolder, sequence);
            aHolder.parent.setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View v) {
                    if (onSeriesClickListener != null) {
                        onSeriesClickListener.onResultRecive(sequence);
                    }
                }
            });
        }

    }


    private FileMeta bindFileMetaView(final FileMetaViewHolder holder, final int position) {


        if (position >= items.size()) {
            return new FileMeta();
        }
        final FileMeta fileMeta = getItem(position);

        if (fileMeta == null) {
            return new FileMeta();
        }

        holder.title.setText(TxtUtils.formatTitle(fileMeta));

        holder.author.setText(fileMeta.getAuthor());

        if (AppState.get().isUiTextColor) {
            TintUtil.setUITextColor(holder.author, AppState.get().uiTextColor);
            TintUtil.setUITextColor(holder.series, AppState.get().uiTextColor);
        }

        if (TxtUtils.isEmpty(fileMeta.getAuthor())) {
            if (adapterType == ADAPTER_GRID) {
                holder.author.setVisibility(View.INVISIBLE);
            } else {
                holder.author.setVisibility(View.GONE);
            }
        } else {
            holder.author.setVisibility(View.VISIBLE);
        }

        if (holder.series != null && onSeriesClickListener != null) {
            String sequence = fileMeta.getSequence();
            if (TxtUtils.isNotEmpty(sequence)) {
                sequence = sequence.replace(",", "");
                holder.series.setVisibility(View.VISIBLE);
                holder.series.setText(sequence);
                holder.series.setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        if (onSeriesClickListener != null) {
                            onSeriesClickListener.onResultRecive(fileMeta.getSequence().replace(",", ""));
                        }
                    }
                });
            } else {
                holder.series.setText("");
                holder.series.setVisibility(View.GONE);
            }

        }

        holder.author.setOnClickListener(new OnClickListener() {

            @Override
            public void onClick(View v) {
                if (onAuthorClickListener != null) {
                    onAuthorClickListener.onResultRecive(fileMeta.getAuthor());
                }

            }
        });

        if (holder.tags != null) {
            if (TxtUtils.isNotEmpty(fileMeta.getTag())) {
                holder.tags.setVisibility(View.VISIBLE);
                holder.tags.removeAllViews();
                for (final String tag : StringDB.asList(fileMeta.getTag())) {
                    TextView t = new TextView(holder.tags.getContext());
                    t.setTextAppearance(R.style.textLink);
                    TxtUtils.bold(t);
                    t.setText(tag + " ");
                    t.setSingleLine();
                    t.setTextSize(12);
                    t.setGravity(Gravity.CENTER_VERTICAL);

                    TypedValue outValue = new TypedValue();
                    holder.tags.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);
                    t.setBackgroundResource(outValue.resourceId);

                    if (AppState.get().isUiTextColor) {
                        TintUtil.setUITextColor(t, AppState.get().uiTextColor);
                    }
                    t.setOnClickListener(new OnClickListener() {

                        @Override
                        public void onClick(View v) {
                            if (onTagClickListner != null) {
                                onTagClickListner.onResultRecive(tag);
                            }

                        }
                    });
                    t.setOnLongClickListener(new OnLongClickListener() {

                        @Override
                        public boolean onLongClick(View v) {

                            Dialogs.showTagsDialog((FragmentActivity) v.getContext(), new File(fileMeta.getPath()), false, new Runnable() {

                                @Override
                                public void run() {
                                    notifyDataSetChanged();
                                }
                            });

                            return true;
                        }
                    });

                    holder.tags.addView(t);
                }

            } else {
                holder.tags.setVisibility(View.GONE);
            }
        }
        if (holder.path != null) {
            if (AppState.get().isDisplayAnnotation) {
                holder.path.setText(fileMeta.getAnnotation());
                holder.path.setSingleLine(false);
                holder.path.setLines(3);
            } else {
                holder.path.setText(fileMeta.getPathTxt());
                holder.path.setSingleLine();
            }
        }

        String bookExt = fileMeta.getChild() != null ? fileMeta.getChild() : fileMeta.getExt();
        holder.browserExt.setText(bookExt);

        if (holder.size != null) {
            if (fileMeta.getPages() != null && fileMeta.getPages() != 0) {
                holder.size.setText(fileMeta.getSizeTxt() + " (" + fileMeta.getPages() + ")");
            } else {
                holder.size.setText(fileMeta.getSizeTxt());

            }
        }
        if (holder.date != null) {
            holder.date.setText(fileMeta.getDateTxt());
        }

        double recentProgress = fileMeta.getIsRecentProgress() == null ? 0 : fileMeta.getIsRecentProgress();


        if (holder.idProgressBg != null && recentProgress > 0f) {
            LOG.d("getIsRecentProgress", recentProgress);
            holder.progresLayout.setVisibility(View.VISIBLE);
            holder.idPercentText.setVisibility(View.VISIBLE);
            // The line is as wide as the row and filled by a fraction of itself, so it keeps
            // the same air on both sides whatever the screen is.
            TintUtil.setProgressLine(holder.idProgressBg,
                                     holder.idProgressBg.getResources()
                                                        .getColor(R.color.lt_grey_dima),
                                     TintUtil.color,
                                     recentProgress);
            holder.idPercentText.setText("" + Math.round(100f * recentProgress) + "%");

        } else if (holder.progresLayout != null) {
            holder.progresLayout.setVisibility(View.INVISIBLE);
            holder.idPercentText.setVisibility(View.INVISIBLE);
        }

        // A grid tile has no "20%" under its cover any more: the progress is a line on the cover
        // and the type a pill on it (DHP 2026-12-05), bound with the cover's size further down.

        // a grid tile has no heart view at all; the list rows keep theirs, hidden below
        if (holder.star != null) {
            if (fileMeta.getIsStar() == null || fileMeta.getIsStar() == false) {
                holder.star.setImageResource(R.drawable.glyphicons_9_heart_empty);
            } else {
                holder.star.setImageResource(R.drawable.glyphicons_13_heart);
            }
            TintUtil.setTintImageWithAlpha(holder.star, holder.parent.getContext() instanceof MainTabs2 ? TintUtil.getColorInDayNighth() : TintUtil.getColorInDayNighthBook());

            if (onStarClickListener != null) {
                holder.star.setContentDescription(holder.c.getString(fileMeta.getIsStar() != null && fileMeta.getIsStar() ? R.string.remove_from_favorites : R.string.add_to_favorites));
                holder.star.setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        onStarClickListener.onResultRecive(fileMeta, FileMetaAdapter.this);
                    }
                });

                holder.star.setOnLongClickListener(new OnLongClickListener() {

                    @Override
                    public boolean onLongClick(View v) {
                        Dialogs.showTagsDialog((FragmentActivity) v.getContext(), new File(fileMeta.getPath()), false, new Runnable() {

                            @Override
                            public void run() {
                                notifyDataSetChanged();
                            }
                        });
                        return true;
                    }
                });
            }
            // no heart on a book's tile: Add to / Remove from Favorites is in its long-press menu (DHP 2026-12-02)
            holder.star.setVisibility(View.GONE);
        }

        if (holder.signIcon != null) {
            holder.signIcon.setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View v) {
                    Dialogs.showTagsDialog((FragmentActivity) v.getContext(), new File(fileMeta.getPath()), false, new Runnable() {

                        @Override
                        public void run() {
                            TintUtil.setTintImageWithAlpha(holder.signIcon, TxtUtils.isEmpty(fileMeta.getTag()) ? TintUtil.COLOR_TINT_GRAY : TintUtil.color);
                        }
                    });
                }
            });
            TintUtil.setTintImageWithAlpha(holder.signIcon, TxtUtils.isEmpty(fileMeta.getTag()) ? TintUtil.COLOR_TINT_GRAY : TintUtil.color);
        }

        bindItemClickAndLongClickListeners(holder.parent, fileMeta);

        // The cover fills the corners of its card, so the card is cut to the cover's round:
        // with a round of its own it would clip the cover to that instead.
        if (holder.parent instanceof CardView) {
            ((CardView) holder.parent).setRadius(TintUtil.coverRadius());
        }

        if (adapterType == ADAPTER_GRID || adapterType == ADAPTER_COVERS) {
            if (holder.path != null) {
                holder.path.setVisibility(View.GONE);
            }
            if (holder.size != null) {
                holder.size.setVisibility(View.GONE);
            }

            int sizeDP = AppState.get().coverBigSize;
            if (tempValue == TEMP_VALUE_STAR_GRID_ITEM) {
                sizeDP = Math.max(80, AppState.get().coverSmallSize);
            }

            IMG.updateImageSizeBig(holder.imageParent, sizeDP);
            TintUtil.roundCover(holder.imageParent);

            LayoutParams lp = holder.image.getLayoutParams();


            if (AppState.get().isCropBookCovers) {
                lp.width = Dips.dpToPx(sizeDP);
                lp.height = (int) (lp.width * IMG.WIDTH_DK);
            } else {
                lp.width = LayoutParams.WRAP_CONTENT;
                lp.height = LayoutParams.WRAP_CONTENT;
            }

            // The marks on the cover (DHP 2026-12-05): type pill top left, ⋮ top right, the
            // reading state along the foot and in the lower corner. Placed on the cover's frame,
            // so with covers not cropped (FIT_CENTER) they keep to the frame, not the picture.
            if (holder.coverMarks != null) {
                final String coverPath = fileMeta.getPath();
                // a WebDAV or cloud item is not on the device: its own badge has the corner
                final boolean remote = WebDavCovers.isItem(coverPath) || (coverPath != null && coverPath.startsWith(Clouds.PREFIX_CLOUD));
                final int coverState = CoverState.of(fileMeta.getIsRecentProgress(), fileMeta.getIsRecentTime(), remote);
                holder.coverMarks.bind(coverState, CoverState.fraction(fileMeta.getIsRecentProgress()));

                // Without images the frame stays as a short strip above the title, tall enough
                // for ⋮ and the corner mark (or the WebDAV badge) one above the other, so the
                // pill and ⋮ stay in reach.
                final boolean images = AppState.get().isShowImages;
                holder.image.setVisibility(images ? View.VISIBLE : View.GONE);
                if (!images && holder.imageParent.getLayoutParams() != null) {
                    holder.imageParent.getLayoutParams().height = Dips.dpToPx(72);
                }

                CoverOverlays.fit(holder.browserExt, holder.menu, sizeDP, TxtUtils.isNotEmpty(bookExt));
                CoverOverlays.paint(holder.browserExt, holder.menu, holder.cloudImage, holder.coverMarks, false);

                // the "42% read" that was text under the cover is now said, not shown
                final String said = CoverOverlays.say(holder.c, coverState, fileMeta.getIsRecentProgress());
                holder.parent.setContentDescription(holder.getString(R.string.book) + " " + fileMeta.getAuthor() + " " + fileMeta.getTitle() + " " + fileMeta.getExt()
                                                    + (said.isEmpty() ? "" : ", " + said));
            }

        } else {
            holder.path.setVisibility(View.VISIBLE);
            holder.size.setVisibility(View.VISIBLE);

            int coverWidth = Dips.dpToPx(AppState.get().coverSmallSize);
            int coverHeight = (int) (coverWidth * IMG.WIDTH_DK);

            // The cover runs the full height of the row instead of floating in the middle of
            // it: the slot keeps the cover width and stretches to whatever height the text
            // beside it needs, so no card is left showing above or below the image.
            // The cover is cut flush into the corner of the card it fills the end of, and the
            // card's own round is what rounds it. Where there is no card to see - the black
            // theme, or borders turned off - the cover is a tile of its own and carries the
            // round on all four corners instead.
            if (holder.imageParent instanceof CardView) {
                boolean cardShows = AppState.get().isBorderAndShadow &&
                        AppState.get().appTheme != AppState.THEME_DARK_OLED;
                ((CardView) holder.imageParent).setRadius(cardShows ? 0 : TintUtil.coverRadius());
            }

            LayoutParams parentLp = IMG.updateImageSizeSmall(holder.imageParent);
            if (parentLp != null) {
                parentLp.height = LayoutParams.MATCH_PARENT;
            }
            holder.imageParent.setMinimumHeight(coverHeight);

            LayoutParams lp = holder.image.getLayoutParams();
            lp.width = coverWidth;
            lp.height = LayoutParams.MATCH_PARENT;

            // A short row is still only as tall as the cover: without a ceiling the stretched
            // image would measure itself against the whole bitmap and drag the row out with it.
            holder.image.setAdjustViewBounds(false);
            holder.image.setMaxHeight(coverHeight);
        }
        if (holder.date != null) {
            holder.date.setVisibility(View.VISIBLE);
            holder.size.setVisibility(View.VISIBLE);
            if (adapterType == ADAPTER_LIST_COMPACT) {
                holder.date.setVisibility(View.GONE);
                holder.size.setVisibility(View.GONE);
            }
        }

        if (AppState.get().isBorderAndShadow || !AppState.get().isCropBookCovers) {
            // Only the fill is cleared. setBackgroundColor would put a plain colour where the
            // card's round-rect was, and the cover - clipped to the card's outline - would come
            // out square.
            if (holder.imageParent instanceof CardView) {
                ((CardView) holder.imageParent).setCardBackgroundColor(Color.TRANSPARENT);
            } else {
                holder.imageParent.setBackgroundColor(Color.TRANSPARENT);
            }
            // LinearLayout.LayoutParams layoutParams = (LinearLayout.LayoutParams)
            // holder.imageParent.getLayoutParams();
            // layoutParams.setMargins(0, 0, 0, 0);
        }

        if (AppState.get().isCropBookCovers) {
            holder.image.setScaleType(ScaleType.CENTER_CROP);
        } else {
            holder.image.setScaleType(ScaleType.FIT_CENTER);
        }

        if (holder.layoutBootom != null) {
            boolean coversOnly = adapterType == ADAPTER_COVERS;
            holder.layoutBootom.setVisibility(coversOnly ? View.GONE : View.VISIBLE);
            if (holder.infoLayout != null) {
                holder.infoLayout.setVisibility(coversOnly ? View.GONE : View.VISIBLE);
            }
            // In covers the tile is the cover and nothing else. The card that carries the
            // title in the grid would only draw a pale edge around it, and the sheet the
            // image is backed by would show wherever the cover does not fill it.
            if (holder.parent instanceof CardView) {
                CardView card = (CardView) holder.parent;
                card.setCardBackgroundColor(coversOnly ? Color.TRANSPARENT : holder.cardColor);
                card.setCardElevation(coversOnly ? 0 : holder.cardElevation);
            }
        }

        holder.authorParent.setVisibility(View.VISIBLE);

        if (adapterType == ADAPTER_LIST || adapterType == ADAPTER_LIST_COMPACT) {
            if (AppState.get().coverSmallSize >= IMG.TWO_LINE_COVER_SIZE) {
                holder.title.setSingleLine(false);
                holder.title.setLines(2);
                holder.path.setVisibility(View.VISIBLE);
                holder.title.setTextSize(16);
            } else {
                holder.title.setSingleLine(false);
                holder.title.setLines(1);
                holder.title.setTextSize(14);
                //holder.authorParent.setVisibility(View.GONE);
                holder.path.setVisibility(View.GONE);
                holder.infoLayout.setVisibility(View.VISIBLE);
                //holder.title.setText(fileMeta.getPathTxt());
            }
        }

        if (holder.coverMarks == null) {
            // on a cover ⋮ is ink on the surface round CoverOverlays.paint gave it
            TintUtil.setTintImageWithAlpha(holder.menu, holder.parent.getContext() instanceof MainTabs2 ? TintUtil.getColorInDayNighth() : TintUtil.getColorInDayNighthBook());
        }

        if (holder.remove != null) {
            // The cross that drops a book takes the same day/night colour as the heart beside it,
            // so on a night theme it stays legible instead of sinking into the card.
            int removeColor = holder.parent.getContext() instanceof MainTabs2 ? TintUtil.getColorInDayNighth() :
                    TintUtil.getColorInDayNighthBook();
            if (holder.remove instanceof ImageView) {
                TintUtil.setTintImageWithAlpha((ImageView) holder.remove, removeColor);
            }
            holder.remove.setOnClickListener(new OnClickListener() {

                @Override
                public void onClick(View v) {
                    onDeleteClickListener.onResultRecive(fileMeta);
                }
            });

            if (onDeleteClickListener == null) {
                holder.remove.setVisibility(View.GONE);
            }
        }

        holder.menu.setOnClickListener(new OnClickListener() {

            @Override
            public void onClick(View v) {
                if (onMenuClickListener != null && fileMeta != null) {
                    onMenuClickListener.onResultRecive(fileMeta);
                }
            }

        });
        holder.parent.setOnClickListener(new OnClickListener() {

            @Override
            public void onClick(View v) {
                // while books are being selected a tap ticks instead of opening (library idea 8)
                if (toggleSelection(holder, fileMeta)) {
                    return;
                }
                onItemClickListener.onResultRecive(fileMeta);
            }
        });
        holder.parent.setOnLongClickListener(new OnLongClickListener() {

            @Override
            public boolean onLongClick(View v) {
                if (toggleSelection(holder, fileMeta)) {
                    return true;
                }
                if(onItemLongClickListener!=null) {
                    onItemLongClickListener.onResultRecive(fileMeta);
                }
                return true;
            }
        });
        if (!AppState.get().isBorderAndShadow) {
            paintRow(holder.parent, Color.TRANSPARENT);
        }
        if (AppState.get().appTheme == AppState.THEME_DARK_OLED && tempValue2 != TEMP2_RECENT_FROM_BOOK) {
            paintRow(holder.parent, Color.BLACK);
        }

        if (tempValue == TEMP_VALUE_SERIES) {
            holder.menu.setVisibility(View.GONE);
            if (holder.star != null) {
                holder.star.setVisibility(View.GONE);
            }
            if (holder.tags != null) {
                holder.tags.setVisibility(View.GONE);
            }
            holder.title.setText(TxtUtils.formatTitle(fileMeta));
        }

        if (AppState.get().isShowOnlyOriginalFileNames) {
            if (holder.path != null) {
                holder.path.setVisibility(View.INVISIBLE);
            }
            holder.author.setVisibility(View.GONE);
            if (holder.series != null) {
                holder.series.setVisibility(View.GONE);
            }
        }

        TxtUtils.setInkTextView(holder.title, holder.author, holder.path, holder.browserExt, holder.size, holder.date, holder.series, holder.idPercentText);

        // ⋮ on a cover already has its 48 dp area (CoverOverlays.fit); 45 dp would shrink it
        Apps.accessibilityButtonSize(holder.star, holder.coverMarks != null ? null : holder.menu);

        if (LibraryRows.isOn(holder.parent)) {
            LibraryRows.book(holder, adapterType == ADAPTER_GRID || adapterType == ADAPTER_COVERS,
                             adapterType == ADAPTER_COVERS, recentProgress);
        }

        // last: the tick lies over the foreground LibraryRows gave the row
        paintSelection(holder, fileMeta);

        return fileMeta;
    }

    // ---- selecting several books (DHP 2026-12-05, library idea 8: canvas.library.Selection) ----

    /** A bind with only this payload repaints the ticks and leaves the cover and the texts as they are. */
    public static final Object PAYLOAD_SELECTION = new Object();

    /** The books ticked in this list; null where nothing was ever selected. */
    private Selection selection;

    public Selection getSelection() {
        return selection;
    }

    public void setSelection(Selection selection) {
        this.selection = selection;
    }

    public ResultResponse<FileMeta> getOnMenuClickListener() {
        return onMenuClickListener;
    }

    /** Every book on screen shows its tick (or empty round) again: a selection started or ended. */
    public void repaintSelection() {
        notifyItemRangeChanged(0, getItemCount(), PAYLOAD_SELECTION);
    }

    @Override
    public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, List<Object> payloads) {
        if (!payloads.isEmpty() && onlySelection(payloads)) {
            if (holder instanceof FileMetaViewHolder) {
                paintSelection((FileMetaViewHolder) holder, getItem(position));
                return;
            }
            if (holder instanceof StarsLayoutViewHolder) {
                // the row of starred books: its own adapter repaints, the row is not built again
                // (built again it would scroll back to its start under the finger)
                final RecyclerView.Adapter<?> inner = ((StarsLayoutViewHolder) holder).recyclerView.getAdapter();
                if (inner instanceof FileMetaAdapter) {
                    ((FileMetaAdapter) inner).setSelection(selection);
                    ((FileMetaAdapter) inner).repaintSelection();
                    return;
                }
            } else {
                // folders, tags, heads: nothing of theirs changes
                return;
            }
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    /** The list this adapter fills (the selection bar keeps its last rows clear of the bar); null when none. */
    private RecyclerView attachedList;

    public RecyclerView getAttachedList() {
        return attachedList;
    }

    @Override
    public void onAttachedToRecyclerView(RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        attachedList = recyclerView;
    }

    @Override
    public void onDetachedFromRecyclerView(RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        if (attachedList == recyclerView) {
            attachedList = null;
        }
    }

    private static boolean onlySelection(List<Object> payloads) {
        for (Object p : payloads) {
            if (p != PAYLOAD_SELECTION) {
                return false;
            }
        }
        return true;
    }

    /** While selecting: ticks or unticks the book and says so (true: the tap was used). */
    private boolean toggleSelection(FileMetaViewHolder holder, FileMeta fileMeta) {
        if (selection == null || !selection.isActive() || fileMeta == null) {
            return false;
        }
        if (SelectionBar.isBook(fileMeta)) {
            selection.toggle(fileMeta.getPath());
            paintSelection(holder, fileMeta);
        }
        // a book that cannot be ticked (a cloud one) does not open in the middle of a selection
        return true;
    }

    private void paintSelection(FileMetaViewHolder holder, FileMeta fileMeta) {
        final boolean selecting = selection != null && selection.isActive() && SelectionBar.isBook(fileMeta);
        final boolean ticked = selecting && selection.isSelected(fileMeta.getPath());
        SelectionTick.paint(holder.imageParent, holder.parent, holder.coverMarks != null, selecting, ticked);
        ViewCompat.setStateDescription(holder.parent, ticked ? holder.getString(R.string.selection_selected) : null);
    }

    @Override
    public String getSectionText(int position) {
        return " " + (position + 1) + " ";
    }

    @Override
    public int getItemViewType(int position) {
        FileMeta item = getItem(position);
        if (item == null) {
            return DISPLAY_TYPE_FILE;
        }
        Integer cusType = item.getCusType();
        if (cusType == null) {
            return DISPLAY_TYPE_FILE;
        }
        return cusType;
    }

    public void setOnMenuClickListener(ResultResponse<FileMeta> onMenuClickListener) {
        this.onMenuClickListener = onMenuClickListener;
    }

    /** The WebDAV tab's: a tap on a cloud-only cover's download badge (null elsewhere: no badge button, no arrival tick). */
    private CloudCoverBadge.OnBadgeClick onCloudBadgeClickListener;

    public void setOnCloudBadgeClickListener(CloudCoverBadge.OnBadgeClick onCloudBadgeClickListener) {
        this.onCloudBadgeClickListener = onCloudBadgeClickListener;
    }

    public void setOnDeleteClickListener(ResultResponse<FileMeta> onDeleteClickListener) {
        this.onDeleteClickListener = onDeleteClickListener;
    }

    public void setOnAuthorClickListener(ResultResponse<String> onAuthorClickListener) {
        this.onAuthorClickListener = onAuthorClickListener;
    }

    public void setOnSeriesClickListener(ResultResponse<String> onSeriesClickListener) {
        this.onSeriesClickListener = onSeriesClickListener;
    }

    public void setAdapterType(int adapterType) {
        this.adapterType = adapterType;
    }

    public void setOnStarClickListener(ResultResponse2<FileMeta, FileMetaAdapter> onStarClickListener) {
        this.onStarClickListener = onStarClickListener;
    }

    public void setClearAllStarredFolders(Runnable clearAllStarredFolders) {
        this.clearAllStarredFolders = clearAllStarredFolders;
    }

    public void setClearAllStarredBooks(Runnable clearAllStarredBooks) {
        this.clearAllStarredBooks = clearAllStarredBooks;
    }

    public void setOnGridOrList(ResultResponse<ImageView> onGridOrList) {
        this.onGridOrList = onGridOrList;
    }

    public void setOnTagClickListner(ResultResponse<String> onTagClickListner) {
        this.onTagClickListner = onTagClickListner;
    }

    public class ContextViewHolder extends RecyclerView.ViewHolder {
        final Context c;
        public View parent;

        public ContextViewHolder(View itemView) {
            super(itemView);
            parent = itemView;
            c = itemView.getContext();
        }

        public String getString(int resId) {
            return c.getString(resId);
        }

    }

    public class FileMetaViewHolder extends ContextViewHolder {
        public TextView title, author, path, browserExt, size, date, series, idPercentText;
        public LinearLayout tags;
        public ImageView image, star, signIcon, menu, cloudImage;
        /** Dims the cover of a book only on the WebDAV server and shows its download (null in layouts without it). */
        public CloudCoverBadge cloudBadge;
        /** The reading state on a grid tile's cover (null in list rows: browse_item_list has none). */
        public CoverMarks coverMarks;
        public View authorParent, progresLayout, parent, remove, layoutBootom, infoLayout, idProgressBg, imageParent;
        /** What the card looks like when it carries a title, kept so covers can drop it. */
        private int cardColor;
        private float cardElevation;

        public FileMetaViewHolder(View view) {
            super(view);
            title = (TextView) view.findViewById(R.id.title1);
            author = (TextView) view.findViewById(R.id.title2);
            authorParent = view.findViewById(R.id.title2Parent);
            path = (TextView) view.findViewById(R.id.browserPath);
            tags = (LinearLayout) view.findViewById(R.id.browserTags);
            size = (TextView) view.findViewById(R.id.browserSize);
            browserExt = (TextView) view.findViewById(R.id.browserExt);
            date = (TextView) view.findViewById(R.id.browseDate);
            series = (TextView) view.findViewById(R.id.series);
            idPercentText = (TextView) view.findViewById(R.id.idPercentText);

            image = (ImageView) view.findViewById(R.id.browserItemIcon);
            cloudImage = (ImageView) view.findViewById(R.id.cloudImage);
            cloudBadge = (CloudCoverBadge) view.findViewById(R.id.cloudBadge);
            coverMarks = (CoverMarks) view.findViewById(R.id.coverMarks);
            star = (ImageView) view.findViewById(R.id.starIcon);
            //signIcon = (ImageView) view.findViewById(R.id.signIcon);
            idProgressBg = view.findViewById(R.id.idProgressBg);
            infoLayout = view.findViewById(R.id.infoLayout);
            imageParent = view.findViewById(R.id.imageParent);

            progresLayout = view.findViewById(R.id.progresLayout);
            layoutBootom = view.findViewById(R.id.layoutBootom);

            menu = (ImageView) view.findViewById(R.id.itemMenu);
            remove = view.findViewById(R.id.delete);

            parent = view;
            if (parent instanceof CardView) {
                // Read rather than assumed: the card takes its colour from the theme, and
                // on a dark one it is not white.
                cardColor = ((CardView) parent).getCardBackgroundColor().getDefaultColor();
                cardElevation = ((CardView) parent).getCardElevation();
            }


        }
    }

    public class DirectoryViewHolder extends ContextViewHolder {
        public TextView title, path, play, count;
        public ImageView image, starIcon, imageCloud;
        public View parent;
        /** The tile a folder is drawn on in a grid (null in a list row). */
        public View tile;

        public DirectoryViewHolder(View view) {
            super(view);
            tile = view.findViewById(R.id.folderTile);
            title = (TextView) view.findViewById(R.id.text1);
            count = (TextView) view.findViewById(R.id.count);
            play = (TextView) view.findViewById(R.id.play);
            path = (TextView) view.findViewById(R.id.text2);
            image = (ImageView) view.findViewById(R.id.image1);
            starIcon = (ImageView) view.findViewById(R.id.starIcon);
            imageCloud = (ImageView) view.findViewById(R.id.imageCloud);
            parent = view;
        }
    }

    public class TagViewHolder extends ContextViewHolder {
        public TextView title;
        public TextView count;
        public ImageView image;
        public View parent;

        public TagViewHolder(View view) {
            super(view);
            title = (TextView) view.findViewById(R.id.text1);
            count = (TextView) view.findViewById(R.id.count);
            image = (ImageView) view.findViewById(R.id.image1);
            parent = view;
        }
    }

    /** A mark on a section's band: white on the theme colour, or the canvas's ink2 on the page. */
    private static int onPanel(View view) {
        return LibraryRows.isOn(view) ? LibraryRows.panelMark() : Color.WHITE;
    }

    /**
     * Paints the sheet a row stands on. A card's fill has to be set through the card:
     * setBackgroundColor would put a plain colour where its round-rect is, and the cover -
     * which is clipped to the card's outline - would come out square.
     */
    private static void paintRow(View row, int color) {
        if (row instanceof CardView) {
            ((CardView) row).setCardBackgroundColor(color);
        } else if (row != null) {
            row.setBackgroundColor(color);
        }
    }

    /**
     * The colour an accent takes on a row - the heart, the remove mark, a count, a button. It
     * follows the day/night rule rather than the flat theme colour, so nothing sinks into the
     * card on a night theme.
     */
    private static int accentColor(View view) {
        return view.getContext() instanceof MainTabs2 ? TintUtil.getColorInDayNighth() :
                TintUtil.getColorInDayNighthBook();
    }

    /** Fills a count badge in the row's accent, with a number legible against it. */
    /**
     * A folder in a grid: its tile has the width and the 2:3 shape of a book's cover in the same
     * grid, the folder mark stands centred in it at a fixed size, and a folder's own cover (the
     * preview) fills it.
     */
    private void layOutFolderTile(DirectoryViewHolder holder, boolean cover) {
        int sizeDP = AppState.get().coverBigSize;
        if (tempValue == TEMP_VALUE_STAR_GRID_ITEM) {
            sizeDP = Math.max(80, AppState.get().coverSmallSize);
        }
        IMG.updateImageSizeBig(holder.tile, sizeDP);
        holder.tile.setPadding(0, 0, 0, 0);
        final ViewGroup.LayoutParams lp = holder.image.getLayoutParams();
        if (cover) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            holder.image.setScaleType(ScaleType.CENTER_CROP);
        } else {
            lp.width = Dips.dpToPx(Math.max(40, sizeDP * 2 / 5));
            lp.height = lp.width;
            holder.image.setScaleType(ScaleType.FIT_CENTER);
        }
        holder.image.setLayoutParams(lp);
        if (holder.tile instanceof CardView) {
            ((CardView) holder.tile).setRadius(TintUtil.coverRadius());
            // a soft panel behind the mark; the canvas look swaps in its own surface
            ((CardView) holder.tile).setCardBackgroundColor(0x22888888);
        }
        holder.title.setLines(2);
        holder.title.setMaxLines(2);
        holder.title.setEllipsize(TextUtils.TruncateAt.END);
    }

    /**
     * A folder in a list: its mark stands in a box as wide as a book's cover column, so folder
     * and book rows start their text at the same place.
     */
    private static void alignFolderRow(DirectoryViewHolder holder) {
        final View box = (View) holder.image.getParent();
        final ViewGroup.LayoutParams boxLp = box.getLayoutParams();
        if (boxLp != null) {
            boxLp.width = Dips.dpToPx(AppState.get().coverSmallSize);
            box.setLayoutParams(boxLp);
        }
        final ViewGroup.LayoutParams lp = holder.image.getLayoutParams();
        if (lp != null && holder.image.getScaleType() == ScaleType.FIT_CENTER) {
            lp.width = Dips.dpToPx(40);
            lp.height = lp.width;
            holder.image.setLayoutParams(lp);
        }
    }

    private static void bindCountBadge(TextView badge, CharSequence value) {
        if (badge == null) {
            return;
        }
        if (TxtUtils.isEmpty(value == null ? null : value.toString())) {
            badge.setVisibility(View.GONE);
            return;
        }
        int accent = accentColor(badge);
        badge.setVisibility(View.VISIBLE);
        badge.setText(value);
        badge.setTextColor(MagicHelper.isColorDark(accent) ? Color.WHITE : Color.BLACK);
        TintUtil.setBadge(badge, accent);
    }

    public class NameDividerViewHolder extends ContextViewHolder {
        public TextView title;
        public ImageView image;
        public View parent;

        public NameDividerViewHolder(View view) {
            super(view);
            title = (TextView) view.findViewById(R.id.text1);
            image = (ImageView) view.findViewById(R.id.image1);
            parent = view;
        }
    }

    public class StarsLayoutViewHolder extends ContextViewHolder {
        public RecyclerView recyclerView;
        public TextView clearAllRecent, clearAllStars, starredName, recentName;
        public View panelStars, panelRecent;
        public ImageView starredNameIcon;

        public StarsLayoutViewHolder(View view) {
            super(view);
            recyclerView = (RecyclerView) view.findViewById(R.id.recyclerViewStars);
            starredName = (TextView) view.findViewById(R.id.starredName);
            starredNameIcon = (ImageView) view.findViewById(R.id.starredNameIcon);
            recentName = (TextView) view.findViewById(R.id.recentName);
            panelStars = view.findViewById(R.id.panelStars);
            panelRecent = view.findViewById(R.id.panelRecent);
        }
    }

    public class StarsTitleViewHolder extends ContextViewHolder {
        public TextView clearAllFolders, clearAllBooks;
        public View parent;
        public ImageView onGridList;

        public StarsTitleViewHolder(View view) {
            super(view);
            clearAllFolders = (TextView) view.findViewById(R.id.clearAllFolders);
            clearAllBooks = (TextView) view.findViewById(R.id.clearAllBooks);
            onGridList = (ImageView) view.findViewById(R.id.onGridList);
            parent = view.findViewById(R.id.parent);
        }
    }

    public class NoneHolder extends ContextViewHolder {

        public NoneHolder(View view) {
            super(view);
        }
    }

}