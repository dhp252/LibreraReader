package com.foobnix.assist;

/**
 * How the fifteen old per-feature switches (D-189) become the grouped ones of 2026-12-02 (DHP:
 * every tool shows in the ✦ menu; a switch only for what acts by itself). A grouped switch is on
 * when any old switch it takes over was on, so nobody loses an offer or a reminder they had. No
 * Android here.
 */
public final class AssistGroups {

    private AssistGroups() {
    }

    /** Offers while reading: pre-questions, the skeleton's first-open card, the edition's refresher card (and the old path switch). */
    public static boolean offers(boolean preQuestions, boolean skeleton, boolean path, boolean edition) {
        return preQuestions || skeleton || path || edition;
    }

    /** Reminders: Use it check-ins and spaced review, as cards in the book and banners on the main screen. */
    public static boolean reminders(boolean useIt, boolean review) {
        return useIt || review;
    }

    /** The chips in the selection box: In your terms, As a picture, Who is …? */
    public static boolean chips(boolean lens, boolean pictures, boolean fiction) {
        return lens || pictures || fiction;
    }
}
