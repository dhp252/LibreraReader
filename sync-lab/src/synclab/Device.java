package synclab;

import java.io.File;
import java.util.Map;

/** One device running the app's own sync code; each has its own copy of the app's classes (statics included). */
public interface Device {
    void start(File home, String model, String url) throws Exception;

    void open(String book, String how) throws Exception;

    /** @return false when no book is open or it shows that page already (the app takes neither for a read) */
    boolean turn(int page) throws Exception;

    void close() throws Exception;

    void addBookmark(String id, String book) throws Exception;

    /** @return false when this device does not have it */
    boolean removeBookmark(String id) throws Exception;

    /** Preferences, "Clear all bookmarks". */
    void clearBookmarks() throws Exception;

    void addProfile(String name) throws Exception;

    /** @return false when this device does not have it */
    boolean removeProfile(String name) throws Exception;

    void addFavorite(String book) throws Exception;

    boolean removeFavorite(String book) throws Exception;

    void addMark(String id, String book) throws Exception;

    boolean removeMark(String id, String book) throws Exception;

    void addAi(String id, String book) throws Exception;

    void set(String name, String value) throws Exception;

    /** The app's one-thread queue is held up (a page being drawn): file writes given to it wait. */
    void busy(boolean on) throws Exception;

    /** The app process was killed and started again. */
    void forget() throws Exception;

    /** @return what the run did, for the trace; errors are in it after "ERR" */
    String push() throws Exception;

    String poll() throws Exception;

    String full() throws Exception;

    /** What the reader would find on this device: "position Dune.epub" -> "120", "bookmark b3" -> "Dune.epub"... */
    Map<String, String> see() throws Exception;
}
