package com.foobnix.bookmap;

import org.json.JSONObject;

/** Lets the web app read and write {@code ai/map/<book>.json} as the phone app does; the phone's own store keeps it in a file. */
public final class MapDoor {

    private MapDoor() {
    }

    /** The map of a book; an empty one for an empty text and for one that cannot be read, as in the phone's store. */
    public static MapBook book(String json) {
        try {
            return MapBook.fromJson(json);
        } catch (RuntimeException e) {
            return new MapBook();
        }
    }

    /** A chapter as it stands in the file. */
    public static JSONObject json(MapBook.Chapter chapter) {
        return chapter.toJson();
    }

    /** What the whole-book step made, as it stands in the file ({@link MapBook#BOOK}). */
    public static JSONObject json(MapBook book) {
        return book.bookJson();
    }

    /** The size of a chapter's parts in the requests of the phone's {@code MapJob}. */
    public static int partChars(int maxChars) {
        return Math.min(maxChars, 20000);
    }
}
