package com.foobnix.webdav;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class WebDavSortTest {

    private static class Row implements WebDavSort.Item {
        final String name;
        final boolean folder, local;
        final long date, size;

        Row(String name, boolean folder, boolean local, long date, long size) {
            this.name = name;
            this.folder = folder;
            this.local = local;
            this.date = date;
            this.size = size;
        }

        public boolean isFolder() { return folder; }
        public boolean isLocal() { return local; }
        public String name() { return name; }
        public boolean hasInfo() { return true; }
        public long date() { return date; }
        public long size() { return size; }
    }

    private static Row folder(String n) { return new Row(n, true, false, 0, 0); }
    private static Row cloud(String n, long date, long size) { return new Row(n, false, false, date, size); }
    private static Row local(String n, long date, long size) { return new Row(n, false, true, date, size); }

    private static String order(List<Row> rows, int by, boolean asc, boolean localFirst) {
        final List<Row> copy = new ArrayList<>(rows);
        Collections.sort(copy, WebDavSort.comparator(by, asc, localFirst));
        final StringBuilder sb = new StringBuilder();
        for (Row r : copy) {
            sb.append(r.name).append(' ');
        }
        return sb.toString().trim();
    }

    private List<Row> sample() {
        final List<Row> rows = new ArrayList<>();
        rows.add(cloud("c", 30, 3));
        rows.add(local("b", 10, 9));
        rows.add(folder("Zeta"));
        rows.add(cloud("a", 20, 1));
        rows.add(local("d", 40, 5));
        rows.add(folder("Alpha"));
        return rows;
    }

    @Test
    public void foldersFirstThenKeyWithoutLocalFirst() {
        assertEquals("Alpha Zeta a b c d", order(sample(), WebDavSort.NAME, true, false));
        assertEquals("Alpha Zeta b a c d", order(sample(), WebDavSort.DATE, true, false));
        assertEquals("Alpha Zeta a c d b", order(sample(), WebDavSort.SIZE, true, false));
    }

    @Test
    public void descendingKeepsFoldersFirst() {
        assertEquals("Zeta Alpha d c b a", order(sample(), WebDavSort.NAME, false, false));
        assertEquals("Zeta Alpha d c a b", order(sample(), WebDavSort.DATE, false, false));
    }

    @Test
    public void localFirstGroupsInsideTheSort() {
        assertEquals("Alpha Zeta b d a c", order(sample(), WebDavSort.NAME, true, true));
        assertEquals("Alpha Zeta b d a c", order(sample(), WebDavSort.DATE, true, true));
    }

    @Test
    public void localFirstStaysOnTopWhenDescending() {
        assertEquals("Zeta Alpha d b c a", order(sample(), WebDavSort.NAME, false, true));
        assertEquals("Zeta Alpha d b c a", order(sample(), WebDavSort.DATE, false, true));
    }

    @Test
    public void equalKeysFallBackToNameAndItIsCaseInsensitive() {
        final List<Row> rows = new ArrayList<>();
        rows.add(cloud("b", 5, 1));
        rows.add(cloud("A", 5, 1));
        assertEquals("A b", order(rows, WebDavSort.SIZE, true, false));
        assertEquals("b A", order(rows, WebDavSort.SIZE, false, false));
    }

    @Test
    public void rowsWithoutInfoSortByName() {
        final WebDavSort.Item x = new Row("x", false, false, 99, 99) {
            @Override public boolean hasInfo() { return false; }
        };
        final WebDavSort.Item y = cloud("a", 1, 1);
        assertEquals(1, Integer.signum(WebDavSort.compare(x, y, WebDavSort.DATE, true, false)));
    }
}
