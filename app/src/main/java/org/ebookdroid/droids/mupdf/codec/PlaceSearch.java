package org.ebookdroid.droids.mupdf.codec;

/**
 * How far around the estimated page the words of a place are looked for. The estimate is a share
 * of the pages. In a reflowing book that share shifts between a tablet's and a phone's layout,
 * because each chapter ends with a part-empty page: in five test books a place made on a tablet
 * lay up to 31 phone pages off (1,380 pages) and up to 22 (6,277 pages).
 */
final class PlaceSearch {

    /** Pages each way in a short book, and in a fixed layout, where the estimate is right. */
    static final int NEAR = 10;
    /** Pages each way at most: the search reads their words while the reader waits. */
    static final int FAR = 40;
    /** One more page each way for this many pages of the book. */
    static final int PAGES_PER_STEP = 40;

    private PlaceSearch() {
    }

    static int range(boolean reflowing, int pageCount) {
        return reflowing ? Math.max(NEAR, Math.min(FAR, NEAR + pageCount / PAGES_PER_STEP)) : NEAR;
    }
}
