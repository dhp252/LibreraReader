package com.foobnix.model;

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
    /** The start of the names of the built-in book styles, saved in the settings. */
    public static final String CSS = "app-Librera";

    /** The genre written into a book's own metadata (EPUB, Calibre's metadata.opf). */
    public static final String GENRE = "librera:user_metadata:#genre";

    private OldNames() {
    }
}
