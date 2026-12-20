package com.foobnix.annotation;

import com.foobnix.ai.AiCategory;
import com.foobnix.ai.AiStore;
import com.foobnix.ai.BookChapters;
import com.foobnix.assist.skeleton.SkeletonData;
import com.foobnix.assist.skeleton.SkeletonModel;
import com.foobnix.assist.skeleton.SkeletonParts;
import com.foobnix.bookmap.MapBook;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AiMarkdownTest {

    private static final AiMarkdown.Names NAMES = c -> c == AiCategory.MAIN ? "Main idea"
            : c == AiCategory.EVIDENCE ? "Evidence" : c.code;

    private static AiStore.Book book() {
        final AiStore.Book b = new AiStore.Book();
        final List<AiStore.Idea> ideas = Arrays.asList(
                new AiStore.Idea(1, "Free exchange makes wealth grow.", AiCategory.MAIN, -1, true, 10),
                new AiStore.Idea(2, "Pin makers make 4800 pins a day.", AiCategory.EVIDENCE, 1, true, 11),
                new AiStore.Idea(3, "Markets limit the division of labour.", AiCategory.MAIN, -1, false, -1));
        final List<AiStore.Quote> quotes = Arrays.asList(
                new AiStore.Quote("The division of labour is the cause.", 10, AiCategory.MAIN, 1),
                new AiStore.Quote("Ten men made 48,000 pins.", 11, AiCategory.EVIDENCE, 2));
        b.putChapter(new AiStore.Chapter("two#0", "Two", "m", 5, quotes, ideas, new ArrayList<AiStore.Quote>(), false));
        // marked first, but the book has it first
        b.putChapter(new AiStore.Chapter("one#0", "One", "m", 6, Collections.singletonList(
                new AiStore.Quote("An old key passage.", 2, AiCategory.CAVEAT))));
        b.putSummary(new AiStore.Summary(AiStore.BOOK, "Book", "The whole book in short.\nSecond line.", "m", 1));
        b.putSummary(new AiStore.Summary("two#0", "Two", "Chapter two in short.", "m", 1));
        return b;
    }

    private static List<AiMarkdown.Chapter> order() {
        return Arrays.asList(new AiMarkdown.Chapter("one#0", "One"), new AiMarkdown.Chapter("two#0", "Two"));
    }

    @Test
    public void ideasNestUnderTheIdeaTheySupportWithTheirKeySentences() {
        final String md = AiMarkdown.bottom(book(), order(), null, NAMES);
        assertTrue(md, md.contains("\n## Ideas by chapter\n"));
        assertTrue("book order, not marking order", md.indexOf("### One") < md.indexOf("### Two"));
        assertTrue(md, md.contains("\n**In short:** Chapter two in short.\n"));
        assertTrue(md, md.contains("- **🟥 Main idea:** Free exchange makes wealth grow. (p. 11)\n"
                + "  > The division of labour is the cause.\n"
                + "  - **🟦 Evidence:** Pin makers make 4800 pins a day. (p. 12)\n"
                + "    > Ten men made 48,000 pins.\n"));
        assertTrue(md, md.contains("- **🟥 Main idea:** Markets limit the division of labour. *(not found in the text)*\n"));
        // key passages from before ideas: each sentence with its category
        assertTrue(md, md.contains("> An old key passage.\n\np. 3 · 🟧 caveat\n"));
        assertFalse("the whole-book summary goes on top", md.contains("whole book in short"));
    }

    @Test
    public void summaryAndSkeletonGoOnTop() {
        final List<BookChapters.Entry> toc = Arrays.asList(
                new BookChapters.Entry("Introduction", 0, 2),
                new BookChapters.Entry("Book I", 0, 10),
                new BookChapters.Entry("Of Labour", 1, 11),
                new BookChapters.Entry("Of Money", 1, 20),
                new BookChapters.Entry("Conclusion", 0, 30));
        final List<SkeletonParts.Part> parts = SkeletonParts.group(toc, 40);
        final SkeletonData d = new SkeletonData();
        d.line = "Free exchange makes wealth grow.";
        d.paragraph = "The long version of the thesis.";
        d.note = "Smith saves his conclusion for the end.";
        d.conclusion = parts.get(parts.size() - 1).range.key;
        d.partLines.put(parts.get(1).range.key, "How work is split");
        d.optional.add(parts.get(0).range.key);
        d.chapterLines.put(parts.get(1).chapters.get(0).key, "Splitting work multiplies output");
        final SkeletonModel m = SkeletonModel.build(parts, d, -1, 0);

        final String md = AiMarkdown.top(book(), m);
        assertTrue(md, md.startsWith("\n## Book in short\n\nThe whole book in short.\nSecond line.\n"));
        assertTrue(md, md.contains("\n## Skeleton\n\n**Free exchange makes wealth grow.**\n\nThe long version of the thesis.\n"));
        assertTrue(md, md.contains("\n*Smith saves his conclusion for the end.*\n"));
        assertTrue(md, md.contains("- **Introduction** *(optional background)*\n"));
        assertTrue(md, md.contains("- **Book I** — How work is split\n  - Of Labour — Splitting work multiplies output\n  - Of Money\n"));
        assertTrue(md, md.contains("- **Conclusion** *(conclusion)*\n"));
        assertEquals("nothing stored, nothing written", "", AiMarkdown.top(new AiStore.Book(), null));
    }

    @Test
    public void bookMapListsThreadsKeyMomentsLinksAndChapters() {
        final MapBook map = new MapBook();
        map.premise = "A man reinvents himself to win back a lost love.";
        final MapBook.Chapter one = map.chapterOrNew("one#0");
        one.n = 1;
        one.title = "One";
        one.moments.add(new MapBook.Moment(Collections.singletonList("Gatsby"), MapBook.INTRODUCE, "Gatsby's parties",
                "In his blue gardens men and girls came and went.", 39, 0.2));
        final MapBook.Chapter five = map.chapterOrNew("five#0");
        five.n = 5;
        five.title = "Five";
        five.moments.add(new MapBook.Moment(Arrays.asList("Gatsby", "Daisy"), MapBook.TURN, "They meet again", "", -1, 0.5));
        map.lanes.add(new MapBook.Lane("l1", "Gatsby", "the self-made host", null));
        map.key.add("5.1");
        map.key.add("9.9");
        map.arcs.add(new MapBook.Arc("1.1", "5.1", MapBook.TURN, "the parties were for her"));
        map.arcs.add(new MapBook.Arc("1.1", "7.3", MapBook.TURN, "a moment that is not there"));

        final String md = AiMarkdown.bottom(null, null, map, NAMES);
        assertTrue(md, md.contains("\n## Book map\n\nA man reinvents himself to win back a lost love.\n"));
        assertTrue(md, md.contains("\n### Threads\n\n- **Gatsby** — the self-made host\n"));
        assertTrue(md, md.contains("\n### Key moments\n\n- *turn* They meet again (Five) · Gatsby, Daisy\n"));
        assertFalse("a key moment that is not in the map is left out", md.contains("9.9"));
        assertTrue(md, md.contains("\n### Links\n\n- Gatsby's parties → They meet again *(turn)*: the parties were for her\n"));
        assertFalse(md.contains("not there"));
        assertTrue(md, md.contains("\n#### One\n\n- *introduce* Gatsby's parties (One, p. 40) · Gatsby\n"
                + "  > In his blue gardens men and girls came and went.\n"));
        assertTrue("chapters in the book's order", md.indexOf("#### One") < md.indexOf("#### Five"));
    }

    @Test
    public void twoMapChaptersWithTheSameNumberKeepTheirOwnMoments() {
        // a map built in two runs whose layouts differ stores two chapters under one number: the
        // second one's moments were looked up in the first by id, and the export failed outright
        final MapBook map = new MapBook();
        final MapBook.Chapter a = map.chapterOrNew("three#0");
        a.n = 3;
        a.title = "Three";
        a.moments.add(new MapBook.Moment(Collections.singletonList("x"), MapBook.TURN, "Only moment of the first", "", -1, 0.1));
        final MapBook.Chapter b = map.chapterOrNew("three#1");
        b.n = 3;
        b.title = "Three again";
        b.moments.add(new MapBook.Moment(Collections.singletonList("x"), MapBook.TURN, "First of the second", "", -1, 0.1));
        b.moments.add(new MapBook.Moment(Collections.singletonList("x"), MapBook.TURN, "Second of the second", "", -1, 0.5));
        b.moments.add(new MapBook.Moment(Collections.singletonList("x"), MapBook.TURN, "Third of the second", "", -1, 0.9));

        final String md = AiMarkdown.bottom(null, null, map, NAMES);
        assertTrue(md, md.contains("\n#### Three again\n\n- *turn* First of the second (Three again) · x\n"
                + "- *turn* Second of the second (Three again) · x\n"
                + "- *turn* Third of the second (Three again) · x\n"));
        assertTrue(md, md.contains("\n#### Three\n\n- *turn* Only moment of the first (Three) · x\n"));
    }

    @Test
    public void aChapterWithoutATitleIsNeverNamedByItsKey() {
        // a book without a table of contents: 20-page blocks, stored without a title
        final AiStore.Book b = new AiStore.Book();
        final List<AiStore.Quote> quote = Collections.singletonList(new AiStore.Quote("A key passage.", 2, AiCategory.MAIN));
        b.putChapter(new AiStore.Chapter("@pages:0", "", "m", 1, quote));
        b.putChapter(new AiStore.Chapter("@pages:20", "", "m", 2, quote));
        b.putChapter(new AiStore.Chapter(BookChapters.FRONT, "", "m", 3, quote));
        b.putChapter(new AiStore.Chapter("gone#4", "", "m", 4, quote));
        // the layout names the first block by its pages, as the app's screens do
        final List<AiMarkdown.Chapter> order = Collections.singletonList(new AiMarkdown.Chapter("@pages:0", "Pages 1–20"));
        final String md = AiMarkdown.bottom(b, order, null, NAMES);
        assertTrue(md, md.contains("\n### Pages 1–20\n"));
        assertTrue(md, md.contains("\n### From page 21\n"));
        assertTrue(md, md.contains("\n### Before the first chapter\n"));
        assertTrue(md, md.contains("\n### Untitled chapter\n"));
        assertFalse(md, md.contains("@pages"));
        assertFalse(md, md.contains("@front"));
        assertFalse(md, md.contains("gone#4"));
    }

    @Test
    public void theExportPutsTheAiPartsAroundTheReadersMarks() {
        final MarkdownExport.Book b = new MarkdownExport.Book("Wealth", "Smith", "wealth.pdf", "2026-12-20",
                Collections.singletonList(new MarkdownExport.Chapter("One", 1)));
        final String md = MarkdownExport.build(b,
                Collections.singletonList(new MarkdownExport.Item(2, 0, "My mark.", "", "#ffd400", "highlight")),
                Collections.<MarkdownExport.Bookmark>emptyList(), Collections.<MarkdownExport.Passage>emptyList(), "",
                "\n## Book in short\n\nShort.\n", "\n## Ideas by chapter\n\n### One\n");
        assertTrue(md, md.indexOf("# Wealth") < md.indexOf("## Book in short"));
        assertTrue(md, md.indexOf("## Book in short") < md.indexOf("> My mark."));
        assertTrue(md, md.indexOf("> My mark.") < md.indexOf("## Ideas by chapter"));
    }
}
