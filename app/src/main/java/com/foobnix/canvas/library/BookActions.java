package com.foobnix.canvas.library;

import android.app.Activity;

import androidx.annotation.Nullable;

import com.foobnix.android.utils.IO;
import com.foobnix.android.utils.LOG;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppData;
import com.foobnix.model.AppProfile;
import com.foobnix.model.SimpleMeta;
import com.foobnix.model.Tags2;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.search.activity.msg.UpdateAllFragments;
import com.foobnix.ui2.AppDB;

import org.ebookdroid.common.settings.books.SharedBooks;
import org.greenrobot.eventbus.EventBus;
import org.yggdrasil.LinkedJSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The book actions that act at once and offer Undo (library idea 11), shared by the book sheet and
 * the selection bar: Reset reading progress and Remove from library. (Remove download lives with
 * the WebDAV tab, which knows the server copy; it hides the file under {@link UndoName} until the
 * bar is gone.) Main thread.
 */
public final class BookActions {

    private BookActions() {
    }

    /**
     * Forgets where the book was read up to, on every device's progress record, as the old
     * "Reset progress" did; Undo writes the records back as they were.
     */
    public static void resetProgress(final Activity a, final String path, @Nullable final Runnable changed) {
        if (path == null) {
            return;
        }
        final String key = ExtUtils.getFileName(path);
        final Map<File, Object> saved = new LinkedHashMap<>();
        try {
            for (File f : AppProfile.getAllFiles(AppProfile.APP_PROGRESS_JSON)) {
                final LinkedJSONObject o = IO.readJsonObject(f);
                if (o.has(key)) {
                    saved.put(f, o.opt(key));
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        final FileMeta meta = AppDB.get().load(path);
        final Float wasProgress = meta == null ? null : meta.getIsRecentProgress();

        SharedBooks.deleteProgress(path);
        if (meta != null) {
            // the list shows it at once, not at its next refresh
            meta.setIsRecentProgress(0f);
            AppDB.get().update(meta);
        }
        refresh(changed);

        UndoBar.show(a, a.getString(R.string.undo_progress_reset), () -> {
            for (Map.Entry<File, Object> e : saved.entrySet()) {
                try {
                    final LinkedJSONObject o = IO.readJsonObject(e.getKey());
                    o.put(key, e.getValue());
                    IO.writeObjSync(e.getKey(), o);
                } catch (Exception ex) {
                    LOG.e(ex);
                }
            }
            SharedBooks.cache.clear();
            final FileMeta m = AppDB.get().load(path);
            if (m != null) {
                m.setIsRecentProgress(wasProgress);
                AppDB.get().update(m);
            }
            refresh(changed);
        });
    }

    /**
     * Takes the book out of the library (and favourites), as the old menu did; Undo puts it back
     * with its heart.
     */
    public static void removeFromLibrary(final Activity a, final String path, @Nullable final Runnable changed) {
        final FileMeta load = path == null ? null : AppDB.get().load(path);
        if (load == null) {
            return;
        }
        final boolean wasStar = Boolean.TRUE.equals(load.getIsStar());
        final Long starTime = load.getIsStarTime();
        final Boolean wasSearch = load.getIsSearchBook();

        load.setIsSearchBook(false);
        load.setIsStar(false);
        AppDB.get().update(load);
        AppData.get().removeFavorite(load);
        AppData.get().addExclue(load.getPath());
        Tags2.updateTagsDB();
        refresh(changed);

        UndoBar.show(a, a.getString(R.string.undo_removed_from_library), () -> {
            final FileMeta m = AppDB.get().load(path);
            if (m == null) {
                return;
            }
            m.setIsSearchBook(wasSearch == null ? Boolean.TRUE : wasSearch);
            m.setIsStar(wasStar);
            AppDB.get().update(m);
            AppData.get().removeExcluded(m);
            if (wasStar) {
                AppData.get().addFavorite(new SimpleMeta(path,
                        starTime != null && starTime > 0 ? starTime : System.currentTimeMillis()));
            }
            Tags2.updateTagsDB();
            refresh(changed);
        });
    }

    /** Puts a book taken out of the library back (the old "Add to library"). */
    public static void addToLibrary(final String path, @Nullable final Runnable changed) {
        final FileMeta load = path == null ? null : AppDB.get().load(path);
        if (load != null) {
            load.setIsSearchBook(true);
            AppDB.get().update(load);
            AppData.get().removeExcluded(load);
        }
        refresh(changed);
    }

    static void refresh(@Nullable Runnable changed) {
        EventBus.getDefault().post(new UpdateAllFragments());
        if (changed != null) {
            try {
                changed.run();
            } catch (Exception e) {
                LOG.e(e);
            }
        }
    }
}
