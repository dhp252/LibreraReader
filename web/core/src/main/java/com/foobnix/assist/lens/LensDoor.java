package com.foobnix.assist.lens;

import com.foobnix.ai.AiStore;

import java.util.List;

/** Lets the web app make the requests of the phone's {@code LensJob}. */
public final class LensDoor {

    private LensDoor() {
    }

    public static List<LensIdea> ideas(AiStore.Chapter chapter) {
        return LensStore.ideas(chapter);
    }
}
