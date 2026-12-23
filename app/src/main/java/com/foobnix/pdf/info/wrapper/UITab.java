package com.foobnix.pdf.info.wrapper;

import com.foobnix.YggdrasilApp;
import com.foobnix.android.utils.LOG;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.stats.StatsFragment2;
import com.foobnix.ui2.fragment.BookmarksFragment2;
import com.foobnix.ui2.fragment.BrowseFragment2;
import com.foobnix.ui2.fragment.FavoritesFragment2;
import com.foobnix.ui2.fragment.GoogleDriveFragment2;
import com.foobnix.ui2.fragment.OpdsFragment2;
import com.foobnix.ui2.fragment.PrefFragment2;
import com.foobnix.ui2.fragment.RecentFragment2;
import com.foobnix.ui2.fragment.SearchFragment2;
import com.foobnix.ui2.fragment.UIFragment;
import com.foobnix.ui2.fragment.WebDavFragment2;
import com.foobnix.webdav.WebDav;

import java.util.ArrayList;
import java.util.List;

public enum UITab {

    SearchFragment(0, SearchFragment2.PAIR.first, SearchFragment2.PAIR.second, SearchFragment2.class, true), //
    BrowseFragment(1, BrowseFragment2.PAIR.first, BrowseFragment2.PAIR.second, BrowseFragment2.class, true), //
    RecentFragment(2, RecentFragment2.PAIR.first, RecentFragment2.PAIR.second, RecentFragment2.class, true), //
    StarsFragment(3, FavoritesFragment2.PAIR.first, FavoritesFragment2.PAIR.second, FavoritesFragment2.class, true), //
    BookmarksFragment(4, BookmarksFragment2.PAIR.first, BookmarksFragment2.PAIR.second, BookmarksFragment2.class, true), //
    OpdsFragment(5, OpdsFragment2.PAIR.first, OpdsFragment2.PAIR.second, OpdsFragment2.class, true), //
    PrefFragment(6, PrefFragment2.PAIR.first, PrefFragment2.PAIR.second, PrefFragment2.class, true), //
    //CloudsFragment(7, CloudsFragment2.PAIR.first, CloudsFragment2.PAIR.second, CloudsFragment2.class, true), //
    GoogleDrive2Fragment(7, GoogleDriveFragment2.PAIR.first, GoogleDriveFragment2.PAIR.second, GoogleDriveFragment2.class, true), //
    WebDavFragment(8, WebDavFragment2.PAIR.first, WebDavFragment2.PAIR.second, WebDavFragment2.class, true), //
    StatsFragment(9, StatsFragment2.PAIR.first, StatsFragment2.PAIR.second, StatsFragment2.class, true); //

    public int index;
    private int name;
    private int icon;
    private Class<? extends UIFragment> clazz;
    private boolean isVisible;

    private UITab(int index, int name, int icon, Class<? extends UIFragment> clazz, boolean isVisible) {
        this.index = index;
        this.name = name;
        this.icon = icon;
        this.clazz = clazz;
        this.isVisible = isVisible;
    }

    public int getIndex() {
        return index;
    }

    public int getName() {
        return name;
    }

    public int getIcon() {
        return icon;
    }

    public Class<? extends UIFragment> getClazz() {
        return clazz;
    }

    public static UITab getByIndex(int index) {
        for (UITab tab : values()) {
            if (tab.index == index) {
                return tab;
            }
        }
        return SearchFragment;
    }

    public static List<UITab> getOrdered() {
        synchronized (AppState.get().tabsOrder9) {
            String input = AppState.get().tabsOrder9;
            LOG.d("getOrdered", input);
            List<UITab> list = new ArrayList<UITab>();
            for (String pair : input.split(",")) {
                String[] tab = pair.split("#");
                int id = Integer.valueOf(tab[0]);
                boolean isVisible = tab[1].equals("1");
                UITab byIndex = getByIndex(id);
                byIndex.setVisible(isVisible);
                list.add(byIndex);
            }
            // tabs added since the order was saved (WebDAV, Statistics) come last, hidden
            for (UITab tab : values()) {
                if (!list.contains(tab)) {
                    tab.setVisible(false);
                    list.add(tab);
                }
            }
            return list;
        }
    }

    public static int getCurrentTabIndex(UITab tab) {
        List<UITab> ordered = getOrdered();
        int count = -1;
        for (int i = 0; i < ordered.size(); i++) {
            // as the tab bar is built (MainTabs2): a tab switched on in the order but not
            // shown (WebDAV with the sync off) has no page
            if (ordered.get(i).isVisible()) {
                count++;
            }
            if (ordered.get(i) == tab) {
                return count;
            }
        }
        return 0;

    }

    /** Shows a tab in the saved order (the caller restarts the main screen to see it). */
    public static void show(UITab tab) {
        synchronized (AppState.get().tabsOrder9) {
            String order = AppState.get().tabsOrder9;
            if (order.contains(tab.index + "#1")) {
                return;
            }
            if (order.contains(tab.index + "#0")) {
                order = order.replace(tab.index + "#0", tab.index + "#1");
            } else {
                order = order + "," + tab.index + "#1";
            }
            AppState.get().tabsOrder9 = order;
        }
    }

    public static boolean isShowRecent() {
        synchronized (AppState.get().tabsOrder9) {
            return AppState.get().tabsOrder9.contains(UITab.RecentFragment.index + "#1");
        }
    }

    public static boolean isShowLibrary() {
        synchronized (AppState.get().tabsOrder9) {
            return AppState.get().tabsOrder9.contains(UITab.SearchFragment.index + "#1");
        }
    }

    public static boolean isShowPreferences() {
        synchronized (AppState.get().tabsOrder9) {
            return AppState.get().tabsOrder9.contains(UITab.PrefFragment.index + "#1");
        }
    }

    public static boolean isShowCloudsPreferences() {
        synchronized (AppState.get().tabsOrder9) {
            return AppState.get().tabsOrder9.contains(UITab.GoogleDrive2Fragment.index + "#1");
        }
    }

    public boolean isVisible() {
//        if (this == UITab.GoogleDrive2Fragment) {
//            return false;
//        }
//        if (AppsConfig.IS_FDROID && (this == UITab.OpdsFragment)) {
//            return false;
//        }
        if (AppsConfig.IS_FDROID && (this == UITab.GoogleDrive2Fragment)) {
            return false;
        }
        // the order is synced: a device without WebDAV sync does not get the tab
        if (this == UITab.WebDavFragment && !WebDav.isEnabled(YggdrasilApp.context)) {
            return false;
        }
        return isVisible;
    }

    public void setVisible(boolean isVisible) {
        this.isVisible = isVisible;
    }

}
