package com.foobnix.webdav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.ebookdroid.common.settings.books.SharedBooks;
import org.json.JSONObject;
import org.junit.Test;
import org.yggdrasil.LinkedJSONObject;

/**
 * A book opens at once, at the page known here, and goes to the page another device read last when
 * that one arrives. For weeks it never went: the newest read was looked for in every progress file
 * but the one all devices share, and the page shown on opening, dated "now", beat the other
 * device's read in the merge.
 */
public class OpenReadTest {

    private static final String BOOK = "a book.pdf";
    private static final String PROGRESS = "app-Progress.json";
    private static final long NOW = 1_700_000_000_000L;
    private static final long HOUR = 60L * 60 * 1000;
    /** Read here to page 5 yesterday, then on the other device to page 50 an hour ago. */
    private static final long HERE = NOW - 24 * HOUR;
    private static final long THERE = NOW - HOUR;

    private static String record(int page, long time, String device) throws Exception {
        return new JSONObject().put(BOOK, new JSONObject().put("p", page / 100.0).put("t", time).put("dv", device)).toString();
    }

    /** The shared file after a sync, and the page the open book goes to by it. */
    private static int pageAfterSync(OpenRead read, int pageHere, long recordTime) throws Exception {
        final String base = record(5, HERE, "phone");
        final String merged = ProfileMerge.merge(PROGRESS, base, record(pageHere, recordTime, "phone"), record(50, THERE, "tablet"));
        final long newest = SharedBooks.readTime(new LinkedJSONObject(merged), BOOK, NOW);
        final int page = (int) Math.round(new JSONObject(merged).getJSONObject(BOOK).getDouble("p") * 100);
        if (newest > 0 && !read.moved() && JumpRule.decide(read.knownBefore, pageHere, newest, page, false) == JumpRule.JUMP) {
            return page;
        }
        return pageHere;
    }

    @Test
    public void openingGoesToThePageReadLastOnTheOtherDevice() throws Exception {
        final OpenRead read = new OpenRead(HERE);
        assertTrue(read.keepsTime(5));
        read.shown(5);
        // the first page kept its time, so the other device's read wins the merge
        assertEquals(50, pageAfterSync(read, 5, HERE));
    }

    @Test
    public void aPageTurnedMeanwhileStays() throws Exception {
        final OpenRead read = new OpenRead(HERE);
        read.shown(5);
        assertFalse("turning a page is a read", read.keepsTime(6));
        read.shown(6);
        assertTrue(read.moved());
        assertEquals(6, pageAfterSync(read, 6, NOW));
    }

    @Test
    public void nothingNewerStaysToo() {
        // the shared file has this device's own last read: the one known before opening
        assertEquals(JumpRule.STAY, JumpRule.decide(HERE, 5, HERE, 7, false));
    }

    @Test
    public void positionsInBeforeTheFirstPageWaitForIt() {
        // a small file and a slow book: the reader has no page yet to go from
        final OpenRead read = new OpenRead(HERE);
        read.answered(true);
        assertFalse(read.canJudge());
        assertTrue("the first page still keeps its time", read.keepsTime(5));
        assertTrue(read.shown(5));
        assertTrue(read.canJudge());
        assertFalse("the first page comes once", read.shown(5));
    }

    @Test
    public void theFirstPageAloneWaitsForThePositions() {
        final OpenRead read = new OpenRead(HERE);
        read.shown(5);
        assertFalse(read.canJudge());
        read.answered(true);
        assertTrue(read.canJudge());
    }

    @Test
    public void theFirstPageShownAgainKeepsItsTime() {
        final OpenRead read = new OpenRead(HERE);
        read.shown(5);
        assertTrue(read.keepsTime(5));
        read.shown(5);
        assertFalse(read.moved());
    }

    @Test
    public void backOnTheFirstPageIsARead() {
        final OpenRead read = new OpenRead(HERE);
        read.shown(5);
        read.shown(6);
        assertFalse(read.keepsTime(5));
        read.shown(5);
        assertTrue(read.moved());
    }

    @Test
    public void itIsJudgedOnce() {
        final OpenRead read = new OpenRead(HERE);
        read.shown(5);
        read.answered(true);
        assertFalse(read.over());
        read.end();
        assertFalse("judged once", read.canJudge());
        assertTrue(read.over());
        assertFalse(read.keepsTime(5));
        assertFalse("not turned by the reader", read.moved());
    }

    @Test
    public void aSyncThatFailedSaysNothingAboutThePositions() {
        // opened before the network was back: the page must not be dated by a sync that never was
        final OpenRead read = new OpenRead(HERE);
        assertTrue("a touch is held for the answer", read.awaitsAnswer());
        read.answered(false);
        assertFalse("and no longer", read.awaitsAnswer());
        read.shown(5);
        assertFalse(read.canJudge());
        assertTrue(read.keepsTime(5));
        // a later pull brings them
        read.answered(true);
        assertTrue(read.canJudge());
    }

    @Test
    public void aFullSyncBringsThemWithoutAnAnswer() throws Exception {
        // coming back to the app starts a full sync, and a book opened during it gets no sync of its own
        final OpenRead read = new OpenRead(HERE);
        read.noSync();
        assertTrue("the shared file is looked at", read.mustLook());
        read.shown(5);
        read.found(HERE);
        assertFalse("only this device's own last read there", read.canJudge());
        assertTrue(read.keepsTime(5));
        read.found(THERE);
        assertFalse(read.mustLook());
        assertTrue(read.canJudge());
        assertEquals(50, pageAfterSync(read, 5, HERE));
    }

    @Test
    public void aReadThatComesAfterTheBookStayedIsStillFollowed() throws Exception {
        // the server had nothing newer, so the book stayed; an hour later the other device's read
        // arrives, made before this one was opened: nothing was read here, so it is the newer one
        final OpenRead read = new OpenRead(HERE);
        read.shown(5);
        read.answered(true);
        read.end();
        assertEquals(50, pageAfterSync(read, 5, HERE));
    }

    @Test
    public void aPageTurnedEndsTheWait() {
        // offline, or a full sync that never says a word: the open does not wait for ever, and a
        // later pull is judged by the page turned (BookSync.follow)
        final OpenRead read = new OpenRead(HERE);
        read.noSync();
        read.shown(5);
        assertFalse(read.canJudge());
        read.shown(6);
        assertTrue(read.canJudge());
        read.end();
        assertFalse(read.isWaiting());
    }
}
