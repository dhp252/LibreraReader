package com.foobnix.model;

import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.MyMath;
import com.foobnix.android.utils.Objects;
import com.foobnix.pdf.info.Urls;
import com.foobnix.sys.TempHolder;

import org.ebookdroid.core.PageIndex;
import org.ebookdroid.core.events.CurrentPageListener;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class AppBook implements CurrentPageListener {
    public static int LOCK_NONE = 0;
    public static int LOCK_YES = 1;
    public static int LOCK_NOT = 2;


    @Objects.IgnoreCalculateHashCode
    public transient String path;

    public int z = 100;//z
    public boolean sp = false;//split pages
    public volatile boolean cp = false; //crop pages (read by the decode thread)
    public boolean dp = false; //double pages normal
    public boolean dc = false; //double pages cover
    public int lk = LOCK_NONE;
    public float x; //offsetX
    public float y; //offsetY
    public int s = AppState.get().autoScrollSpeed; //speed
    public int d = 0;//delta

    public float p; //percent
    public String pt; //page text at p, restores the position after re-layout (font size change, other device)
    public long t;//time
    public String ln;
    public String dv; //the device that last moved the position, named when another device follows it

    /**
     * The page reached by following another device, still that device's read (event-sync E9), or the
     * page opened or come back to ({@link #keepTime}): showing it does not date the record.
     */
    private transient int followedPage;

    /**
     * When a page of each book (by file name) was shown here last since the app started, a read or
     * not. Not a field: a record is loaded anew many times while the app runs.
     */
    private static final Map<String, Long> SHOWN = new ConcurrentHashMap<>();

    public boolean rtl = Urls.isRtl();

    @Override
    public int hashCode() {
        final String s = "" + path + z + sp + cp + dp + dc + lk + (int) (x * 100) + (int) (y * 100) + this.s + d + p + pt + ln + rtl;
        LOG.d("hashCode-appbook", s);
        return s.hashCode();
    }

    public AppBook() {
    }

    public AppBook(final String path) {
        this.path = path;
        this.rtl = AppState.get().isRTLByDefault;
    }

    public void updateFromAppState() {
        cp = AppSP.get().isCrop;
        dp = AppSP.get().isDouble;
        sp = AppSP.get().isCut;
        dc = AppSP.get().isDoubleCoverAlone;
        d = TempHolder.get().pageDelta;
        s = AppState.get().autoScrollSpeed;
        rtl = AppSP.get().isRTL;
        setLock(AppSP.get().isLocked);
    }

    public void setLock(Boolean lock) {
        if (lock == null) {
            this.lk = LOCK_NONE;
        } else {
            this.lk = lock ? LOCK_YES : LOCK_NOT;
        }
    }

    public boolean getLock(boolean isTextFormat, boolean lockedByDefault) {
        if (lk == LOCK_NONE) {
            return isTextFormat || lockedByDefault;
        }
        return lk == LOCK_YES;
    }


    public void currentPageChanged(int page, int pages) {
        if (page <= 0 || pages <= 0) {
            //if (LOG.isEnable) {
            //    throw new RuntimeException("Error!!! " + page + " : " + pages);
            //}
            LOG.d("currentPageChanged ERROR!!!", page + " : " + pages);
            return;
        }
        float percent = MyMath.percent(page, pages);
        if (percent != p) {
            pt = null; //text of the old page, DocumentController.saveCurrentPageAsync() sets the new one
        }
        this.p = percent;
        SHOWN.put(fileName(), System.currentTimeMillis());
        LOG.d("currentPageChanged", page, pages, p);
        if (page != followedPage) {
            followedPage = 0;
            t = System.currentTimeMillis();
            dv = android.os.Build.MODEL;
        }
        if (page == pages) {
            LOG.d("currentPageChanged listHash", page, pages, p);
            TempHolder.listHash++;
        }

    }


    /**
     * Takes another device's newer read of this book, shown at {@code page}: that page keeps the
     * read's time, so it does not go back to the other device as a newer read of this one.
     */
    public void follow(AppBook other, int page) {
        p = other.p;
        pt = other.pt;
        t = other.t;
        dv = other.dv;
        followedPage = page;
    }

    /**
     * The page the book opened at ({@code OpenPositions}), or came back on screen at: showing it is
     * not a read of this device, so it keeps the time of the read the book was left with. Another
     * page dates the record.
     */
    public void keepTime(int page) {
        followedPage = page;
    }

    /** The book opens anew: what an earlier reader left of {@link #keepTime} or {@link #follow} no longer holds. */
    public void opened() {
        followedPage = 0;
    }

    /**
     * Whether showing the page on screen did not date the record (opened at, come back to, or
     * followed): its time is that of an earlier read, here or on another device.
     */
    public boolean isTimeKept() {
        return followedPage != 0;
    }

    /** The record goes by the book's file name, its path or the bare name in {@link #path}. */
    private String fileName() {
        return path == null ? "" : new File(path).getName();
    }

    /** When the book was read last, on any device, or lay open here since the app started, a page turned or not. */
    public long lastRead() {
        final Long shown = SHOWN.get(fileName());
        return shown == null ? t : Math.max(t, shown);
    }

    public PageIndex getCurrentPage(int pages) {
        if (pages <= 0) {
            //throw new RuntimeException("Error!!! " + pages);
            return new PageIndex(0,0);
        }
        if (this.p > 2) {//old import support
            LOG.d("AppBook-getCurrentPage old", p, pages);

        }

        int p = Math.round(pages * this.p);
        if (p > 0) {
            p = p - 1;
        }
        LOG.d("AppBook-getCurrentPage", p, this.p, pages);

        return new PageIndex(p, p);
    }

    public float getZoom() {
        return z / 100.0f;
    }

    public void setZoom(final float zoom) {
        this.z = Math.round(zoom * 100);
    }


    public static class Diff {

        private static final short D_SplitPages = 0x0001 << 1;
        private static final short D_AnimationType = 0x0001 << 3;
        private static final short D_CropPages = 0x0001 << 4;
        private static final short D_NightMode = 0x0001 << 5;

        private static final short D_Effects = D_NightMode;

        private short mask;
        private final boolean firstTime;

        public Diff(final AppBook olds, final AppBook news) {
            firstTime = olds == null;
            if (firstTime) {
                mask = (short) 0xFFFF;
            } else if (news != null) {
                if (olds.sp != news.sp) {
                    mask |= D_SplitPages;
                }
                if (olds.cp != news.cp) {
                    mask |= D_CropPages;
                }

            }
        }

        public boolean isFirstTime() {
            return firstTime;
        }

        public boolean isSplitPagesChanged() {
            return 0 != (mask & D_SplitPages);
        }

        public boolean isAnimationTypeChanged() {
            return 0 != (mask & D_AnimationType);
        }

        public boolean isCropPagesChanged() {
            return 0 != (mask & D_CropPages);
        }

        public boolean isEffectsChanged() {
            return 0 != (mask & (D_Effects));
        }
    }
}
