package com.foobnix.webdav;

import com.foobnix.model.OldNames;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Two-way sync of a local folder with a folder on a WebDAV server.
 * <p>
 * WebDAV has no trash and no change feed, so the state after the last successful sync is kept on
 * the device (one record per file: local modified time and size, remote ETag and size). Comparing
 * both sides with it tells apart changed here, changed there, deleted here, deleted there and new
 * on either side. A file changed on both sides goes to the newer one.
 * <p>
 * {@link Mode#ON_DEMAND} is for books: files that are only on the server are listed but not
 * downloaded, and removing a local copy only frees the space instead of deleting the server file.
 */
public class FolderSync {

    public enum Mode {
        /** Everything is mirrored both ways, including deletions. */
        MIRROR,
        /** Server-only files stay on the server; a removed local copy does not delete them. */
        ON_DEMAND
    }

    /** What the sync needs from the server; implemented by {@link WebDavClient}. */
    public interface Remote {
        List<WebDavClient.Entry> listRecursive(String folder) throws IOException;

        WebDavClient.Entry stat(String path) throws IOException;

        void download(String path, File target) throws IOException;

        /** As {@link #download(String, File)}, stoppable and reporting how far it is; a remote that cannot do so just downloads. */
        default void download(String path, File target, WebDavClient.Cancel cancel, WebDavClient.Progress progress) throws IOException {
            download(path, target);
        }

        /** {@code ifMatch} of {@link #upload}: there must be no file at the path yet. */
        String NO_FILE = "";

        /**
         * @param ifMatch the ETag the server copy must still have, {@link #NO_FILE} when there must be
         *                none, null for no condition; a server copy changed in between is a
         *                {@link WebDavClient.WebDavException} with {@link WebDavClient#PRECONDITION_FAILED}
         */
        void upload(File source, String path, String ifMatch) throws IOException;

        void delete(String path) throws IOException;
    }

    /** Which files take part, by path relative to the synced folder ("profile.Yggdrasil/Pixel 8/app-Progress.json"). */
    public interface Filter {
        boolean accept(String relativePath);
    }

    /**
     * Files merged item by item when both sides changed them, instead of the newer file winning
     * (the profile's lists, {@link ProfileMerge}). A copy of each such file as it stood after the
     * last sync is kept next to the state file: the merge compares both sides with it.
     */
    public interface Merger {
        boolean handles(String relativePath);

        /** @param base the file after the last sync, null when there is no copy */
        String merge(String relativePath, String base, String local, String remote) throws Exception;

        /**
         * Whether the text is a whole file of its kind. An empty or cut-off list is never sent
         * nor merged: read as a list, it says every item was deleted.
         */
        default boolean valid(String relativePath, String text) {
            return text != null && !text.trim().isEmpty();
        }

        /**
         * Whether the file is one a reader deletes whole on purpose (a book's AI results, by
         * "Clear all AI results"). Such a file, synced before, gone from the server and changed
         * here since, is not sent back whole: what it held at the last sync goes, as it did on the
         * device that cleared it ({@link FolderSync#dropCleared}). False: a file missing on the
         * server is put back as it is here.
         */
        default boolean clearable(String relativePath) {
            return false;
        }

        /**
         * Whether {@code text}, a whole file of its kind, lacks most of what the file held at the
         * last sync, though nothing in the app removes that much at once: a fault of the program
         * that wrote it. Then nothing counts as deleted, and what both sides hold is joined.
         *
         * @param base the file after the last sync, null when there is no copy
         */
        default boolean lostMost(String relativePath, String base, String text) {
            return false;
        }
    }

    /**
     * Results the reader cleared ({@code AiClears}): a copy, here or on the server, of what was
     * written before the clear is deleted wherever it is found, and a file merged by item loses
     * the items older than the clear. Asked before anything else is decided about a file, so
     * neither the guard against mass deletion nor a copy that was never synced brings a clear back.
     */
    public interface Cleared {
        /** When the file's contents were last cleared, 0 for never (the file is synced as usual). */
        long clearedAt(String relativePath);

        /** The file's text without what is older than the clear; null when nothing is left. */
        String keep(String relativePath, String text, long clearedAt);

        /**
         * Whether a copy last written before the clear (its modified time) is gone without being
         * read; false for a file that may keep something old ({@link #keep} decides).
         */
        default boolean goneByTime(String relativePath) {
            return true;
        }

        /**
         * Changes whenever the clears change. A full sync reads every copy here once per change;
         * otherwise only the copies written or brought since the last sync.
         */
        default String signature() {
            return "";
        }
    }

    /** In the state: the clears ({@link Cleared#signature}) the last full sync checked every file against. Hidden: never a file. */
    static final String CLEARED_STATE = ".cleared";

    /** State of one file as of the last sync. */
    static class Record {
        long localModified;
        long localSize;
        String remoteTag;
        long remoteSize;

        Record(long localModified, long localSize, String remoteTag, long remoteSize) {
            this.localModified = localModified;
            this.localSize = localSize;
            this.remoteTag = remoteTag;
            this.remoteSize = remoteSize;
        }
    }

    public static class Result {
        public int uploaded;
        public int downloaded;
        public int deletedLocal;
        public int deletedRemote;
        public int conflicts;
        /** Files missing here all at once, not deleted on the server but copied back. */
        public int keptOnServer;
        /** Files missing on the server all at once, not deleted here but copied back. */
        public int keptHere;
        /** The files this run changed on the device (downloaded or merged). */
        public final Set<String> changedHere = new TreeSet<>();
        public final List<String> errors = new ArrayList<>();

        public boolean changedLocal() {
            return downloaded > 0 || deletedLocal > 0;
        }

        @Override
        public String toString() {
            return "up " + uploaded + ", down " + downloaded + ", deleted here " + deletedLocal
                    + ", deleted there " + deletedRemote + ", conflicts " + conflicts
                    + (keptOnServer + keptHere > 0 ? ", kept from mass deletion " + (keptOnServer + keptHere) : "")
                    + (errors.isEmpty() ? "" : ", errors " + errors.size());
        }
    }

    /** More deletions than this in one run, and more than half of what was synced, are not trusted. */
    static final int SAFE_DELETES = 10;

    /**
     * Held while a file merged by item ({@link Merger}) is read or replaced on the device, by the
     * sync and by the stores that write such files (MarksStore, StudyStore): neither overwrites a
     * change the other has just made (a mark erased while a sync merged the file came back).
     */
    public static final Object LOCAL_FILES = new Object();

    /**
     * Run after the sync changed a file on the device (downloaded, merged, deleted): the app's
     * caches of those files are dropped ({@code IO.invalidateCache}). Null in the JVM tests.
     */
    public static volatile Runnable afterLocalWrite;

    /** The sync state is written after this many files, and at the end of a run. */
    static final int SAVE_EVERY = 50;

    private static void wroteLocal() {
        final Runnable r = afterLocalWrite;
        if (r != null) {
            r.run();
        }
    }

    /**
     * Puts {@code temp} in the place of {@code file}: in one step where the system can, so a sync
     * listing the folder never finds the file missing (and takes it for deleted).
     */
    public static void replace(File temp, File file) throws IOException {
        if (temp.renameTo(file)) {
            return;
        }
        // systems that cannot rename over a file (Windows, in the JVM tests)
        if (file.exists() && !file.delete()) {
            throw new IOException("cannot replace " + file);
        }
        if (!temp.renameTo(file)) {
            throw new IOException("cannot write " + file);
        }
    }

    private final Remote remote;
    private final File localRoot;
    private final String remoteRoot;
    private final File stateFile;
    private final Mode mode;
    private final Filter filter;
    /** The server files (relative paths) as listed by the last {@link #sync()}, null before one. */
    private Set<String> lastRemote;
    private Set<String> lastRemoteFolders = new TreeSet<>();
    private String[] retired = new String[0];
    private Merger merger;
    private Cleared cleared;
    /** This run reads every copy here against the clears: they changed since the last full sync. */
    private boolean checkAllCleared;

    /**
     * @param remoteRoot folder on the server relative to the client root, "" for the root itself
     * @param stateFile  where the state of the last sync is kept; must be outside {@code localRoot}
     */
    public FolderSync(Remote remote, File localRoot, String remoteRoot, File stateFile, Mode mode, Filter filter) {
        this.remote = remote;
        this.localRoot = localRoot;
        this.remoteRoot = WebDavClient.trimSlashes(remoteRoot);
        this.stateFile = stateFile;
        this.mode = mode;
        this.filter = filter;
    }

    /** Deletes what the reader cleared wherever it is found ({@link Cleared}); null for none. */
    public FolderSync withCleared(Cleared cleared) {
        this.cleared = cleared;
        return this;
    }

    /** Merges the files {@code merger} handles item by item when both sides changed them. */
    public FolderSync withMerger(Merger merger) {
        this.merger = merger;
        return this;
    }

    /**
     * Folders this side no longer keeps anything in ({@code "assist/"}: their files moved
     * elsewhere, see {@code AiFolders}). A file under one that was synced before and is gone here
     * is deleted on the server by the full sync like any other, but never counts as part of a mass
     * deletion: all of them leave together on purpose, and copying them back would undo the move
     * at every sync. A copy the server changed meanwhile still comes down first.
     */
    public FolderSync withRetired(String... prefixes) {
        this.retired = prefixes == null ? new String[0] : prefixes;
        return this;
    }

    private boolean retired(String path) {
        for (String prefix : retired) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public Result sync() throws IOException {
        final Map<String, Record> state = loadState();
        final Map<String, WebDavClient.Entry> remoteFiles = new HashMap<>();
        List<WebDavClient.Entry> listed;
        boolean remoteMissing = false;
        try {
            listed = remote.listRecursive(remoteRoot);
        } catch (WebDavClient.WebDavException e) {
            if (e.code != 404) {
                throw e;
            }
            // first sync: the folder on the server is created by the first upload
            listed = new ArrayList<>();
            remoteMissing = true;
        }
        final Set<String> folders = new TreeSet<>();
        for (WebDavClient.Entry entry : listed) {
            if (entry.directory) {
                final String folder = relativeToRoot(entry.path);
                if (folder != null) {
                    folders.add(folder);
                }
                continue;
            }
            final String relative = relativeToRoot(entry.path);
            if (relative != null && accept(relative)) {
                remoteFiles.put(relative, entry);
            }
        }
        lastRemote = remoteMissing ? null : new TreeSet<>(remoteFiles.keySet());
        lastRemoteFolders = folders;
        final Map<String, File> localFiles = listLocal();

        final TreeSet<String> paths = new TreeSet<>();
        paths.addAll(remoteFiles.keySet());
        paths.addAll(localFiles.keySet());
        for (String path : state.keySet()) {
            if (accept(path)) {
                paths.add(path);
            }
        }

        final Result result = new Result();
        keepFromMassDeletion(state, localFiles, remoteFiles, remoteMissing, result);
        final String clears = cleared == null ? null : cleared.signature();
        final Record checked = state.get(CLEARED_STATE);
        checkAllCleared = clears != null && (checked == null || !clears.equals(checked.remoteTag));
        int done = 0;
        try {
            for (String path : paths) {
                try {
                    syncOneRetrying(path, localFiles.get(path), remoteFiles.get(path), state, result, true);
                } catch (IOException e) {
                    // one bad file must not stop the others; it is retried next time
                    result.errors.add(path + ": " + e.getMessage());
                }
                if (++done % SAVE_EVERY == 0) {
                    saveState(state);
                }
            }
            // every copy was looked at (one that failed is retried at the next run like any other)
            if (clears != null) {
                state.put(CLEARED_STATE, new Record(0, 0, clears, 0));
            }
        } finally {
            checkAllCleared = false;
            saveState(state);
        }
        return result;
    }

    /**
     * The files changed on this device since the last sync (or never synced), found from the saved
     * state alone: nothing is asked of the server. Files deleted here are not listed.
     */
    public Set<String> dirtyPaths() throws IOException {
        final Map<String, Record> state = loadState();
        final Set<String> dirty = new TreeSet<>();
        for (Map.Entry<String, File> e : listLocal().entrySet()) {
            final Record last = state.get(e.getKey());
            final File local = e.getValue();
            if (last == null || local.lastModified() != last.localModified || local.length() != last.localSize) {
                dirty.add(e.getKey());
            }
        }
        return dirty;
    }

    /**
     * Syncs these files alone (paths relative to the synced folder), each asked of the server on
     * its own instead of listing the folder: a few small requests for the files an event touched.
     * Nothing is deleted on either side: a file missing on one side is copied there or left for
     * the next full {@link #sync()}, whose guard against mass deletion decides
     * (.agents/planning/event-sync-design.md, E8).
     */
    public Result syncPaths(Collection<String> paths) throws IOException {
        final Map<String, Record> state = loadState();
        final Result result = new Result();
        int done = 0;
        try {
            for (String path : new TreeSet<>(paths)) {
                if (!accept(path)) {
                    continue;
                }
                try {
                    final File file = new File(localRoot, path);
                    final WebDavClient.Entry remoteEntry = remote.stat(remotePath(path));
                    syncOneRetrying(path, file.isFile() ? file : null, remoteEntry, state, result, false);
                } catch (IOException e) {
                    result.errors.add(path + ": " + e.getMessage());
                }
                if (++done % SAVE_EVERY == 0) {
                    saveState(state);
                }
            }
        } finally {
            saveState(state);
        }
        return result;
    }

    /**
     * In the state, in place of a file's server tag: the reader deleted the file here and on the
     * server ({@link #deletePaths}) while the server was out of reach. The next sync that looks at
     * the file deletes the server's copy, whatever it holds by then, before anything else.
     */
    static final String PENDING_DELETE = "!delete";

    /**
     * Deletes these files (paths relative to the synced folder) here and on the server, now: the
     * reader asked for it (a book's AI results cleared), so no state is compared and the guard
     * against mass deletion has no say. A server out of reach is no error to stop on: the file is
     * deleted here and marked {@link #PENDING_DELETE}, and each such path is in
     * {@link Result#errors}. Once the server did not answer at all (no HTTP answer: a timeout, no
     * network), the files that follow are marked without asking it again: each try would wait for
     * its own timeout while the reader looks at a "clearing" dialog.
     */
    public Result deletePaths(Collection<String> paths) throws IOException {
        final Map<String, Record> state = loadState();
        final Result result = new Result();
        boolean outOfReach = false;
        try {
            for (String path : new TreeSet<>(paths)) {
                if (!accept(path)) {
                    continue;
                }
                final File local = new File(localRoot, path);
                synchronized (LOCAL_FILES) {
                    if (local.isFile()) {
                        if (!local.delete() && local.exists()) {
                            result.errors.add(path + ": cannot delete " + local);
                            continue;
                        }
                        wroteLocal();
                        result.deletedLocal++;
                    }
                }
                dropBase(path);
                if (outOfReach) {
                    state.put(path, new Record(-1, -1, PENDING_DELETE, -1));
                    result.errors.add(path + ": server out of reach");
                    continue;
                }
                try {
                    if (remote.stat(remotePath(path)) != null) {
                        remote.delete(remotePath(path));
                        result.deletedRemote++;
                    }
                    state.remove(path);
                } catch (IOException e) {
                    state.put(path, new Record(-1, -1, PENDING_DELETE, -1));
                    result.errors.add(path + ": " + e.getMessage());
                    // an HTTP error is about this file; anything else is about the connection
                    outOfReach = !(e instanceof WebDavClient.WebDavException);
                }
            }
        } finally {
            saveState(state);
        }
        return result;
    }

    /** Both copies of a merged file are empty or damaged: left as they are, reported. */
    private static final class DamagedBothSides extends IOException {
        DamagedBothSides(String path) {
            super(path + ": damaged on the server and here, left alone");
        }
    }

    /** The server copy changed between reading it and uploading over it. */
    private static final class ChangedMeanwhile extends IOException {
        final WebDavClient.Entry now;

        ChangedMeanwhile(String path, WebDavClient.Entry now) {
            super(path + " changed on the server meanwhile");
            this.now = now;
        }
    }

    /**
     * {@link #syncOne}; when an upload finds the server copy changed meanwhile (another device
     * wrote it), once more with that copy: now both sides changed, so the lists are merged.
     */
    private void syncOneRetrying(String path, File local, WebDavClient.Entry remoteEntry, Map<String, Record> state,
                                 Result result, boolean deletes) throws IOException {
        try {
            syncOne(path, local, remoteEntry, state, result, deletes);
        } catch (ChangedMeanwhile e) {
            final File file = new File(localRoot, path);
            syncOne(path, file.isFile() ? file : null, e.now, state, result, deletes);
        }
        final long clearedAt = cleared == null ? 0 : cleared.clearedAt(path);
        if (clearedAt > 0 && result.changedHere.contains(path)) {
            // a copy brought from the server keeps what is newer than the clear, and only that
            // (the next run sends it without the rest)
            clearHere(path, new File(localRoot, path), clearedAt, result);
        }
    }

    /**
     * A file synced before and now missing on one side is deleted on the other, except when most
     * of what was synced is missing on that side at once, or all of it: that is not the reader
     * deleting files, it is a fresh install, a moved or cleared Yggdrasil folder, a folder emptied on
     * the server. Those files are then treated as never synced, so they are copied back instead;
     * on a server that lost them, so are the ones changed here since, or a book's AI results
     * would be taken for cleared there and only the newest kept ({@link #dropCleared}).
     */
    private void keepFromMassDeletion(Map<String, Record> state, Map<String, File> localFiles,
                                      Map<String, WebDavClient.Entry> remoteFiles, boolean remoteMissing, Result result) {
        if (state.isEmpty()) {
            return;
        }
        final List<String> goneHere = new ArrayList<>();
        final List<String> goneThere = new ArrayList<>();
        for (Map.Entry<String, Record> e : state.entrySet()) {
            final String path = e.getKey();
            if (!accept(path)) {
                continue;
            }
            final File local = localFiles.get(path);
            final WebDavClient.Entry remoteEntry = remoteFiles.get(path);
            if (local == null && remoteEntry != null && tag(remoteEntry).equals(e.getValue().remoteTag)) {
                if (!retired(path)) {
                    goneHere.add(path);
                }
            } else if (remoteEntry == null && local != null
                    && local.lastModified() == e.getValue().localModified && local.length() == e.getValue().localSize) {
                goneThere.add(path);
            }
        }
        // the files synced, not the record of the clears checked
        final int synced = state.size() - (state.containsKey(CLEARED_STATE) ? 1 : 0);
        // in ON_DEMAND mode a copy missing here is only a download removed: the server keeps it anyway
        if (mode == Mode.MIRROR && (localFiles.isEmpty() || isMass(goneHere.size(), synced))) {
            for (String path : goneHere) {
                state.remove(path);
            }
            result.keptOnServer += goneHere.size();
        }
        if (remoteMissing || isMass(goneThere.size(), synced)) {
            for (String path : goneThere) {
                state.remove(path);
            }
            state.keySet().removeIf(path -> accept(path) && localFiles.containsKey(path) && !remoteFiles.containsKey(path));
            result.keptHere += goneThere.size();
        }
    }

    private static boolean isMass(int gone, int synced) {
        return gone > SAFE_DELETES && gone * 2 > synced;
    }

    /** @param deletes false: a file missing on one side is never taken for a deletion (targeted runs) */
    private void syncOne(String path, File local, WebDavClient.Entry remoteEntry, Map<String, Record> state,
                         Result result, boolean deletes) throws IOException {
        Record last = state.get(path);
        final long clearedAt = cleared == null ? 0 : cleared.clearedAt(path);
        if (last != null && PENDING_DELETE.equals(last.remoteTag)) {
            // deleted here and there by the reader while the server was out of reach (deletePaths):
            // the server's copy goes first, in any kind of run; a file made here since is new.
            // A cleared book's copy is left to the clear: another device may have added a result
            // since, which a clear keeps (clearThere reads it)
            if (remoteEntry != null && clearedAt <= 0) {
                remote.delete(remotePath(path));
                result.deletedRemote++;
                remoteEntry = null;
            }
            state.remove(path);
            dropBase(path);
            last = null;
        }
        if (clearedAt > 0) {
            // a copy here is read when the clears changed, or when it is new or changed since
            // the last sync; else only its modified time is looked at (a library of results made
            // after a clear is not read again at every sync)
            final boolean localNew = local != null && (last == null
                    || local.lastModified() != last.localModified || local.length() != last.localSize);
            final boolean oldByTime = local != null && local.lastModified() < clearedAt && cleared.goneByTime(path);
            if (checkAllCleared || localNew || oldByTime) {
                local = clearHere(path, local, clearedAt, result);
            }
            remoteEntry = clearThere(path, remoteEntry, clearedAt, last, state, result);
            last = state.get(path);
        }
        final boolean localChanged = local != null
                && (last == null || local.lastModified() != last.localModified || local.length() != last.localSize);
        final boolean remoteChanged = remoteEntry != null
                && (last == null || !tag(remoteEntry).equals(last.remoteTag));

        if (local != null && remoteEntry != null) {
            if (last == null) {
                // on both sides, never synced: equal size counts as the same file, else the newer wins
                if (merges(path)) {
                    // two devices' lists before their first sync together: joined, nothing dropped
                    // (an equal size says nothing about two lists)
                    merge(path, local, remoteEntry, state, result);
                } else if (local.length() == remoteEntry.size) {
                    state.put(path, record(local, remoteEntry));
                } else if (remoteEntry.lastModified > local.lastModified()) {
                    download(path, remoteEntry, state, result);
                } else {
                    upload(path, local, remoteEntry, state, result);
                }
            } else if (localChanged && remoteChanged) {
                result.conflicts++;
                if (merges(path)) {
                    merge(path, local, remoteEntry, state, result);
                } else if (remoteEntry.lastModified > local.lastModified()) {
                    download(path, remoteEntry, state, result);
                } else {
                    upload(path, local, remoteEntry, state, result);
                }
            } else if (localChanged) {
                if (merges(path) && merger.lostMost(path, baseText(path), read(local))) {
                    // sent as it is, it would delete those items on every device
                    merge(path, local, remoteEntry, state, result);
                } else {
                    upload(path, local, remoteEntry, state, result);
                }
            } else if (remoteChanged) {
                download(path, remoteEntry, state, result);
            }
        } else if (local != null) {
            if (last != null && !localChanged) {
                if (!deletes) {
                    return;
                }
                // synced before and gone from the server: deleted on another device
                if (!local.delete() && local.exists()) {
                    throw new IOException("cannot delete " + local);
                }
                wroteLocal();
                state.remove(path);
                dropBase(path);
                result.deletedLocal++;
            } else if (last != null && merges(path) && merger.clearable(path)) {
                // synced before, gone from the server and changed here since: the book's AI
                // results were cleared on another device while this one went on writing to the file
                if (!deletes) {
                    // a run for single files cannot tell a clear from a server that lost its
                    // files (no guard against mass deletion): the full sync decides
                    return;
                }
                dropCleared(path, local, state, result);
            } else {
                upload(path, local, null, state, result);
            }
        } else if (remoteEntry != null) {
            if (last != null && !remoteChanged) {
                if (!deletes) {
                    return;
                }
                if (mode == Mode.ON_DEMAND) {
                    // only the downloaded copy was removed here: the server keeps the file
                    state.remove(path);
                } else {
                    remote.delete(remotePath(path));
                    state.remove(path);
                    dropBase(path);
                    result.deletedRemote++;
                }
            } else if (mode == Mode.MIRROR) {
                download(path, remoteEntry, state, result);
            }
        } else {
            state.remove(path);
        }
    }

    private void download(String path, WebDavClient.Entry remoteEntry, Map<String, Record> state, Result result) throws IOException {
        download(path, remoteEntry, state, result, null, null);
    }

    private void download(String path, WebDavClient.Entry remoteEntry, Map<String, Record> state, Result result,
                          WebDavClient.Cancel cancel, WebDavClient.Progress progress) throws IOException {
        final File target = new File(localRoot, path);
        if (merges(path)) {
            downloadMerged(path, target, remoteEntry, state, result);
            return;
        }
        remote.download(remotePath(path), target, cancel, progress);
        if (remoteEntry.lastModified > 0) {
            // not all Android storage keeps it; the record below uses whatever stuck
            target.setLastModified(remoteEntry.lastModified);
        }
        wroteLocal();
        state.put(path, record(target, remoteEntry));
        keepBase(path, target);
        result.downloaded++;
        result.changedHere.add(path);
    }

    /**
     * The server's copy of a file merged by item replaces this one, unless this device wrote the
     * file since the sync looked at it (a mark made or erased meanwhile): then both are merged
     * and the next sync uploads the result.
     */
    private void downloadMerged(String path, File target, WebDavClient.Entry remoteEntry, Map<String, Record> state,
                                Result result) throws IOException {
        final Record last = state.get(path);
        final File theirs = new File(baseFolder(), path + ".remote.tmp");
        theirs.getParentFile().mkdirs();
        try {
            remote.download(remotePath(path), theirs);
            final String remoteText = read(theirs);
            if (!merger.valid(path, remoteText)) {
                // an empty or damaged server copy never replaces a list here: this device's
                // copy goes up over it instead (or, damaged here too, both are left alone)
                if (target.isFile() && merger.valid(path, read(target))) {
                    upload(path, target, remoteEntry, state, result);
                    return;
                }
                throw new IOException("damaged on the server and here, left alone");
            }
            synchronized (LOCAL_FILES) {
                final boolean writtenMeanwhile = target.isFile() && (last == null
                        || target.lastModified() != last.localModified || target.length() != last.localSize);
                String merged = null;
                final String base = baseText(path);
                final boolean lostThere = merger.lostMost(path, base, remoteText);
                if (writtenMeanwhile || lostThere && target.isFile()) {
                    try {
                        merged = merger.merge(path, lostThere ? null : base, read(target), remoteText);
                    } catch (Exception e) {
                        // damaged here: the server's copy is taken
                        merged = null;
                    }
                }
                writeAtomically(target, merged != null ? merged : remoteText);
                wroteLocal();
                if (merged != null) {
                    // the server has its copy; this one differs from it and is uploaded next time
                    state.put(path, new Record(-1, -1, tag(remoteEntry), remoteEntry.size));
                } else {
                    if (remoteEntry.lastModified > 0) {
                        target.setLastModified(remoteEntry.lastModified);
                    }
                    state.put(path, record(target, remoteEntry));
                }
                writeAtomically(baseOf(path), remoteText);
            }
        } finally {
            theirs.delete();
        }
        result.downloaded++;
        result.changedHere.add(path);
    }

    /**
     * Uploads over the server copy {@code known} (null: none) only if it is still there unchanged:
     * a device writing the file in between is not overwritten ({@link ChangedMeanwhile}).
     */
    private void upload(String path, File local, WebDavClient.Entry known, Map<String, Record> state, Result result) throws IOException {
        if (!merges(path)) {
            send(path, local, known);
            state.put(path, record(local, uploadedEntry(path, local)));
            result.uploaded++;
            return;
        }
        // a file merged by item goes up as it is now: a change written during the upload is not
        // taken for sent (it would never reach the server, and another device's copy would
        // bring back what it changed)
        final File sent = new File(baseFolder(), path + ".upload.tmp");
        sent.getParentFile().mkdirs();
        final long modified;
        final long size;
        try {
            synchronized (LOCAL_FILES) {
                modified = local.lastModified();
                size = local.length();
                final String text = read(local);
                if (!merger.valid(path, text)) {
                    if (known == null && text.trim().isEmpty()) {
                        // an empty file nobody has yet: nothing to send
                        return;
                    }
                    // never sent: on the other devices it would read as every item deleted
                    throw new IOException("empty or damaged here, not sent");
                }
                writeAtomically(sent, text);
            }
            send(path, sent, known);
            final WebDavClient.Entry uploaded = uploadedEntry(path, sent);
            state.put(path, new Record(modified, size, tag(uploaded), uploaded.size));
            writeAtomically(baseOf(path), read(sent));
        } finally {
            sent.delete();
        }
        result.uploaded++;
    }

    private void send(String path, File source, WebDavClient.Entry known) throws IOException {
        try {
            sendIfUnchanged(remote, source, remotePath(path), known);
        } catch (ServerCopyChanged e) {
            throw new ChangedMeanwhile(path, e.now);
        }
    }

    /** {@link #sendIfUnchanged}: the server copy is no longer the one the caller merged with. */
    public static final class ServerCopyChanged extends IOException {
        public final WebDavClient.Entry now;

        ServerCopyChanged(String path, WebDavClient.Entry now) {
            super(path + " changed on the server meanwhile");
            this.now = now;
        }
    }

    /**
     * Uploads over the server copy {@code known} (null: there must be none) only if it is still
     * there unchanged; else {@link ServerCopyChanged}, and the caller merges again with the new
     * copy. A server that refuses even a matching condition gets a plain upload.
     */
    public static void sendIfUnchanged(Remote remote, File source, String remotePath, WebDavClient.Entry known)
            throws IOException {
        try {
            remote.upload(source, remotePath, ifMatch(known));
        } catch (WebDavClient.WebDavException e) {
            if (e.code != WebDavClient.PRECONDITION_FAILED) {
                throw e;
            }
            final WebDavClient.Entry now = remote.stat(remotePath);
            if (!sameFile(now, known)) {
                throw new ServerCopyChanged(remotePath, now);
            }
            // the copy is the one we saw, yet the server refused: it cannot compare its own tags
            remote.upload(source, remotePath, null);
        }
    }

    private WebDavClient.Entry uploadedEntry(String path, File source) throws IOException {
        final WebDavClient.Entry uploaded = remote.stat(remotePath(path));
        return uploaded != null ? uploaded : new WebDavClient.Entry(remotePath(path), false, source.length(), 0, null);
    }

    /** The condition for an upload over {@code known}: weak or missing ETags cannot be matched. */
    static String ifMatch(WebDavClient.Entry known) {
        if (known == null) {
            return Remote.NO_FILE;
        }
        if (known.etag == null || known.etag.startsWith("W/")) {
            return null;
        }
        return known.etag;
    }

    private static boolean sameFile(WebDavClient.Entry a, WebDavClient.Entry b) {
        if (a == null || b == null) {
            return a == b;
        }
        return tag(a).equals(tag(b));
    }

    /** The file as both sides had it after the last sync, null when there is no copy. */
    private String baseText(String path) throws IOException {
        final File base = baseOf(path);
        return base.isFile() ? read(base) : null;
    }

    private boolean merges(String path) {
        return merger != null && merger.handles(path);
    }

    /**
     * Both sides changed a file merged by item: the server's copy is merged with this one against
     * the copy kept after the last sync, written here and uploaded. A file that cannot be merged
     * (damaged JSON) falls back to the newer one winning.
     */
    private void merge(String path, File local, WebDavClient.Entry remoteEntry, Map<String, Record> state, Result result) throws IOException {
        final File theirs = new File(baseFolder(), path + ".remote.tmp");
        theirs.getParentFile().mkdirs();
        boolean merged = false;
        try {
            remote.download(remotePath(path), theirs);
        } catch (IOException e) {
            // not a damaged file: sending ours now would drop what the other side changed. Next sync
            theirs.delete();
            throw e;
        }
        try {
            final String base = baseText(path);
            // read and written in one go: a mark erased in between is not undone by the merge
            synchronized (LOCAL_FILES) {
                final String mine = read(local);
                final String their = read(theirs);
                final boolean mineOk = merger.valid(path, mine);
                final boolean theirOk = merger.valid(path, their);
                if (!mineOk || !theirOk) {
                    if (!mineOk && !theirOk) {
                        throw new DamagedBothSides(path);
                    }
                    // one side empty or damaged: the other is taken whole, never merged as deletions
                    if (!mineOk) {
                        writeAtomically(local, their);
                        wroteLocal();
                        state.put(path, record(local, remoteEntry));
                        writeAtomically(baseOf(path), their);
                        result.downloaded++;
                        result.changedHere.add(path);
                        return;
                    }
                    // theirs is the damaged one: this device's copy goes up below
                } else {
                    final boolean lost = merger.lostMost(path, base, mine) || merger.lostMost(path, base, their);
                    final String both = merger.merge(path, lost ? null : base, mine, their);
                    if (both == null) {
                        throw new IOException("not merged");
                    }
                    writeAtomically(local, both);
                    wroteLocal();
                    merged = true;
                }
            }
        } catch (DamagedBothSides e) {
            throw e;
        } catch (Exception e) {
            if (remoteEntry.lastModified > local.lastModified()) {
                download(path, remoteEntry, state, result);
            } else {
                upload(path, local, remoteEntry, state, result);
            }
            return;
        } finally {
            theirs.delete();
        }
        if (merged) {
            result.changedHere.add(path);
        }
        upload(path, local, remoteEntry, state, result);
        if (merged) {
            result.downloaded++;
        }
    }

    /**
     * A file of a book's AI results ({@link Merger#clearable}) was deleted on the server (cleared
     * on another device) and changed here since the last sync. Sent back whole, as before, it
     * brought every cleared result back to the server and from there to the device that cleared
     * them. Merged against the copy of the last sync with nothing on the other side instead: what
     * the file held then goes, what this device added or changed since stays and goes up as the
     * new file. Nothing left: the file is deleted here too. Without the copy of the last sync
     * nothing can be told apart, and the file goes up whole.
     */
    private void dropCleared(String path, File local, Map<String, Record> state, Result result) throws IOException {
        final File base = baseOf(path);
        synchronized (LOCAL_FILES) {
            final String mine = read(local);
            String kept = null;
            if (base.isFile() && merger.valid(path, mine)) {
                try {
                    kept = merger.merge(path, read(base), mine, "{}");
                } catch (Exception e) {
                    kept = null;
                }
            }
            if (kept != null && kept.trim().equals("{}")) {
                if (!local.delete() && local.exists()) {
                    throw new IOException("cannot delete " + local);
                }
                wroteLocal();
                state.remove(path);
                dropBase(path);
                result.deletedLocal++;
                return;
            }
            if (kept != null && !kept.equals(mine)) {
                writeAtomically(local, kept);
                wroteLocal();
                result.changedHere.add(path);
            }
        }
        upload(path, local, null, state, result);
    }

    /**
     * The device's copy after a clear ({@link Cleared}): deleted when it was written before the
     * clear (its modified time says so without reading it) or holds nothing newer, else without
     * the older items. The sync state is left: with the server's copy unchanged, the run then
     * takes the file for deleted here and deletes it there too.
     *
     * @return the file, null when it is gone
     */
    private File clearHere(String path, File local, long clearedAt, Result result) throws IOException {
        if (local == null) {
            return null;
        }
        synchronized (LOCAL_FILES) {
            if (!local.isFile()) {
                return null;
            }
            String kept = null;
            String text = null;
            if (local.lastModified() >= clearedAt || !cleared.goneByTime(path)) {
                text = read(local);
                kept = cleared.keep(path, text, clearedAt);
            }
            if (kept == null) {
                if (!local.delete() && local.exists()) {
                    throw new IOException("cannot delete " + local);
                }
                wroteLocal();
                result.deletedLocal++;
                result.changedHere.add(path);
                return null;
            }
            if (!kept.equals(text)) {
                writeAtomically(local, kept);
                wroteLocal();
                result.changedHere.add(path);
            }
            return local;
        }
    }

    /**
     * The server's copy after a clear ({@link Cleared}): deleted when it was sent before the clear
     * (its modified time says so), or, when it is new to this device (never synced, or changed
     * since), when it holds nothing newer than the clear. A copy that keeps something newer is
     * synced as usual; the older items in it go at the device's side ({@link #clearHere}).
     *
     * @return the server's entry, null when it is gone
     */
    private WebDavClient.Entry clearThere(String path, WebDavClient.Entry remoteEntry, long clearedAt, Record last,
                                          Map<String, Record> state, Result result) throws IOException {
        if (remoteEntry == null) {
            return null;
        }
        boolean old = remoteEntry.lastModified > 0 && remoteEntry.lastModified < clearedAt && cleared.goneByTime(path);
        if (!old && (last == null || !tag(remoteEntry).equals(last.remoteTag))) {
            final File theirs = new File(baseFolder(), path + ".cleared.tmp");
            theirs.getParentFile().mkdirs();
            try {
                remote.download(remotePath(path), theirs);
                old = cleared.keep(path, read(theirs), clearedAt) == null;
            } finally {
                theirs.delete();
            }
        }
        if (!old) {
            return remoteEntry;
        }
        remote.delete(remotePath(path));
        result.deletedRemote++;
        state.remove(path);
        dropBase(path);
        return null;
    }

    /** Where the copies of merged files after the last sync are kept: beside the state file. */
    private File baseFolder() {
        return new File(stateFile.getPath() + ".base");
    }

    private File baseOf(String path) {
        return new File(baseFolder(), path);
    }

    private void keepBase(String path, File file) throws IOException {
        if (!merges(path)) {
            return;
        }
        writeAtomically(baseOf(path), read(file));
    }

    private void dropBase(String path) {
        if (merges(path)) {
            baseOf(path).delete();
        }
    }

    private static void writeAtomically(File file, String text) throws IOException {
        final File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        // not the stores' "<name>.tmp": the two never share a half-written file
        final File temp = new File(file.getPath() + ".sync.tmp");
        try (OutputStream stream = new FileOutputStream(temp)) {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
        }
        replace(temp, file);
    }

    /** Downloads one server file on request (books in {@link Mode#ON_DEMAND}) and starts tracking it. */
    public File downloadOnDemand(WebDavClient.Entry remoteEntry) throws IOException {
        return downloadOnDemand(remoteEntry, null, null);
    }

    /** As above, stoppable between chunks (an IOException, no file left) and reporting its progress. */
    public File downloadOnDemand(WebDavClient.Entry remoteEntry, WebDavClient.Cancel cancel, WebDavClient.Progress progress) throws IOException {
        final String relative = relativeToRoot(remoteEntry.path);
        if (relative == null) {
            throw new IOException("not below " + remoteRoot + ": " + remoteEntry.path);
        }
        // the record is added to the state as it stands after the transfer: another book fetched
        // meanwhile (the download queue) has put its own record there
        final Map<String, Record> mine = new HashMap<>();
        final Result ignored = new Result();
        download(relative, remoteEntry, mine, ignored, cancel, progress);
        synchronized (LOCAL_FILES) {
            final Map<String, Record> state = loadState();
            state.putAll(mine);
            saveState(state);
        }
        return new File(localRoot, relative);
    }

    /** {@link #uploadOnDemand} without Replace: the name is taken, here or on the server; nothing was changed. */
    public static final class NameTaken extends IOException {
        NameTaken(String path) {
            super(path + " is already there");
        }
    }

    /**
     * Takes a file from outside into the synced folder and sends it to the server now (the WebDAV
     * tab's Upload button): {@link #downloadOnDemand} the other way round.
     * <p>
     * The server is asked first: out of reach, or the name taken without {@code replace}, and
     * nothing is touched. Then the content is written beside its place and moved in whole, so
     * neither the library nor a sync ever sees half a file. Once the copy is in, a failed upload
     * leaves it there: the next {@link #sync()} sends it.
     *
     * @param relative where it goes, relative to the synced folder ("Papers/Dune.epub" for the
     *                 server's Books/Papers/Dune.epub, see {@link #relativeToRoot})
     * @param replace  true: it takes the place of a file of that name, here and on the server;
     *                 false: there must be none ({@link NameTaken})
     * @param cancel   stops the copy between chunks (an IOException, nothing left); null for none
     * @return the copy on this device
     */
    public File uploadOnDemand(String relative, InputStream content, boolean replace, WebDavClient.Cancel cancel) throws IOException {
        if (!accept(relative)) {
            throw new IOException("never synced, not uploaded: " + relative);
        }
        final File target = new File(localRoot, relative);
        final WebDavClient.Entry known = remote.stat(remotePath(relative));
        if (!replace && (known != null || target.exists())) {
            throw new NameTaken(relative);
        }
        final File parent = target.getAbsoluteFile().getParentFile();
        if (!parent.exists() && !parent.mkdirs() && !parent.exists()) {
            throw new IOException("Cannot create " + parent);
        }
        // the name of a download in progress: every listing skips it
        final File temp = new File(parent, "." + target.getName() + ".part");
        try {
            try (OutputStream out = new FileOutputStream(temp)) {
                final byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = content.read(buffer)) != -1) {
                    if (cancel != null && cancel.isCancelled()) {
                        throw new IOException("upload of " + relative + ": cancelled");
                    }
                    out.write(buffer, 0, read);
                }
            }
            replace(temp, target);
        } catch (IOException e) {
            temp.delete();
            throw e;
        }
        wroteLocal();
        // sent over the copy the server had a moment ago (or over none), never by the rule of a
        // first sync (equal size is the same file, else the newer wins): the reader chose
        final Map<String, Record> mine = new HashMap<>();
        try {
            upload(relative, target, known, mine, new Result());
        } catch (ChangedMeanwhile e) {
            if (!replace) {
                // another device put a file there in between: ours would replace it at the next sync
                target.delete();
                throw new NameTaken(relative);
            }
            throw e;
        }
        // as in downloadOnDemand: added to the state as it stands now
        synchronized (LOCAL_FILES) {
            final Map<String, Record> state = loadState();
            state.putAll(mine);
            saveState(state);
        }
        return target;
    }

    /**
     * The server files as the last {@link #sync()} listed them, relative to the synced folder;
     * null before a sync or when the folder was missing on the server.
     */
    public Set<String> getLastRemote() {
        return lastRemote;
    }

    /** The folders the server had below the synced one when the last {@link #sync()} listed it. */
    public Set<String> getLastRemoteFolders() {
        return lastRemoteFolders;
    }

    /** Where a server file lives (or would live) on the device. */
    public File localFileOf(WebDavClient.Entry remoteEntry) {
        return localFileOf(remoteEntry.path);
    }

    /** As above, for the server path of a file or of a folder below the synced one. */
    public File localFileOf(String serverPath) {
        final String relative = relativeToRoot(serverPath);
        return relative == null ? null : new File(localRoot, relative);
    }

    private boolean accept(String relativePath) {
        final String name = relativePath.substring(relativePath.lastIndexOf('/') + 1);
        // temporary and hidden files (downloads in progress are ".name.part"), and anything in a
        // hidden folder (the shared book covers in Books/.covers)
        if (!acceptsName(name) || relativePath.startsWith(".") || relativePath.contains("/.")) {
            return false;
        }
        return filter == null || filter.accept(relativePath);
    }

    /**
     * Whether a file of this name is ever synced: not a temporary one (".part", ".tmp") nor a
     * hidden one. The upload plan asks before it copies a file in ({@link WebDavUploadPlan}).
     */
    public static boolean acceptsName(String name) {
        return !(name.endsWith(".part") || name.endsWith(".tmp") || name.startsWith("."));
    }

    /** A server path as a path relative to the synced folder ("" for that folder itself); null when it is not in it. */
    public String relativeToRoot(String serverPath) {
        final String path = WebDavClient.trimSlashes(serverPath);
        if (remoteRoot.isEmpty()) {
            return path;
        }
        if (path.equals(remoteRoot)) {
            return "";
        }
        if (path.startsWith(remoteRoot + "/")) {
            return path.substring(remoteRoot.length() + 1);
        }
        return null;
    }

    private String remotePath(String relative) {
        return remoteRoot.isEmpty() ? relative : remoteRoot + "/" + relative;
    }

    private Map<String, File> listLocal() {
        final Map<String, File> files = new HashMap<>();
        if (!localRoot.isDirectory()) {
            return files;
        }
        final String rootPath = localRoot.getAbsolutePath();
        final long now = System.currentTimeMillis();
        final Deque<File> pending = new ArrayDeque<>();
        pending.add(localRoot);
        while (!pending.isEmpty()) {
            final File[] children = pending.poll().listFiles();
            if (children == null) {
                continue;
            }
            for (File child : children) {
                if (child.isDirectory()) {
                    pending.add(child);
                    continue;
                }
                final String relative = child.getAbsolutePath().substring(rootPath.length() + 1).replace(File.separatorChar, '/');
                if (accept(relative)) {
                    files.put(relative, child);
                } else if (com.foobnix.canvas.library.UndoName.isStale(child.getName(), now)) {
                    // a removed download whose Undo bar is long gone (the app was closed during it);
                    // one that cannot be deleted now is tried again at the next sync
                    child.delete();
                }
            }
        }
        return files;
    }

    /** ETag when the server has one, else modified time and size. */
    static String tag(WebDavClient.Entry entry) {
        return entry.etag != null ? entry.etag : entry.lastModified + ":" + entry.size;
    }

    private static Record record(File local, WebDavClient.Entry remoteEntry) {
        return new Record(local.lastModified(), local.length(), tag(remoteEntry), remoteEntry.size);
    }

    private static final String STATE_HEADER = "yggdrasil-webdav-sync 1";

    /** One line per file: path, local modified, local size, remote tag, remote size (tab separated). */
    Map<String, Record> loadState() throws IOException {
        final Map<String, Record> state = new HashMap<>();
        if (!stateFile.exists()) {
            return state;
        }
        final String[] lines = read(stateFile).split("\n");
        final String header = lines.length == 0 ? "" : lines[0].trim();
        if (!STATE_HEADER.equals(header) && !OldNames.SYNC_STATE.equals(header)) {
            // unknown or damaged state only costs one full comparison
            return state;
        }
        for (int i = 1; i < lines.length; i++) {
            final String[] f = lines[i].split("\t", -1);
            if (f.length != 5) {
                continue;
            }
            try {
                state.put(unescape(f[0]), new Record(Long.parseLong(f[1]), Long.parseLong(f[2]), unescape(f[3]), Long.parseLong(f[4])));
            } catch (NumberFormatException ignored) {
                // skip the damaged line, the file is compared afresh
            }
        }
        return state;
    }

    void saveState(Map<String, Record> state) throws IOException {
        final StringBuilder out = new StringBuilder(STATE_HEADER).append('\n');
        for (Map.Entry<String, Record> e : state.entrySet()) {
            final Record r = e.getValue();
            out.append(escape(e.getKey())).append('\t')
               .append(r.localModified).append('\t')
               .append(r.localSize).append('\t')
               .append(escape(r.remoteTag)).append('\t')
               .append(r.remoteSize).append('\n');
        }
        final File parent = stateFile.getAbsoluteFile().getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        final File temp = new File(stateFile.getPath() + ".tmp");
        try (OutputStream stream = new FileOutputStream(temp)) {
            stream.write(out.toString().getBytes(StandardCharsets.UTF_8));
        }
        // one rename: a sync killed here keeps the old state, never none (deleted files came back)
        replace(temp, stateFile);
    }

    static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n");
    }

    static String unescape(String value) {
        final StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                final char next = value.charAt(++i);
                out.append(next == 't' ? '\t' : next == 'n' ? '\n' : next);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] data = new byte[(int) file.length()];
            int offset = 0;
            while (offset < data.length) {
                final int read = in.read(data, offset, data.length - offset);
                if (read < 0) {
                    break;
                }
                offset += read;
            }
            return new String(data, 0, offset, StandardCharsets.UTF_8);
        }
    }
}
