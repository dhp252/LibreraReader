package com.foobnix.assist;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The old per-feature switches become the grouped ones: on when any old one it takes over was on. */
public class AssistGroupsTest {

    @Test
    public void offersFromAnyOldOffer() {
        assertFalse(AssistGroups.offers(false, false, false, false));
        assertTrue(AssistGroups.offers(true, false, false, false));
        assertTrue(AssistGroups.offers(false, true, false, false));
        assertTrue(AssistGroups.offers(false, false, true, false));
        assertTrue(AssistGroups.offers(false, false, false, true));
    }

    @Test
    public void remindersFromUseItOrReview() {
        assertFalse(AssistGroups.reminders(false, false));
        assertTrue(AssistGroups.reminders(true, false));
        assertTrue(AssistGroups.reminders(false, true));
    }

    @Test
    public void chipsFromAnyChipFeature() {
        assertFalse(AssistGroups.chips(false, false, false));
        assertTrue(AssistGroups.chips(true, false, false));
        assertTrue(AssistGroups.chips(false, true, false));
        assertTrue(AssistGroups.chips(false, false, true));
    }
}
