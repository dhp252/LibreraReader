package com.foobnix;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.ebookdroid.common.settings.books.SharedBooks;
import org.junit.Before;
import org.junit.Test;
import org.yggdrasil.LinkedJSONObject;

/**
 * The two rules the progress store turns on, kept away from the files and the database so they
 * can be stated plainly: which device's record of a book wins, and when a book is worth
 * writing again.
 */
public class TestSharedBooksProgress {

    private static final long NOW = 1_700_000_000_000L;
    private static final long HOUR = 60L * 60 * 1000;

    @Before
    public void clearWriteHistory() {
        SharedBooks.written.clear();
    }

    @Test
    public void theNewestRecordCarriesThePosition() {
        long[] times = {NOW - 5 * HOUR, NOW - HOUR, NOW - 3 * HOUR};
        assertEquals(1, SharedBooks.newestRecord(times, NOW));
    }

    @Test
    public void nothingToChooseFromIsSaidSo() {
        assertEquals(-1, SharedBooks.newestRecord(new long[0], NOW));
    }

    @Test
    public void theOnlyRecordWinsEvenWhenItIsOld() {
        assertEquals(0, SharedBooks.newestRecord(new long[]{NOW - 400 * HOUR}, NOW));
    }

    @Test
    public void aRecordFromTheFutureDoesNotWin() {
        // A device with its clock set a year forward would otherwise hold every book for good.
        long[] times = {NOW - HOUR, NOW + 365 * 24 * HOUR};
        assertEquals(0, SharedBooks.newestRecord(times, NOW));
    }

    @Test
    public void aClockAnHourFastIsStillBelieved() {
        // Clocks disagree by minutes all the time; only the absurd is passed over.
        long[] times = {NOW - HOUR, NOW + HOUR};
        assertEquals(1, SharedBooks.newestRecord(times, NOW));
    }

    @Test
    public void everyRecordFromTheFutureLeavesNothingToChoose() {
        long[] times = {NOW + 400 * HOUR, NOW + 500 * HOUR};
        assertEquals(-1, SharedBooks.newestRecord(times, NOW));
    }

    @Test
    public void theLaterOfTwoEqualTimesWins() {
        long[] times = {NOW, NOW};
        assertEquals(1, SharedBooks.newestRecord(times, NOW));
    }

    @Test
    public void aBookIsWrittenOnceForOneContent() {
        assertTrue(SharedBooks.hasChanged("book.epub", 111));
        assertFalse(SharedBooks.hasChanged("book.epub", 111));
    }

    @Test
    public void aBookMovedOnIsWrittenAgain() {
        assertTrue(SharedBooks.hasChanged("book.epub", 111));
        assertTrue(SharedBooks.hasChanged("book.epub", 222));
        assertFalse(SharedBooks.hasChanged("book.epub", 222));
    }

    @Test
    public void oneBookDoesNotSpeakForAnother() {
        // The last written content used to be held in a single slot shared by every book, so a
        // book could be skipped because a different one had just been written.
        assertTrue(SharedBooks.hasChanged("first.epub", 111));
        assertTrue(SharedBooks.hasChanged("second.epub", 222));
        assertFalse(SharedBooks.hasChanged("first.epub", 111));
        assertTrue(SharedBooks.hasChanged("first.epub", 333));
    }

    @Test
    public void aBookReturnedToItsOldPlaceIsWrittenAgain() {
        assertTrue(SharedBooks.hasChanged("book.epub", 111));
        assertTrue(SharedBooks.hasChanged("book.epub", 222));
        assertTrue(SharedBooks.hasChanged("book.epub", 111));
    }

    // the shared file, read past the cache for a book just opened (OpenPositions)

    @Test
    public void whenABookWasReadLast() {
        final LinkedJSONObject all = new LinkedJSONObject("{\"a.pdf\":{\"p\":0.5,\"t\":" + (NOW - HOUR) + "},\"b.pdf\":{\"p\":0.1}}");
        assertEquals(NOW - HOUR, SharedBooks.readTime(all, "a.pdf", NOW));
        assertEquals("never dated", 0, SharedBooks.readTime(all, "b.pdf", NOW));
        assertEquals("never read", 0, SharedBooks.readTime(all, "c.pdf", NOW));
        assertEquals(0, SharedBooks.readTime(null, "a.pdf", NOW));
    }

    @Test
    public void aReadDatedByAWrongClockIsPassedOver() {
        final LinkedJSONObject all = new LinkedJSONObject("{\"a.pdf\":{\"t\":" + (NOW + 25 * HOUR) + "},\"b.pdf\":{\"t\":" + (NOW + HOUR) + "}}");
        assertEquals(0, SharedBooks.readTime(all, "a.pdf", NOW));
        assertEquals("a clock a little fast", NOW + HOUR, SharedBooks.readTime(all, "b.pdf", NOW));
    }

    /** Closed before the reader turned a page, after a sync brought where another device was. */
    @Test
    public void savingAPageJustOpenedKeepsTheOtherDevicesRead() {
        final LinkedJSONObject mine = new LinkedJSONObject("{\"p\":0.05,\"pt\":\"old\",\"t\":100,\"dv\":\"phone\",\"z\":150}");
        SharedBooks.keepRead(mine, new LinkedJSONObject("{\"p\":0.5,\"t\":200,\"dv\":\"tablet\",\"z\":100}"));
        assertEquals(0.5, mine.getDouble("p"), 0);
        assertEquals(200, mine.getLong("t"));
        assertEquals("tablet", mine.getString("dv"));
        assertFalse("the text of the page left behind", mine.has("pt"));
        assertEquals("how this device shows it is its own", 150, mine.getInt("z"));
    }
}
