package com.foobnix.model;

import java.util.Collection;

/**
 * What folders and files made before the app was called Yggdrasil still carry. Only read, so that
 * nothing made then is lost: everything new is written with the new name.
 */
public final class OldNames {

    /** The default folder on the storage, in Download and on Google Drive; also the name of the first profile. */
    public static final String FOLDER = "Librera";
    /** The folders of books from Dropbox, Google Drive and OneDrive, in the downloads folder. */
    public static final String CLOUD = "Librera.Cloud";
    /** The first line of a WebDAV sync state file. */
    public static final String SYNC_STATE = "librera-webdav-sync 1";
    /** The end of a backup file's name. */
    public static final String BACKUP_ZIP = "-librera-backup.zip";
    /** The reading mode in use before the removed mode 7 was chosen, in the AppTemp preferences. */
    public static final String MODE_BEFORE_7 = "libreraXView";
    /** The genre written into a book's own metadata (EPUB, Calibre's metadata.opf). */
    public static final String GENRE = "librera:user_metadata:#genre";

    private OldNames() {
    }

    /**
     * The name of a profile as the reader sees it. The first profile of an older install keeps its
     * folder, on this device and on the server, and is called after the app; one that really has
     * the app's name beside it (a new device starts in one) is then the second.
     */
    public static String profile(String name, Collection<String> all) {
        if (FOLDER.equals(name)) {
            return StoragePaths.NEW_NAME;
        }
        return StoragePaths.NEW_NAME.equals(name) && all.contains(FOLDER) ? name + " 2" : name;
    }

    /** The name today of a book style saved in the settings: the two built-in ones were renamed. */
    public static String css(String name) {
        if ("app-Librera.css".equals(name)) {
            return "app-Yggdrasil.css";
        }
        return "app-Librera-Tables.css".equals(name) ? "app-Yggdrasil-Tables.css" : name;
    }
}
