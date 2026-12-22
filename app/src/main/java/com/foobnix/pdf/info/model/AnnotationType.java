package com.foobnix.pdf.info.model;

/**
 * The kinds of PDF annotation, in the order and number of MuPDF's {@code pdf_annot_type}
 * (include/mupdf/pdf/annot.h): the native code hands over that number and takes it back as
 * {@code ordinal()}. A kind left out here shifts every later one, which once read pen strokes as
 * popups. {@link #UNKNOWN} (-1 there) stays last.
 */
public enum AnnotationType {
    TEXT,
    LINK,
    FREETEXT,
    LINE,
    SQUARE,
    CIRCLE,
    POLYGON,
    POLYLINE,
    HIGHLIGHT,
    UNDERLINE,
    SQUIGGLY,
    STRIKEOUT,
    REDACT,
    STAMP,
    CARET,
    INK,
    POPUP,
    FILEATTACHMENT,
    SOUND,
    MOVIE,
    RICHMEDIA,
    WIDGET,
    SCREEN,
    PRINTERMARK,
    TRAPNET,
    WATERMARK,
    A3D,
    PROJECTION,
    UNKNOWN;

    private static final AnnotationType[] ALL = values();

    /** The kind MuPDF numbers {@code type}; {@link #UNKNOWN} for -1 and for a number not known here. */
    public static AnnotationType of(int type) {
        return type < 0 || type >= UNKNOWN.ordinal() ? UNKNOWN : ALL[type];
    }
}
