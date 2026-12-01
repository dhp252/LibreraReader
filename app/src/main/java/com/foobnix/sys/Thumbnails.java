package com.foobnix.sys;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;

import com.foobnix.android.utils.LOG;
import com.foobnix.model.AppProfile;
import com.foobnix.model.StoragePaths;

import org.ebookdroid.BookType;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Cover thumbnails, one per book, in {@code <root>/thumbnails/} (beside the profiles, e.g.
 * {@code Yggdrasil/thumbnails/b.pdf.jpg}): kept on the device across reinstalls, never synced
 * (not inside a profile folder; the WebDAV sync only syncs {@code Books/} and the profiles, the
 * Google Drive sync and backups leave it out: {@link StoragePaths#isDeviceOnly}).
 * <p>
 * A book is known by its file name ("b.pdf"), as the server's covers are
 * ({@code Books/.covers/b.pdf.jpg}): a book on the server and its downloaded copy share one
 * thumbnail. A thumbnail is the plain cover (no cover effect), as big as the largest asked for.
 * <p>
 * API: {@link #file(String)} for a book key or path; {@link #read}, {@link #keep}. Rendering a
 * cover stays under {@code ImageExtractor.COVER_LOCK}; these calls only read and write files.
 */
public final class Thumbnails {

    /** A stored thumbnail narrower than this share of the width asked for is made again. */
    private static final float ENOUGH = 0.75f;

    private Thumbnails() {
    }

    /** {@code <root>/thumbnails}, or null before the profile is set up. */
    public static File dir() {
        final File root = AppProfile.SYNC_FOLDER_ROOT;
        return root == null ? null : new File(root, StoragePaths.THUMBNAILS);
    }

    /** True for the thumbnails folder itself (library scans skip it). */
    public static boolean isFolder(File folder) {
        final File dir = dir();
        return dir != null && folder != null && dir.getPath().equals(folder.getPath());
    }

    /**
     * The thumbnail file of a book: {@code bookKey} is its file name ("b.pdf") or any path to it
     * (local, or a server path "Books/a/b.pdf"). The file may not exist yet. Null when there is no
     * root yet or no name.
     */
    public static File file(String bookKey) {
        final File dir = dir();
        final String name = StoragePaths.thumbnailName(bookKey);
        return dir == null || name == null ? null : new File(dir, name);
    }

    /** The thumbnail of a local book file; null for folders, pictures and what is not a book. */
    public static File forLocalBook(String path) {
        if (path == null) {
            return null;
        }
        final File book = new File(path);
        if (!book.isFile() || !BookType.isSupportedExtByPath(path)) {
            return null;
        }
        return file(path);
    }

    /**
     * The stored thumbnail, decoded at about {@code width} (0: as stored); null when there is none,
     * it is older than {@code book} (when given) or narrower than asked.
     */
    public static Bitmap read(File thumb, File book, int width) {
        if (thumb == null || !thumb.isFile()) {
            return null;
        }
        if (book != null && thumb.lastModified() < book.lastModified()) {
            return null;
        }
        try {
            final BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(thumb.getPath(), bounds);
            if (bounds.outWidth <= 0) {
                return null;
            }
            if (book != null && width > 0 && bounds.outWidth < width * ENOUGH) {
                return null;
            }
            final BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 1;
            while (width > 0 && bounds.outWidth / (options.inSampleSize * 2) >= width) {
                options.inSampleSize *= 2;
            }
            return BitmapFactory.decodeFile(thumb.getPath(), options);
        } catch (Throwable e) {
            LOG.d("Thumbnails read", thumb, e.getMessage());
            return null;
        }
    }

    /**
     * Keeps a cover as the book's thumbnail, unless one at least as wide and not older than
     * {@code book} (when given) is there. The cover is not recycled. Never throws.
     */
    public static void keep(File thumb, File book, Bitmap cover) {
        if (thumb == null || cover == null || cover.isRecycled()) {
            return;
        }
        try {
            if (thumb.isFile() && (book == null || thumb.lastModified() >= book.lastModified())) {
                final BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(thumb.getPath(), bounds);
                if (bounds.outWidth >= cover.getWidth()) {
                    return;
                }
            }
            write(thumb, cover);
        } catch (Throwable e) {
            LOG.d("Thumbnails keep", thumb, e.getMessage());
        }
    }

    /** Makes the thumbnails folder of {@code thumb}, with a .nomedia so no gallery shows the covers. */
    public static void ensureDir(File thumb) throws IOException {
        final File dir = thumb.getParentFile();
        if (dir == null) {
            return;
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        final File nomedia = new File(dir, ".nomedia");
        if (!nomedia.exists()) {
            nomedia.createNewFile();
        }
    }

    /** Writes a cover as JPEG (on white: a JPEG has no transparency), replacing the file in one step. */
    public static void write(File thumb, Bitmap cover) throws IOException {
        ensureDir(thumb);
        Bitmap flat = cover;
        if (cover.hasAlpha()) {
            flat = Bitmap.createBitmap(cover.getWidth(), cover.getHeight(), Bitmap.Config.RGB_565);
            flat.eraseColor(Color.WHITE);
            new Canvas(flat).drawBitmap(cover, 0, 0, null);
        }
        final File temp = new File(thumb.getPath() + ".part");
        try {
            try (OutputStream out = new FileOutputStream(temp)) {
                flat.compress(Bitmap.CompressFormat.JPEG, 88, out);
            }
            if (!temp.renameTo(thumb)) {
                thumb.delete();
                if (!temp.renameTo(thumb)) {
                    throw new IOException("Cannot write " + thumb);
                }
            }
        } finally {
            if (flat != cover) {
                flat.recycle();
            }
            temp.delete();
        }
    }
}
