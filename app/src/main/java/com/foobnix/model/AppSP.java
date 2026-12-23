package com.foobnix.model;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.Objects;
import com.foobnix.pdf.info.Android6;
import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.pdf.info.Urls;

import java.io.File;

public class AppSP {

    private static AppSP instance = new AppSP();
    public String lastBookPath;

    public int lastBookPage = 0;
    public int lastBookPageCount = 0;
    public int tempBookPage = 0;
    public volatile int lastBookParagraph = 0;
    public String lastBookTitle;
    public int lastBookWidth = 0;
    public int lastBookHeight = 0;
    public int lastFontSize = 0;
    public String lastBookLang = "";
    public boolean isLocked = false;
    public boolean isFirstTimeVertical = true;
    public boolean isFirstTimeHorizontal = true;

    public int readingMode = AppState.READING_MODE_BOOK;
    public long syncTime;
    public int syncTimeStatus;
    public String hypenLang = null;
    public boolean isCut = false;
    public boolean isDouble = false;
    public boolean isRTL = Urls.isRtl();
    public boolean isDoubleCoverAlone = false;
    public boolean isCrop = false;
    public boolean isCropSymetry = false;
    public boolean isSmartReflow = false;
    public boolean isEnableSync;
    public String syncRootID;

    public String currentProfile = "";
    public String rootPath1 = getRootDir();
    /** The old default folders ({@link OldNames#FOLDER}) were looked at once: renamed, or kept (StorageSetup). */
    public boolean storageMigrated = false;
    /**
     * The current profile was picked by the app (a first run, a reinstall) and held no data then,
     * not chosen by the user: when a profile with data shows up later (a WebDAV sync brought it,
     * the storage became readable), the next start opens that one instead.
     */
    public boolean autoProfile = false;
    /**
     * The profile the reader was offered in place of this one and said no to
     * ({@link ProfileOffer}): not offered again.
     */
    public String profileOfferDeclined = "";
    /**
     * The profile the reader chose themself (made it or switched to it in Preferences &gt;
     * Profile, or took a {@link ProfileOffer}); "" while the app picked the one in use. A chosen
     * profile is never offered away from.
     */
    public String profileChosen = "";

    // Eye mode (F-010): on this device only (D-91)
    public boolean eyeExplained = false;
    public boolean eyePauseAway = true;
    public boolean eyePauseTts = false;
    public boolean eyeScreen = true;
    public boolean eyeLongBlink = true;
    public boolean eyeGazeTurn = true;
    public boolean eyeGazeScroll = true;
    /** Gaze calibrations per display rotation, JSON {"r0": GazeModel, ...} (F-010 M3). */
    public String eyeCalibration = "";
    public boolean eyePreview = false;
    public boolean eyeTrace = false;

    transient SharedPreferences sp;

    public long interstitialLoadAdTime = 0;
    public long interstitialAdShowTime = 0;

    public long rewardedAdLoadedTime = 0;
    public long rewardShowTime = 0;


    public static AppSP get() {
        return instance;
    }

    public void init(Context c) {
        sp = c.getSharedPreferences("AppTemp", Context.MODE_PRIVATE);
        load(c);
        if (readingMode > AppState.READING_MODE_SELECT_MODE) {
            // 7 handed the book to another app, a mode that is gone: back to the one before it
            readingMode = sp.getInt(OldNames.MODE_BEFORE_7, AppState.READING_MODE_BOOK);
        }
        if (!currentProfile.isEmpty() && !sp.contains("rootPath1")) {
            // saved before the root was: it was the old default folder, renamed by migrateOnce
            rootPath1 = StorageSetup.oldRoot().getPath();
        }
        getRootPath(c);
        if (Android6.canWrite(c) && !isTempRoot(c)) {
            StorageSetup.migrateOnce(c, this);
        }
    }

    /**
     * The folder used while the app may not write to the storage: private to the app, so nothing
     * there survives a reinstall. Left as soon as the permission is granted ({@link #getRootPath}).
     */
    public String getTempDir(Context c){
        return new File(c.getExternalFilesDir(null), "Demo").toString();
    }

    /** The default root of a new install: {@code <storage>/Yggdrasil}. */
    public String getRootDir(){
        return new File(Environment.getExternalStorageDirectory(), StoragePaths.NEW_NAME).toString();
    }

    /** The name of the profile a new install starts with. */
    public static String defaultProfile() {
        return AppsConfig.IS_LOG ? "BETA" : StoragePaths.NEW_NAME;
    }

    public File getTempDownloadBooks(Context c){
        return new File(c.getExternalFilesDir(null), "TempDownloads");
    }

    /** True while the app works in its private folder because it could not write to the storage. */
    public boolean isTempRoot(Context c) {
        return rootPath1 != null && rootPath1.equals(getTempDir(c));
    }

    /**
     * The root folder. With no saved profile (a first run, also after a reinstall) the profiles
     * already on the device are used ({@link StorageSetup#findExisting}, one with data first); only
     * when there are none does an empty default profile start in {@code Yggdrasil/}. While the
     * profile is one the app picked without data ({@link #autoProfile}), each start looks again. Nothing is downloaded. Without
     * the storage permission the app's private folder stands in until the permission is granted:
     * then the choice is made again, on the next call.
     */
    public String getRootPath(Context c){
        LOG.d("rootPath2","getRootPath-1",rootPath1, currentProfile);
        if (!instance.currentProfile.isEmpty() && instance.isTempRoot(c) && Android6.canWrite(c)) {
            LOG.d("rootPath2", "storage permission granted: choose the profile again");
            instance.currentProfile = "";
        }
        if (!instance.currentProfile.isEmpty() && instance.autoProfile && !autoChecked
                && Android6.canWrite(c) && !instance.isTempRoot(c)) {
            // once per start, before the profile is set up: an empty profile the app made is
            // left for one that holds data (never deleted)
            autoChecked = true;
            final StorageSetup.Choice found = find();
            if (found != null && found.hasData && !found.same(instance.rootPath1, instance.currentProfile)) {
                LOG.d("rootPath2", "auto profile left for one with data", found.root, found.profile);
                instance.rootPath1 = found.root;
                instance.currentProfile = found.profile;
                instance.autoProfile = false;
                if (sp != null) {
                    save();
                }
            } else if (found != null && found.hasData) {
                instance.autoProfile = false;
                if (sp != null) {
                    save();
                }
            }
        }
        if(instance.currentProfile.isEmpty()) {
            if (!Android6.canWrite(c)) {
                instance.rootPath1 = getTempDir(c);
                instance.currentProfile = defaultProfile();
                instance.autoProfile = true;
            } else {
                final StorageSetup.Choice found = find();
                if (found != null) {
                    instance.rootPath1 = found.root;
                    instance.currentProfile = found.profile;
                    instance.autoProfile = !found.hasData;
                } else {
                    instance.rootPath1 = getRootDir();
                    instance.currentProfile = defaultProfile();
                    instance.autoProfile = true;
                }
                autoChecked = true;
            }
            if (sp != null) {
                save();
            }
        }
        LOG.d("rootPath2","getRootPath-2",rootPath1, currentProfile);
        return instance.rootPath1;
    }

    /** {@link #getRootPath} looked for a better profile than the one the app picked, this start. */
    private static boolean autoChecked = false;

    private static StorageSetup.Choice find() {
        try {
            return StorageSetup.findExisting();
        } catch (Exception e) {
            LOG.e(e);
            return null;
        }
    }

    public void load(Context c) {
        Objects.loadFromSp(instance, sp);
    }

    public void save() {
        Objects.saveToSP(instance, sp);
        LOG.d("rootPath2","save-1",rootPath1, currentProfile);
        LOG.d("rootPath2","save-2",get().rootPath1, get().currentProfile);

    }

}
