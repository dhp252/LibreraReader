package com.foobnix.webdav;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.foobnix.android.utils.LOG;

import java.util.ArrayList;
import java.util.List;

/**
 * One file the system's file picker gave for upload into a WebDAV folder: where its content is
 * read ({@link ContentResolver#openInputStream}) and the name its provider shows for it. A
 * picked file is a {@code content:} address, not a path: its name has to be asked for.
 */
public final class WebDavPicked {

    public final Uri uri;
    /** As the provider shows it; null when it gives none. {@link WebDavUploadPlan} cleans it. */
    public final String name;

    WebDavPicked(Uri uri, String name) {
        this.uri = uri;
        this.name = name;
    }

    /** The picker's intent: any file, several at once. */
    public static Intent picker() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    }

    /**
     * The files of the picker's answer, in the order given; empty when none was picked. Asks
     * each file's provider for its name: not for the UI thread.
     */
    public static List<WebDavPicked> read(ContentResolver resolver, Intent answer) {
        final List<WebDavPicked> picked = new ArrayList<>();
        if (answer == null) {
            return picked;
        }
        // several files come as clip data, one alone as the intent's data
        final ClipData clip = answer.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                final Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) {
                    picked.add(new WebDavPicked(uri, nameOf(resolver, uri)));
                }
            }
        } else if (answer.getData() != null) {
            picked.add(new WebDavPicked(answer.getData(), nameOf(resolver, answer.getData())));
        }
        return picked;
    }

    public static List<String> names(List<WebDavPicked> picked) {
        final List<String> names = new ArrayList<>();
        for (WebDavPicked one : picked) {
            names.add(one.name);
        }
        return names;
    }

    private static String nameOf(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        } catch (RuntimeException e) {
            // a provider that cannot be asked: the address's last part is the best name left
            LOG.e(e);
        }
        return uri.getLastPathSegment();
    }
}
