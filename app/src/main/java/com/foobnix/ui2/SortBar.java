package com.foobnix.ui2;

import android.content.Context;
import android.view.MenuItem;
import android.widget.TextView;

import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;
import com.foobnix.pdf.info.view.MyPopupMenu;

import java.util.function.Consumer;

/**
 * The sort direction you can see (DHP 2026-12-05): the two direction rows at the end of a tab's
 * sort menu, and the short "Date ↓" label the bar shows next to the sort button.
 */
public final class SortBar {

    public static final String UP = "↑";
    public static final String DOWN = "↓";

    private SortBar() {
    }

    public static String arrow(boolean asc) {
        return asc ? UP : DOWN;
    }

    /** "Ascending" / "Descending", in the words the sort button's description already uses. */
    public static String orderName(Context c, boolean asc) {
        return c.getString(asc ? R.string.ascending : R.string.descending);
    }

    /**
     * Adds "↑ Ascending" and "↓ Descending" to the menu, the current one marked like the current
     * sort key. {@code choose} gets true for ascending; the tab turns its own flag (some are
     * kept reversed) and refreshes, as its long press does.
     */
    public static void addDirectionRows(MyPopupMenu popup, Context c, boolean asc, Consumer<Boolean> choose) {
        for (final boolean up : new boolean[]{true, false}) {
            popup.getMenu()
                 .add(arrow(up) + " " + orderName(c, up))
                 .setIconSmall(asc == up ? TintUtil.SORT_CURRENT_ICON : 0)
                 .setOnMenuItemClickListener((MenuItem item) -> {
                     choose.accept(up);
                     return false;
                 });
        }
    }

    /** Shows "Date ↓" in the bar's label and puts the whole sort in the button's description. */
    public static void showLabel(TextView label, Context c, int keyRes, boolean asc, String description) {
        if (label == null) {
            return;
        }
        label.setText(c.getString(keyRes) + " " + arrow(asc));
        label.setContentDescription(description);
    }

    /** The short name of a Library sort key. */
    public static int shortRes(AppDB.SORT_BY by) {
        switch (by) {
            case DATA:
                return R.string.sort_short_date;
            case PUBLICATION_YEAR:
                return R.string.sort_short_year;
            case SIZE:
                return R.string.sort_short_size;
            case PATH:
                return R.string.sort_short_folder;
            case FILE_NAME:
                return R.string.sort_short_name;
            case TITLE:
                return R.string.sort_short_title;
            case AUTHOR:
                return R.string.sort_short_author;
            case SERIES:
                return R.string.sort_short_series;
            case SERIES_INDEX:
                return R.string.sort_short_series_index;
            case PAGES:
                return R.string.sort_short_pages;
            case EXT:
                return R.string.sort_short_type;
            case LANGUAGE:
                return R.string.sort_short_language;
            case PUBLISHER:
                return R.string.sort_short_publisher;
            case RECENT_TIME:
                return R.string.sort_short_recent;
            default:
                return R.string.sort_short_name;
        }
    }
}
