package com.foobnix.ai;

import org.json.JSONObject;

/** Lets the web app read and write {@code ai/<book>.json} as the phone app does; the phone's own store keeps it in a file. */
public final class AiDoor {

    private AiDoor() {
    }

    /** The results of a book; an empty one for an empty text and for one that cannot be read, as in the phone's store. */
    public static AiStore.Book book(String json) {
        try {
            return json.isEmpty() ? new AiStore.Book() : AiStore.Book.fromJson(json);
        } catch (RuntimeException e) {
            return new AiStore.Book();
        }
    }

    /** The key passages of a chapter as they stand in the file. */
    public static JSONObject json(AiStore.Chapter chapter) {
        final AiStore.Book book = new AiStore.Book();
        book.putChapter(chapter);
        return new JSONObject(book.toJson()).getJSONArray("highlights").getJSONObject(0);
    }
}
