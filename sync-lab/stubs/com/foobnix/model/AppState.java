package com.foobnix.model;
import com.foobnix.android.utils.IO;
import com.foobnix.android.utils.Objects;
import android.content.Context;
/** A few settings of each kind, stored and loaded the way the app's AppState is (its hash decides a write). */
public class AppState {
    private static AppState instance = new AppState();
    public static AppState get() { return instance; }
    public int tintThemeColor = 1;
    public boolean isTintForest2 = true;
    public int fontSizeSp = 20;
    public boolean isShowPanel = true;
    public String readColor = "white";
    public int autoScrollSpeed = 120;
    public boolean isRTLByDefault = false;
    public transient boolean isLoaded, isAutoScroll, isAlwaysOpenOnPage1, isShowOnlyAvailabeBooks, isEnableTextReplacement;
    public transient boolean isShowFastBookmarks = true;
    public transient String fromLang = "", toLang = "";
    private transient int hash;
    public void defaults(Context c) { }
    public boolean loadInit(Context c) { return true; }
    public void load(Context c) { IO.readObj(AppProfile.syncState, this); hash = Objects.hashCode(this, false); }
    public void save(Context c) {
        final int now = Objects.hashCode(this, false);
        if (now != hash) { hash = now; IO.writeObj(AppProfile.syncState, this); }
    }
}
