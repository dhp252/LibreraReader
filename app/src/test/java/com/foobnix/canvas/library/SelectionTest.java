package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public class SelectionTest {

    @Test
    public void startTicksTheFirstBook() {
        final Selection s = new Selection();
        assertFalse(s.isActive());
        assertEquals(0, s.count());
        s.start("/a.epub");
        assertTrue(s.isActive());
        assertTrue(s.isSelected("/a.epub"));
        assertFalse(s.isSelected("/b.epub"));
        assertEquals(1, s.count());
        assertEquals("/a.epub", s.single());
    }

    @Test
    public void startWhileSelectingOnlyTicks() {
        final Selection s = new Selection();
        s.start("/a.epub");
        s.start("/b.epub");
        s.start("/a.epub");
        assertEquals(Arrays.asList("/a.epub", "/b.epub"), s.paths());
        assertNull(s.single());
    }

    @Test
    public void toggleTicksAndUnticks() {
        final Selection s = new Selection();
        s.start("/a.epub");
        assertTrue(s.toggle("/b.epub"));
        assertEquals(2, s.count());
        assertFalse(s.toggle("/a.epub"));
        assertEquals(Collections.singletonList("/b.epub"), s.paths());
        assertTrue(s.isActive());
    }

    @Test
    public void untickingTheLastEnds() {
        final Selection s = new Selection();
        s.start("/a.epub");
        assertFalse(s.toggle("/a.epub"));
        assertFalse(s.isActive());
        assertEquals(0, s.count());
        assertTrue(s.paths().isEmpty());
    }

    @Test
    public void toggleDoesNothingWhenNotSelecting() {
        final Selection s = new Selection();
        assertFalse(s.toggle("/a.epub"));
        assertFalse(s.isActive());
        assertFalse(s.isSelected("/a.epub"));
    }

    @Test
    public void endForgetsTicks() {
        final Selection s = new Selection();
        s.start("/a.epub");
        s.toggle("/b.epub");
        s.end();
        assertFalse(s.isActive());
        assertFalse(s.isSelected("/a.epub"));
        s.start("/c.epub");
        assertEquals(Collections.singletonList("/c.epub"), s.paths());
    }

    @Test
    public void removeAllTakesGoneBooksOff() {
        final Selection s = new Selection();
        s.start("/a.epub");
        s.toggle("/b.epub");
        s.removeAll(Collections.singletonList("/a.epub"));
        assertEquals(Collections.singletonList("/b.epub"), s.paths());
        s.removeAll(Collections.singletonList("/b.epub"));
        assertFalse(s.isActive());
    }

    @Test
    public void listenerHearsEachChange() {
        final Selection s = new Selection();
        final List<Integer> heard = new ArrayList<>();
        s.setListener(sel -> heard.add(sel.count()));
        s.start("/a.epub");
        s.start("/a.epub"); // already ticked: no change
        s.toggle("/b.epub");
        s.toggle("/b.epub");
        s.end();
        s.end(); // already ended
        assertEquals(Arrays.asList(1, 2, 1, 0), heard);
    }

    @Test
    public void favouriteAddsUnlessAllAreFavourites() {
        assertTrue(Selection.favouriteAddsAll(new boolean[]{false, false}));
        assertTrue(Selection.favouriteAddsAll(new boolean[]{true, false}));
        assertFalse(Selection.favouriteAddsAll(new boolean[]{true, true}));
        assertTrue(Selection.favouriteAddsAll(new boolean[0]));
    }

    @Test
    public void tagsOnAllIsTheCommonPart() {
        final Set<String> all = Selection.tagsOnAll(Arrays.asList(
                Arrays.asList("fantasy", "to read"),
                Arrays.asList("to read", "fantasy", "loaned"),
                Collections.singletonList("to read")));
        assertEquals(Collections.singleton("to read"), all);
        assertTrue(Selection.tagsOnAll(new ArrayList<List<String>>()).isEmpty());
        assertTrue(Selection.tagsOnAll(Arrays.asList(Collections.singletonList("x"), null)).isEmpty());
    }

    @Test
    public void tagsAfterAddsTickedAndDropsOnlyCommonUnticked() {
        final List<String> wereOnAll = Collections.singletonList("to read");
        // "to read" unticked: off every book; "fantasy" (on some books only) left as it was; "new" added
        assertEquals(Arrays.asList("fantasy", "new"),
                Selection.tagsAfter(Arrays.asList("fantasy", "to read"), wereOnAll, Collections.singletonList("new")));
        assertEquals(Collections.singletonList("new"),
                Selection.tagsAfter(Collections.singletonList("to read"), wereOnAll, Collections.singletonList("new")));
        // nothing changed in the dialog: nothing changes
        assertEquals(Arrays.asList("fantasy", "to read"),
                Selection.tagsAfter(Arrays.asList("fantasy", "to read"), wereOnAll, wereOnAll));
    }
}
