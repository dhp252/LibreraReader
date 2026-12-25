package com.foobnix.ai;

/** Lets the web app read {@code ai/<book>.json} as the phone app does; the phone's own store reads it from a file. */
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
}
