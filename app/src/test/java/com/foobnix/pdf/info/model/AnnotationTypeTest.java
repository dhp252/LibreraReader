package com.foobnix.pdf.info.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import org.junit.Test;

/** The native code names a kind of annotation by MuPDF's number (pdf_annot_type), and this enum by its place. */
public class AnnotationTypeTest {

    /** {@code enum pdf_annot_type} of MuPDF 1.28.5, include/mupdf/pdf/annot.h, without PDF_ANNOT_. */
    private static final String[] MUPDF = {"TEXT", "LINK", "FREE_TEXT", "LINE", "SQUARE", "CIRCLE", "POLYGON",
            "POLY_LINE", "HIGHLIGHT", "UNDERLINE", "SQUIGGLY", "STRIKE_OUT", "REDACT", "STAMP", "CARET", "INK", "POPUP",
            "FILE_ATTACHMENT", "SOUND", "MOVIE", "RICH_MEDIA", "WIDGET", "SCREEN", "PRINTER_MARK", "TRAP_NET",
            "WATERMARK", "3D", "PROJECTION"};

    @Test
    public void everyNumberIsMuPdfsKind() {
        for (int i = 0; i < MUPDF.length; i++) {
            final String name = "3D".equals(MUPDF[i]) ? "A3D" : MUPDF[i].replace("_", "");
            assertEquals(name, AnnotationType.of(i).name());
            assertEquals("sent back as the same number", i, AnnotationType.of(i).ordinal());
        }
        assertEquals("and UNKNOWN last", MUPDF.length + 1, AnnotationType.values().length);
    }

    @Test
    public void aPenStrokeIsInk() {
        assertSame(AnnotationType.INK, AnnotationType.of(15));
        assertSame(AnnotationType.STAMP, AnnotationType.of(13));
    }

    @Test
    public void aNumberNotKnownHereIsUnknown() {
        assertSame(AnnotationType.UNKNOWN, AnnotationType.of(-1));
        assertSame(AnnotationType.UNKNOWN, AnnotationType.of(28));
        assertSame(AnnotationType.UNKNOWN, AnnotationType.of(999));
    }
}
