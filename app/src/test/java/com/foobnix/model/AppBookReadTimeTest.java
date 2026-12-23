package com.foobnix.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.foobnix.android.utils.LOG;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/** When a book's record is dated: the newest one wins on every device, so a page only shown must not be. */
public class AppBookReadTimeTest {

    private static final long LAST_READ = 1_700_000_000_000L;

    private MockedStatic<LOG> log;
    private AppBook book;

    @Before
    public void setUp() {
        log = Mockito.mockStatic(LOG.class, Mockito.withSettings().stubOnly());
        // the real methods on a record made without its constructor, which needs Android's resources
        book = Mockito.mock(AppBook.class, Mockito.withSettings().stubOnly().defaultAnswer(Mockito.CALLS_REAL_METHODS));
        book.t = LAST_READ;
        book.dv = "tablet";
    }

    @After
    public void tearDown() {
        log.close();
    }

    @Test
    public void aPageShownIsARead() {
        book.currentPageChanged(5, 100);
        assertTrue(book.t > LAST_READ);
        assertFalse(book.isTimeKept());
    }

    @Test
    public void thePageOpenedAtKeepsTheTimeUntilAnotherPage() {
        book.keepTime(5);
        book.currentPageChanged(5, 100);
        assertEquals(0.05, book.p, 0.001);
        assertEquals(LAST_READ, book.t);
        assertEquals("tablet", book.dv);
        assertTrue(book.isTimeKept());

        book.currentPageChanged(6, 100);
        assertTrue(book.t > LAST_READ);
        assertFalse(book.isTimeKept());
    }

    @Test
    public void comingBackToThePageLeftIsNotARead() {
        // read here to page 5, the screen went off, the other device read on; the record's own
        // page shown again must not beat that read
        book.currentPageChanged(5, 100);
        book.t = LAST_READ;
        book.keepTime(5);
        book.currentPageChanged(5, 100);
        assertEquals(LAST_READ, book.t);
    }

    @Test
    public void theReadingToolsStillKnowTheBookWasOpen() {
        book.path = "/books/only shown.pdf";
        assertEquals("as the record says before a page shows", LAST_READ, book.lastRead());
        book.keepTime(5);
        book.currentPageChanged(5, 100);
        assertEquals(LAST_READ, book.t);
        assertTrue("no welcome back on the second page", book.lastRead() > LAST_READ);

        // the library loads the record anew: opened again, still no welcome back
        final AppBook loaded = Mockito.mock(AppBook.class, Mockito.withSettings().stubOnly().defaultAnswer(Mockito.CALLS_REAL_METHODS));
        loaded.path = "only shown.pdf";
        loaded.t = LAST_READ;
        assertTrue(loaded.lastRead() > LAST_READ);
        loaded.path = "another.pdf";
        assertEquals(LAST_READ, loaded.lastRead());
    }

    @Test
    public void aPageFollowedIsStillTheOtherDevicesRead() {
        final AppBook there = Mockito.mock(AppBook.class, Mockito.withSettings().stubOnly().defaultAnswer(Mockito.CALLS_REAL_METHODS));
        there.p = 0.5f;
        there.t = LAST_READ + 1000;
        there.dv = "phone";
        book.follow(there, 50);
        book.currentPageChanged(50, 100);
        assertEquals(LAST_READ + 1000, book.t);
        assertEquals("phone", book.dv);
        assertTrue(book.isTimeKept());
    }

    @Test
    public void aBookOpenedAnewForgetsTheLastReadersPage() {
        // closed before the positions came, then opened from a bookmark on the same page
        book.keepTime(5);
        book.currentPageChanged(5, 100);
        book.opened();
        assertFalse(book.isTimeKept());
        book.currentPageChanged(5, 100);
        assertTrue(book.t > LAST_READ);
    }
}
