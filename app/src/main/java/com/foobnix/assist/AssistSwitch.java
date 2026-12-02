package com.foobnix.assist;

import com.foobnix.model.AppState;

/**
 * The switches of assisted reading since 2026-12-02 (DHP chose Layout A): every tool shows in the
 * ✦ menu and sends nothing until it is tapped, so a switch is left only where something happens
 * by itself. Six are on Preferences › Assisted reading; X-ray style and Updated margin marks are
 * display options in AI settings › Highlights.
 * <p>
 * Stored in {@link AppState} (synced, merged per field by SharedSettings). Four reuse an old
 * field whose meaning they keep (recap, recall, reads you, X-ray, updated), so an older APK on
 * another device reads the same value; Offers, Reminders and Chips are new fields, filled once from
 * the old switches ({@link AssistGroups}) the first time this version reads them. All off on a new
 * install, as before.
 */
public enum AssistSwitch {
    /** The recap sheet on reopening a book after a break. */
    RECAP,
    /** Pre-questions at a chapter's start, the skeleton's first-open card, the edition's refresher card. */
    OFFERS,
    /** The blank-page recall offered on a chapter's last page. */
    RECALL_OFFER,
    /** Use it check-ins and spaced review: cards in the book, banners on the main screen. */
    REMINDERS,
    /** In your terms, As a picture and Who is …? in the selection box. */
    CHIPS,
    /** The book reads you back: page times (and eye readings with Eye mode), the strip and its cards. */
    READS_YOU,
    /** AI settings › Highlights: key passages drawn the X-ray way. */
    XRAY_STYLE,
    /** AI settings › Highlights: the margin marks of "The book, updated". */
    UPDATED_MARKS;

    /** The six of Preferences › Assisted reading, in their order. */
    public static final AssistSwitch[] PAGE = {RECAP, OFFERS, RECALL_OFFER, REMINDERS, CHIPS, READS_YOU};

    public boolean isOn() {
        return get(AppState.get(), this);
    }

    public void set(boolean on) {
        set(AppState.get(), this, on);
    }

    static boolean get(AppState s, AssistSwitch f) {
        grouped(s);
        switch (f) {
            case RECAP:
                return s.isAssistRecap;
            case OFFERS:
                return s.isAssistOffers;
            case RECALL_OFFER:
                return s.isAssistRecall;
            case REMINDERS:
                return s.isAssistReminders;
            case CHIPS:
                return s.isAssistChips;
            case READS_YOU:
                return s.isAssistReadsYou;
            case XRAY_STYLE:
                return s.isAssistXray;
            case UPDATED_MARKS:
                return s.isAssistUpdated;
            default:
                return false;
        }
    }

    static void set(AppState s, AssistSwitch f, boolean on) {
        grouped(s);
        switch (f) {
            case RECAP:
                s.isAssistRecap = on;
                break;
            case OFFERS:
                s.isAssistOffers = on;
                break;
            case RECALL_OFFER:
                s.isAssistRecall = on;
                break;
            case REMINDERS:
                s.isAssistReminders = on;
                break;
            case CHIPS:
                s.isAssistChips = on;
                break;
            case READS_YOU:
                s.isAssistReadsYou = on;
                break;
            case XRAY_STYLE:
                s.isAssistXray = on;
                break;
            case UPDATED_MARKS:
                s.isAssistUpdated = on;
                break;
            default:
                break;
        }
    }

    /** Once: the new grouped fields from the old per-feature ones (kept as they are for older APKs). */
    static void grouped(AppState s) {
        if (s == null || s.isAssistGrouped) {
            return;
        }
        s.isAssistOffers = AssistGroups.offers(s.isAssistPreQuestions, s.isAssistSkeleton, s.isAssistPath, s.isAssistEdition);
        s.isAssistReminders = AssistGroups.reminders(s.isAssistUseIt, s.isAssistReview);
        s.isAssistChips = AssistGroups.chips(s.isAssistLens, s.isAssistPictures, s.isAssistFiction);
        s.isAssistGrouped = true;
    }
}
