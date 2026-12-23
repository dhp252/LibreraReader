package org.ebookdroid.common.settings.books;

import com.foobnix.android.utils.IO;
import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.Objects;
import com.foobnix.android.utils.TxtUtils;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppBook;
import com.foobnix.model.AppProfile;
import com.foobnix.model.ProfileMigration;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.ui2.AppDB;

import org.yggdrasil.LinkedJSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SharedBooks {


    public static void updateProgress(List<FileMeta> list1, boolean updateTime, int limit) {
        // The limit is kept in the signature for callers that still pass one, but every book
        // is refreshed now: the files behind it are read once for the whole list rather than
        // once per book, so the cut that used to pay for itself no longer buys anything - and
        // a book below it was left showing whatever the database happened to hold.
        final List<FileMeta> list = list1;

        long a = System.currentTimeMillis();
        preloadAll();

        // Only the books whose bar has actually moved are written back: the whole shelf was
        // being rewritten row by row on every refresh, for a handful of changes at most.
        final List<FileMeta> changed = new ArrayList<>();
        for (FileMeta meta : list) {
            try {
                AppBook book = SharedBooks.load(meta.getPath());
                final Float was = meta.getIsRecentProgress();
                final Long wasTime = meta.getIsRecentTime();
                meta.setIsRecentProgress(book.p);
                if (updateTime) {
                    meta.setIsRecentTime(book.t);
                }
                if (was == null || was != book.p || (updateTime && (wasTime == null || wasTime != book.t))) {
                    changed.add(meta);
                }
            } catch (Exception e) {
                LOG.e(e);
            }
        }
        AppDB.get().updateAll(changed);
        long b = System.currentTimeMillis() - a;
        LOG.d("updateProgress-time:", list.size(), changed.size(), b / 1000.0);
    }

    public static Map<String, AppBook> cache = new ConcurrentHashMap<>();

    /**
     * How far ahead of this device's clock another device's timestamp may be before it is
     * treated as wrong. Devices merge by "whose record is newest", so one with its clock set
     * years forward would otherwise win every book for good, and no amount of reading here
     * would ever take a position back.
     */
    public static final long CLOCK_TOLERANCE = 24L * 60 * 60 * 1000;

    /**
     * Which of a book's records across devices carries the position: the newest of them,
     * passing over any stamped further ahead than {@link #CLOCK_TOLERANCE}. Returns -1 when
     * there is nothing to choose from - every record was in the future, or there were none.
     */
    public static int newestRecord(long[] times, long now) {
        int newest = -1;
        for (int i = 0; i < times.length; i++) {
            if (times[i] > now + CLOCK_TOLERANCE) {
                continue;
            }
            if (newest == -1 || times[i] >= times[newest]) {
                newest = i;
            }
        }
        return newest;
    }

    /** The content last written for each book, so an unchanged book is not written again. */
    public static final Map<String, Integer> written = new ConcurrentHashMap<>();

    /**
     * Whether this book has changed since it was last written. One book's write used to be
     * skipped because a different book had just been written with the same content: the last
     * hash was held in a single slot shared by every book, rather than one apiece.
     */
    public static boolean hasChanged(String key, int hash) {
        final Integer previous = written.get(key);
        if (previous != null && previous == hash) {
            return false;
        }
        written.put(key, hash);
        return true;
    }

    /** When each progress file was last read, so an unchanged one is not read again. */
    private static final Map<String, Long> lastRead = new ConcurrentHashMap<>();

    /**
     * How this device shows each book (zoom, offsets, page lock, double pages, scroll speed): its
     * own, in the hidden device folder, laid over the record every device shares, which carries
     * the position (.agents/planning/unified-sync-design.md, D7).
     */
    static final String VIEW_JSON = "app-Progress-view.json";
    private static final String[] VIEW_FIELDS = {"z", "sp", "dp", "dc", "lk", "x", "y", "s", "d"};
    private static LinkedJSONObject views;
    private static File viewsFile;

    private static synchronized LinkedJSONObject views() {
        final File file = new File(new File(AppProfile.SYNC_FOLDER_PROFILE, ProfileMigration.DEVICE_FOLDER), VIEW_JSON);
        if (views == null || !file.equals(viewsFile)) {
            views = IO.readJsonObject(file);
            viewsFile = file;
        }
        return views;
    }

    private static void applyView(String key, AppBook book) {
        if (book == null || AppProfile.SYNC_FOLDER_PROFILE == null) {
            return;
        }
        try {
            final LinkedJSONObject all = views();
            if (!all.has(key)) {
                return;
            }
            final LinkedJSONObject view = all.getJSONObject(key);
            final LinkedJSONObject shared = Objects.toJSONObject(book);
            for (String field : VIEW_FIELDS) {
                if (view.has(field)) {
                    shared.put(field, view.get(field));
                }
            }
            Objects.loadFromJson(book, shared);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    private static synchronized void keepView(String key, LinkedJSONObject record) {
        if (AppProfile.SYNC_FOLDER_PROFILE == null) {
            return;
        }
        try {
            final LinkedJSONObject view = new LinkedJSONObject();
            for (String field : VIEW_FIELDS) {
                if (record.has(field)) {
                    view.put(field, record.get(field));
                }
            }
            final LinkedJSONObject all = views();
            all.put(key, view);
            IO.writeObjSync(viewsFile, all);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /**
     * Reads every device's progress file once and merges them into the cache.
     *
     * {@link #load(String)} opens and parses all of them for a single book, so refreshing a
     * list of books cost books x devices file reads - which is why callers only ever refreshed
     * the first few, and why a book below that cut kept whatever the database had. Read the
     * other way round the whole library costs one pass over each file.
     *
     * The merge is the same rule {@link #load(String)} applies: the record with the newest
     * time carries the position, and this device's own record carries it if it has one.
     */
    public static void preloadAll() {
        preloadAll(false);
    }

    public static void preloadAll(boolean force) {
        final List<File> files = AppProfile.getAllFiles(AppProfile.APP_PROGRESS_JSON);

        // Nothing has been written since the last pass, so the answer is the one already held.
        if (!force && !hasChangedOnDisk(files)) {
            LOG.d("SharedBooks-preloadAll", "unchanged", cache.size());
            return;
        }

        final Map<String, List<AppBook>> records = new HashMap<>();
        final Map<String, AppBook> ours = new HashMap<>();

        for (File file : files) {
            final boolean isThisDevice = file.equals(AppProfile.syncProgress);
            final LinkedJSONObject obj = IO.readJsonObject(file);
            for (String key : obj.keySet()) {
                final AppBook book = load(obj, key);
                if (TxtUtils.isEmpty(book.path)) {
                    continue;
                }
                List<AppBook> forKey = records.get(key);
                if (forKey == null) {
                    forKey = new ArrayList<>();
                    records.put(key, forKey);
                }
                forKey.add(book);
                if (isThisDevice) {
                    ours.put(key, book);
                }
            }
            lastRead.put(file.getPath(), file.lastModified());
        }

        for (Map.Entry<String, List<AppBook>> entry : records.entrySet()) {
            final AppBook merged = merge(entry.getValue(), ours.get(entry.getKey()));
            if (merged == null) {
                continue;
            }

            // A book just closed is written to its file on a background thread, so a pass over
            // the files can still be reading the page before it. What is already in hand wins
            // if it is the newer of the two, or the reader would watch the page they just left
            // turn back into the one before it.
            final AppBook held = cache.get(entry.getKey());
            if (held != null && held.t > merged.t) {
                continue;
            }
            applyView(entry.getKey(), merged);
            cache.put(entry.getKey(), merged);
        }
        LOG.d("SharedBooks-preloadAll", cache.size());
    }

    /**
     * The record that carries the position, out of every device's record of one book. This
     * device's own record is the one handed back where it has one, so its zoom, crop and lock
     * are kept, but the position and time come from whichever record is newest.
     */
    private static AppBook merge(List<AppBook> forKey, AppBook own) {
        final long[] times = new long[forKey.size()];
        for (int i = 0; i < times.length; i++) {
            times[i] = forKey.get(i).t;
        }
        final int newest = newestRecord(times, System.currentTimeMillis());
        if (newest == -1) {
            return null;
        }
        final AppBook best = forKey.get(newest);
        if (own == null) {
            return best;
        }
        own.p = best.p;
        own.pt = best.pt;
        own.t = Math.max(best.t, own.t);
        return own;
    }

    private static boolean hasChangedOnDisk(List<File> files) {
        if (lastRead.size() != files.size()) {
            return true;
        }
        for (File file : files) {
            final Long seen = lastRead.get(file.getPath());
            if (seen == null || seen != file.lastModified()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Writes one book's progress into the row the lists are drawn from. The files are what the
     * devices agree on, the row is only what the screen reads, and nothing refreshed the row
     * for a book outside the recent and favourite lists - so a book read and closed kept its
     * old bar in the library until the whole shelf was scanned again.
     */
    public static void syncToDb(String path) {
        if (TxtUtils.isEmpty(path)) {
            return;
        }
        try {
            final AppBook book = load(path);
            final FileMeta meta = AppDB.get().getOrCreate(path);
            meta.setIsRecentProgress(book.p);
            AppDB.get().update(meta);
            LOG.d("SharedBooks-syncToDb", path, book.p);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    public static void deleteProgress(String path) {
        cache.clear();
        for (File fileName : AppProfile.getAllFiles(AppProfile.APP_PROGRESS_JSON)) {
            LinkedJSONObject linkedJsonObject = IO.readJsonObject(fileName);
            String key = ExtUtils.getFileName(path);
            if (linkedJsonObject.has(key)) {
                linkedJsonObject.remove(key);
                IO.writeObjSync(fileName, linkedJsonObject);
                LOG.d("deleteProgress", path);
                // sent one by one: many resets at once would look like a lost file (ProfileMerge.lostMost)
                com.foobnix.webdav.SyncEvents.readingChanged();
            }
        }
    }

    public static AppBook load(String fileName) {
        LOG.d("SharedBooks-load", fileName);

        // Keyed by the name the progress files themselves are keyed by, not by the full path.
        // Saving keys by that name, so a cache keyed by path was never the one a save updated:
        // a book closed at a new page went on being read back at the old one until something
        // else cleared the cache.
        final String key = ExtUtils.getFileName(fileName);
        AppBook cached = cache.get(key);
        if (cached != null) {
            LOG.d("SharedBooks-load-from-cache", fileName);
            // The record is shared by every file of that name; the path is whose it is now.
            cached.path = fileName;
            return cached;
        }

        AppBook res = new AppBook(fileName);
        AppBook original = null;

        for (File file : AppProfile.getAllFiles(AppProfile.APP_PROGRESS_JSON)) {
            final AppBook load = load(IO.readJsonObject(file), fileName);
            if (TxtUtils.isEmpty(load.path)) {
                continue;
            }
            load.path = fileName;

            if (file.equals(AppProfile.syncProgress)) {
                original = load;
            }

            if (load.t >= res.t) {
                res = load;
            }
        }
        if (original != null) {
            original.p = res.p;
            original.pt = res.pt;
            original.t = Math.max(res.t, original.t);
            LOG.d("SharedBooks-load1 original", fileName, res.p);
            applyView(key, original);
            cache.put(key, original);
            return original;
        }

        LOG.d("SharedBooks-load1 general", fileName, res.p);
        applyView(key, res);
        cache.put(key, res);
        return res;

    }

    /**
     * The newest read of a book on any device, as the shared progress file has it now (past the
     * cache: what a sync brought), or null when it has none. Every device shares that one file, so
     * this device's own last read comes back when no other device read on since: the caller tells
     * them apart by the time of the read it knew before.
     */
    public static AppBook newestRead(String fileName) {
        final LinkedJSONObject all = IO.readJsonObject(AppProfile.syncProgress);
        return readTime(all, ExtUtils.getFileName(fileName), System.currentTimeMillis()) > 0 ? load(all, fileName) : null;
    }

    /**
     * When the book {@code key} was read last by its record in a progress file; 0 when it has none,
     * or one dated further ahead than {@link #CLOCK_TOLERANCE} (a wrong clock).
     */
    public static long readTime(LinkedJSONObject all, String key, long now) {
        final LinkedJSONObject record = all == null ? null : all.optJSONObject(key);
        final long time = record == null ? 0 : record.optLong("t", 0);
        return time > now + CLOCK_TOLERANCE ? 0 : Math.max(0, time);
    }

    /** The fields of a record that say where the book was read last, when, and on which device. */
    private static final String[] READ_FIELDS = {"p", "pt", "t", "dv"};

    /**
     * Puts the read of {@code stored} (a progress file's record) in {@code record}, which is about
     * to take its place, and leaves the rest of {@code record} as it is.
     */
    public static void keepRead(LinkedJSONObject record, LinkedJSONObject stored) {
        for (String field : READ_FIELDS) {
            record.remove(field);
            if (stored.has(field)) {
                record.put(field, stored.get(field));
            }
        }
    }

    /** The record of a book as the progress file has it now, past the cache (what a sync brought). */
    public static AppBook loadFromFile(String fileName) {
        return load(IO.readJsonObject(AppProfile.syncProgress), fileName);
    }

    private static AppBook load(LinkedJSONObject obj, String fileName) {
        AppBook bs = new AppBook(fileName);
        try {

            LOG.d("SharedBooks-load", bs.path);
            final String key = ExtUtils.getFileName(fileName);
            if (!obj.has(key)) {
                return bs;
            }
            final LinkedJSONObject rootObj = obj.getJSONObject(key);
            Objects.loadFromJson(bs, rootObj);
        } catch (Exception e) {
            LOG.e(e);
        }
        return bs;
    }

    public static void save(AppBook bs) {
        save(bs, true);
    }

    public static void saveAsync(AppBook bs) {
        save(bs, false);
    }

    private static void save(AppBook bs, boolean inThread) {
        if (bs == null) {
            LOG.d("SharedBooks-Save", "null");
            return;
        }

        if (TxtUtils.isEmpty(bs.path)) {
            LOG.d("Can't save AppBook");
            return;
        }

        if (!hasChanged(ExtUtils.getFileName(bs.path), bs.hashCode())) {
            LOG.d("SharedBooks-Save", "skip", bs.path);
            return;
        }
        LOG.d("SharedBooks-Save", "inThread " + inThread);

        try {
            if (bs.p > 1 || bs.p < 0) {
                bs.p = 0;
            }

            final String fileName = ExtUtils.getFileName(bs.path);
            final LinkedJSONObject value = Objects.toJSONObject(bs);
            final boolean timeKept = bs.isTimeKept();
            final File file = AppProfile.syncProgress;
            cache.put(fileName, bs);
            keepView(fileName, value);

            LOG.d("SharedBooks-Save", value);

            final Runnable write = () -> {
                try {
                    putRecord(file, fileName, value, timeKept);
                    com.foobnix.webdav.SyncEvents.readingChanged();
                } catch (Exception e) {
                    LOG.e(e);
                }
            };
            if (inThread) {
                IO.writeLater(write);
            } else {
                write.run();
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /**
     * Puts one book's record into a progress file, read and written in one go under the lock the
     * sync takes for its own writes: with the file read a moment earlier, what a sync brought in
     * between was written over, the reads of every other book included.
     *
     * @param timeKept showing the page did not date {@code record} ({@link AppBook#isTimeKept}): a
     *                 newer read in the file stays, or it would be lost on every device
     */
    public static void putRecord(File file, String key, LinkedJSONObject record, boolean timeKept) {
        synchronized (com.foobnix.webdav.FolderSync.LOCAL_FILES) {
            final LinkedJSONObject all = IO.readJsonObject(file);
            if (timeKept && readTime(all, key, System.currentTimeMillis()) > record.optLong("t", 0)) {
                keepRead(record, all.optJSONObject(key));
            }
            all.put(key, record);
            // Our own file is about to change, so the next pass over the files has to read it
            // again rather than trust what it read last time.
            lastRead.remove(file.getPath());
            IO.writeObjSync(file, all);
        }
    }


}
