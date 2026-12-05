package com.foobnix.webdav;

import java.util.Comparator;

/**
 * How the WebDAV tab orders a folder's items. Kept free of Android types so it can be tested
 * on the JVM. (DHP 2026-12-05)
 * <p>
 * The order is: folders first, then (with "On this device first") books that are on the device
 * before cloud-only ones, then the chosen key, then the name. The direction turns the key and
 * the name round, never the folders-first or the on-this-device-first grouping: a descending
 * list still starts with its folders and its downloaded books.
 */
public final class WebDavSort {

    public static final int NAME = 0;
    public static final int DATE = 1;
    public static final int SIZE = 2;

    private WebDavSort() {
    }

    /** What the order needs to know of one row of the list. */
    public interface Item {
        boolean isFolder();

        /** A book that is on the device (not only on the server). */
        boolean isLocal();

        String name();

        /** True when the server's listing gave this row a date and a size to compare. */
        boolean hasInfo();

        long date();

        long size();
    }

    public static Comparator<Item> comparator(final int by, final boolean asc, final boolean localFirst) {
        return (a, b) -> compare(a, b, by, asc, localFirst);
    }

    public static int compare(Item a, Item b, int by, boolean asc, boolean localFirst) {
        if (a.isFolder() != b.isFolder()) {
            return a.isFolder() ? -1 : 1;
        }
        if (localFirst && !a.isFolder() && a.isLocal() != b.isLocal()) {
            return a.isLocal() ? -1 : 1;
        }
        int result = 0;
        if (a.hasInfo() && b.hasInfo()) {
            if (by == DATE) {
                result = Long.compare(a.date(), b.date());
            } else if (by == SIZE) {
                result = Long.compare(a.size(), b.size());
            }
        }
        if (result == 0) {
            result = nameOf(a).compareToIgnoreCase(nameOf(b));
        }
        return asc ? result : -result;
    }

    private static String nameOf(Item item) {
        final String name = item.name();
        return name == null ? "" : name;
    }
}
