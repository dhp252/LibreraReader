package com.foobnix.pdf.info.wrapper;
import android.app.Activity;
import com.foobnix.model.AppBook;
import org.ebookdroid.common.settings.SettingsManager;
import org.ebookdroid.common.settings.books.SharedBooks;
import java.io.File;
/**
 * A reader without a screen. {@link #saveCurrentPage} and {@link #saveCurrentPageAsync} repeat the
 * sync-relevant lines of the app's DocumentController: change them together.
 */
public class DocumentController {
    public static final String EXTRA_PERCENT = "p";
    private final Activity activity;
    private final File book;
    private final int pages;
    private int page;
    public DocumentController(Activity a, File book, int pages) { this.activity = a; this.book = book; this.pages = pages; }
    public Activity getActivity() { return activity; }
    public File getCurrentBook() { return book; }
    public int getPageCount() { return pages; }
    public int getCurentPageFirst1() { return page; }
    public int findBookmarkPage(int page, String text, String pt) { return page; }
    public void onGoToPage(int p) { page = p; saveCurrentPage(); }
    public void saveCurrentPage() {
        final AppBook bs = SettingsManager.getBookSettings();
        bs.updateFromAppState();
        final int page = getCurentPageFirst1();
        if (com.foobnix.webdav.OpenPositions.keepsTime(this, page)) {
            bs.keepTime(page);
        }
        bs.currentPageChanged(page, getPageCount());
        com.foobnix.webdav.OpenPositions.pageShown(this);
    }
    /** In the app a second after the page shows. */
    public void saveCurrentPageAsync() {
        final AppBook bs = SettingsManager.getBookSettings();
        bs.updateFromAppState();
        SharedBooks.save(bs);
    }
}
