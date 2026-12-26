package com.foobnix.assist.pictures;

import com.foobnix.ai.AiStore;

import java.util.List;

/** Lets the web app make the request of the phone's {@code PictureJob}. */
public final class PictureDoor {

    private PictureDoor() {
    }

    public static List<PictureIdea> ideas(AiStore.Chapter chapter) {
        return PictureChapter.ideas(chapter);
    }
}
