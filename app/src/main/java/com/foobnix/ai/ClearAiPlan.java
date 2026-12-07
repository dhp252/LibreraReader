package com.foobnix.ai;

import com.foobnix.assist.AssistStore;
import com.foobnix.assist.review.ReviewIndex;
import com.foobnix.assist.useit.UseIndex;
import com.foobnix.bookmap.MapStore;
import com.foobnix.study.StudyStore;

import java.util.Arrays;
import java.util.List;

/**
 * What "Clear all AI results" of a book ({@link ClearAi}) removes and how it ends. Pure: no
 * Android types, tested on the JVM.
 */
public final class ClearAiPlan {

    /** How a clear ended, for its closing line. */
    public static final int DONE = 0;
    public static final int DONE_SERVER = 1;
    public static final int DONE_SERVER_LATER = 2;

    private ClearAiPlan() {
    }

    /**
     * The files that hold a book's AI results, relative to the profile folder: its AI file
     * (summaries, key passages, the reading goal), study data, book map and assist file. Never
     * {@code marks/}: those are the reader's own.
     */
    public static List<String> files(String bookName) {
        return Arrays.asList(AiStore.profilePath(bookName), StudyStore.profilePath(bookName),
                MapStore.profilePath(bookName), AssistStore.profilePath(bookName));
    }

    /**
     * The closing line of a finished clear: there is no server (WebDAV off), the server's copies
     * went too, or they go at the next sync because the server was out of reach.
     *
     * @param webdav      WebDAV sync is on
     * @param unreachable the server could not be asked about one of the files
     */
    public static int outcome(boolean webdav, boolean unreachable) {
        return !webdav ? DONE : unreachable ? DONE_SERVER_LATER : DONE_SERVER;
    }

    /**
     * Whether an item of the library-wide assist file is a line about {@code bookName} alone, which
     * only repeats what the book's own file said: its review index entry
     * ({@code review:index:<book>}) or one of its open Use it experiments ({@code use:index:<id>}
     * naming the book). Connections between two books and topics are not.
     *
     * @param itemBook the item's {@code book} field, null when it has none
     */
    public static boolean isOfBook(String key, String itemBook, String bookName) {
        if (key == null || bookName == null) {
            return false;
        }
        if (key.equals(ReviewIndex.key(bookName))) {
            return true;
        }
        return key.startsWith(UseIndex.PREFIX) && bookName.equals(itemBook);
    }
}
