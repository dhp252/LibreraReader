package com.foobnix.webdav;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What to do with the files picked for upload into a WebDAV folder (the WebDAV tab's Upload
 * button, DHP 2026-12-06): which can go up, which have a name the folder already holds, and
 * under which name each one lands once the reader chose Replace, Keep both or Skip.
 * <p>
 * Names are compared without case: the copy kept on the device lands in Books/ on storage that
 * does not tell "A.pdf" from "a.pdf", whatever the server does.
 * <p>
 * Free of Android types, so it is tested on the JVM.
 */
public final class WebDavUploadPlan {

    /** The reader's answer for names the folder already holds. */
    public static final int REPLACE = 0;
    public static final int KEEP_BOTH = 1;
    public static final int SKIP = 2;

    private WebDavUploadPlan() {
    }

    /** One picked file, as planned before the reader is asked anything. */
    public static final class Item {
        /** Its place in the picked list, so the caller finds its content again. */
        public final int index;
        /** The name it would have in the folder; null when it has none that can be used. */
        public final String name;
        /** The sync never carries such a name (hidden, ".tmp", ".part") or there is none: not uploaded. */
        public final boolean refused;
        /** The folder already holds a file of this name. */
        public final boolean clash;

        Item(int index, String name, boolean refused, boolean clash) {
            this.index = index;
            this.name = name;
            this.refused = refused;
            this.clash = clash;
        }
    }

    /** One file to upload: which picked file, and the name it gets in the folder. */
    public static final class Target {
        public final int index;
        public final String name;
        /** It takes the place of the file the folder holds under this name. */
        public final boolean replaces;

        Target(int index, String name, boolean replaces) {
            this.index = index;
            this.name = name;
            this.replaces = replaces;
        }
    }

    /**
     * @param picked   the names the file picker gave, in the order picked
     * @param existing the names of the files in the folder, on the server and on the device
     */
    public static List<Item> plan(List<String> picked, Collection<String> existing) {
        final Set<String> taken = lower(existing);
        final List<Item> items = new ArrayList<>();
        for (int i = 0; i < picked.size(); i++) {
            final String name = clean(picked.get(i));
            final boolean refused = name == null || !FolderSync.acceptsName(name);
            items.add(new Item(i, name, refused, !refused && taken.contains(key(name))));
        }
        return items;
    }

    /** Whether the reader has to be asked: some picked file has a name the folder already holds. */
    public static boolean hasClash(List<Item> items) {
        for (Item item : items) {
            if (item.clash) {
                return true;
            }
        }
        return false;
    }

    /**
     * The uploads to make, in the order picked.
     *
     * @param choice {@link #REPLACE}, {@link #KEEP_BOTH} or {@link #SKIP} for the items that clash
     */
    public static List<Target> targets(List<Item> items, int choice, Collection<String> existing) {
        final Set<String> taken = lower(existing);
        // names given out in this batch: two picked files of one name never replace each other
        final Set<String> given = new HashSet<>();
        final List<Target> targets = new ArrayList<>();
        for (Item item : items) {
            if (item.refused) {
                continue;
            }
            String name = item.name;
            boolean replaces = false;
            if (given.contains(key(name))) {
                name = free(name, taken);
            } else if (item.clash) {
                if (choice == SKIP) {
                    continue;
                }
                if (choice == REPLACE) {
                    replaces = true;
                } else {
                    name = free(name, taken);
                }
            }
            taken.add(key(name));
            given.add(key(name));
            targets.add(new Target(item.index, name, replaces));
        }
        return targets;
    }

    /** "Book.pdf" becomes "Book (2).pdf", or the first "(n)" no file has yet. */
    static String free(String name, Set<String> takenLower) {
        final int dot = name.lastIndexOf('.');
        final String base = dot > 0 ? name.substring(0, dot) : name;
        final String ext = dot > 0 ? name.substring(dot) : "";
        for (int n = 2; ; n++) {
            final String candidate = base + " (" + n + ")" + ext;
            if (!takenLower.contains(key(candidate))) {
                return candidate;
            }
        }
    }

    /**
     * A picker's display name as a file name: the last path part, with the characters shared
     * storage refuses turned into "_". Null when nothing is left.
     */
    static String clean(String displayName) {
        if (displayName == null) {
            return null;
        }
        String name = displayName.trim();
        final int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        final StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            out.append(c < ' ' || ":*?\"<>|".indexOf(c) >= 0 ? '_' : c);
        }
        name = out.toString().trim();
        return name.isEmpty() ? null : name;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static Set<String> lower(Collection<String> names) {
        final Set<String> set = new HashSet<>();
        if (names != null) {
            for (String name : names) {
                if (name != null) {
                    set.add(key(name));
                }
            }
        }
        return set;
    }
}
