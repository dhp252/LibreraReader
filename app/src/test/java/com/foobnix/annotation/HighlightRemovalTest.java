package com.foobnix.annotation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.foobnix.annotation.HighlightRemoval.Item;
import com.foobnix.annotation.HighlightRemoval.Scope;
import com.foobnix.pdf.info.model.AnnotationType;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class HighlightRemovalTest {

    private static final int RED = 0xffff6666;
    private static final int BLUE = 0xff2ea8e5;
    private static final int YELLOW = 0xffffd400;
    private static final Set<Integer> AI = new HashSet<>(Arrays.asList(RED, BLUE));

    private static Item item(AnnotationType type, int color, String author) {
        return new Item(type, color, author);
    }

    @Test
    public void anAiAuthorMakesItTheAis() {
        assertTrue(HighlightRemoval.isAi(item(AnnotationType.HIGHLIGHT, YELLOW, "Yggdrasil AI"), AI));
        assertTrue(HighlightRemoval.isAi(item(AnnotationType.HIGHLIGHT, YELLOW, " yggdrasil ai "), AI));
    }

    @Test
    public void anotherAuthorIsNeverTheAisEvenInAnAiColor() {
        assertFalse(HighlightRemoval.isAi(item(AnnotationType.HIGHLIGHT, RED, "Alice"), AI));
    }

    @Test
    public void withoutAuthorAnAiColorHighlightIsTheAis() {
        assertTrue(HighlightRemoval.isAi(item(AnnotationType.HIGHLIGHT, RED, null), AI));
        assertTrue(HighlightRemoval.isAi(item(AnnotationType.HIGHLIGHT, 0x2ea8e5, ""), AI));
        assertFalse(HighlightRemoval.isAi(item(AnnotationType.HIGHLIGHT, YELLOW, null), AI));
        assertFalse(HighlightRemoval.isAi(item(AnnotationType.HIGHLIGHT, 0, null), AI));
    }

    @Test
    public void onlyHighlightsCanBeTheAis() {
        assertFalse(HighlightRemoval.isAi(item(AnnotationType.UNDERLINE, RED, null), AI));
        assertFalse(HighlightRemoval.isAi(item(AnnotationType.INK, RED, "Yggdrasil AI"), AI));
    }

    @Test
    public void allMarkupTakesTheThreeTextToolsOnly() {
        assertTrue(HighlightRemoval.matches(Scope.ALL_MARKUP, item(AnnotationType.HIGHLIGHT, YELLOW, null), AI));
        assertTrue(HighlightRemoval.matches(Scope.ALL_MARKUP, item(AnnotationType.UNDERLINE, YELLOW, null), AI));
        assertTrue(HighlightRemoval.matches(Scope.ALL_MARKUP, item(AnnotationType.STRIKEOUT, YELLOW, null), AI));
        assertFalse(HighlightRemoval.matches(Scope.ALL_MARKUP, item(AnnotationType.INK, YELLOW, null), AI));
        assertFalse(HighlightRemoval.matches(Scope.ALL_MARKUP, item(AnnotationType.TEXT, 0, null), AI));
        assertFalse(HighlightRemoval.matches(Scope.ALL_MARKUP, item(AnnotationType.LINK, 0, null), AI));
        assertFalse(HighlightRemoval.matches(Scope.ALL_MARKUP, null, AI));
    }

    @Test
    public void indexesGoHighestFirst() {
        final List<Item> page = Arrays.asList(
                item(AnnotationType.HIGHLIGHT, RED, "Yggdrasil AI"),  // 0 AI
                item(AnnotationType.INK, 0, null),                    // 1 pen
                item(AnnotationType.HIGHLIGHT, YELLOW, null),         // 2 reader's
                item(AnnotationType.HIGHLIGHT, BLUE, null),           // 3 old AI save
                item(AnnotationType.UNDERLINE, BLUE, null));          // 4 underline
        assertEquals(Arrays.asList(3, 0), HighlightRemoval.indexesToDelete(page, Scope.AI_ONLY, AI));
        assertEquals(Arrays.asList(4, 3, 2, 0), HighlightRemoval.indexesToDelete(page, Scope.ALL_MARKUP, AI));
        assertEquals(2, HighlightRemoval.count(page, Scope.AI_ONLY, AI));
        assertEquals(4, HighlightRemoval.count(page, Scope.ALL_MARKUP, AI));
    }

    @Test
    public void aPageWithNothingToRemoveGivesNothing() {
        assertTrue(HighlightRemoval.indexesToDelete(new ArrayList<Item>(), Scope.ALL_MARKUP, AI).isEmpty());
    }

    @Test
    public void itemsTolerateShortColorAndAuthorLists() {
        final List<Item> items = HighlightRemoval.items(
                Arrays.asList(AnnotationType.HIGHLIGHT, AnnotationType.HIGHLIGHT, AnnotationType.HIGHLIGHT),
                Arrays.asList(RED), Arrays.asList((String) null, "Yggdrasil AI"));
        assertEquals(3, items.size());
        assertEquals(RED, items.get(0).color);
        assertEquals(0, items.get(2).color);
        assertEquals("Yggdrasil AI", items.get(1).author);
        assertEquals(null, items.get(2).author);
    }

    @Test
    public void userMarksTakeEveryPageMarkButTheAisSigned() {
        final HighlightRemoval.Scope u = HighlightRemoval.Scope.USER_MARKS;
        for (AnnotationType t : new AnnotationType[]{AnnotationType.HIGHLIGHT, AnnotationType.UNDERLINE,
                AnnotationType.STRIKEOUT, AnnotationType.SQUIGGLY, AnnotationType.INK, AnnotationType.TEXT,
                AnnotationType.FREETEXT, AnnotationType.SQUARE, AnnotationType.CIRCLE, AnnotationType.LINE,
                AnnotationType.POLYGON, AnnotationType.POLYLINE, AnnotationType.CARET, AnnotationType.STAMP}) {
            assertTrue(t.name(), HighlightRemoval.matches(u, item(t, YELLOW, null), AI));
            assertTrue(t.name(), HighlightRemoval.matches(u, item(t, YELLOW, "Alice"), AI));
        }
        // the AI's signature keeps a highlight; an AI colour alone does not (DHP's own orange)
        assertFalse(HighlightRemoval.matches(u, item(AnnotationType.HIGHLIGHT, RED, "Yggdrasil AI"), AI));
        assertTrue(HighlightRemoval.matches(u, item(AnnotationType.HIGHLIGHT, RED, null), AI));
    }

    @Test
    public void userMarksNeverTakeWhatBelongsToTheDocument() {
        final HighlightRemoval.Scope u = HighlightRemoval.Scope.USER_MARKS;
        for (AnnotationType t : new AnnotationType[]{AnnotationType.LINK, AnnotationType.WIDGET, AnnotationType.POPUP,
                AnnotationType.FILEATTACHMENT, AnnotationType.SOUND, AnnotationType.MOVIE, AnnotationType.SCREEN,
                AnnotationType.PRINTERMARK, AnnotationType.TRAPNET, AnnotationType.WATERMARK, AnnotationType.A3D,
                AnnotationType.REDACT, AnnotationType.RICHMEDIA, AnnotationType.PROJECTION, AnnotationType.UNKNOWN}) {
            assertFalse(t.name(), HighlightRemoval.matches(u, item(t, YELLOW, null), AI));
        }
        assertFalse(HighlightRemoval.matches(u, null, AI));
    }
}
