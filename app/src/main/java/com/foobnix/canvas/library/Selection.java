package com.foobnix.canvas.library;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The books ticked in a library list (DHP 2026-12-05, library idea 8): a long press on a book
 * starts it with that book ticked, then a tap ticks or unticks a book instead of opening it, and
 * it ends with Back, ✕, leaving the tab, or when the last tick is taken off.
 * <p>
 * Books are kept by path, in the order they were ticked, so a tick stays on its book when the
 * list is sorted, filtered or read again. Free of Android types (tested on the JVM); the bar
 * that acts on it is {@link SelectionBar}, the ticks are drawn by {@link SelectionTick}.
 */
public final class Selection {

    /** Told after every change: a tick added or taken off, the selection started or ended. */
    public interface Listener {
        void changed(Selection selection);
    }

    private final Set<String> paths = new LinkedHashSet<>();
    private boolean active;
    private Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Selecting: a tap ticks instead of opening. */
    public boolean isActive() {
        return active;
    }

    public boolean isSelected(String path) {
        return active && path != null && paths.contains(path);
    }

    public int count() {
        return active ? paths.size() : 0;
    }

    /** The ticked paths in the order they were ticked (a copy). */
    public List<String> paths() {
        return active ? new ArrayList<>(paths) : Collections.<String>emptyList();
    }

    /** The only ticked path, null unless exactly one is ticked (what "More" acts on). */
    public String single() {
        return count() == 1 ? paths.iterator().next() : null;
    }

    /** Starts selecting with {@code path} ticked; while selecting it only ticks it. */
    public void start(String path) {
        if (path == null) {
            return;
        }
        final boolean changed = !active || !paths.contains(path);
        if (!active) {
            paths.clear();
            active = true;
        }
        paths.add(path);
        if (changed) {
            fire();
        }
    }

    /**
     * Ticks or unticks {@code path}; taking off the last tick ends the selection.
     *
     * @return the book is ticked now
     */
    public boolean toggle(String path) {
        if (!active || path == null) {
            return false;
        }
        final boolean ticked;
        if (paths.remove(path)) {
            ticked = false;
            if (paths.isEmpty()) {
                active = false;
            }
        } else {
            paths.add(path);
            ticked = true;
        }
        fire();
        return ticked;
    }

    /** Takes these paths off (books deleted, say) without a tick toggled back on; ends when none is left. */
    public void removeAll(Collection<String> gone) {
        if (!active || gone == null || gone.isEmpty()) {
            return;
        }
        if (paths.removeAll(gone)) {
            if (paths.isEmpty()) {
                active = false;
            }
            fire();
        }
    }

    /** Ends selecting and forgets the ticks. */
    public void end() {
        if (!active && paths.isEmpty()) {
            return;
        }
        active = false;
        paths.clear();
        fire();
    }

    private void fire() {
        if (listener != null) {
            listener.changed(this);
        }
    }

    // ---- what the bar's actions do with several books ------------------------------------------

    /**
     * Favourite on several books: true when it adds them all (at least one is not a favourite
     * yet), false when it takes them all off (every one is already a favourite).
     */
    public static boolean favouriteAddsAll(boolean[] starred) {
        if (starred == null || starred.length == 0) {
            return true;
        }
        for (boolean s : starred) {
            if (!s) {
                return true;
            }
        }
        return false;
    }

    /** The tags every one of the books has (what the Tag dialog shows ticked); {@code perBook} one list per book. */
    public static Set<String> tagsOnAll(List<? extends Collection<String>> perBook) {
        final Set<String> all = new LinkedHashSet<>();
        if (perBook == null || perBook.isEmpty()) {
            return all;
        }
        boolean first = true;
        for (Collection<String> tags : perBook) {
            if (first) {
                if (tags != null) {
                    all.addAll(tags);
                }
                first = false;
            } else {
                all.retainAll(tags == null ? Collections.<String>emptySet() : tags);
            }
        }
        return all;
    }

    /**
     * One book's tags after the Tag dialog: a tag ticked is added, a tag every book had that was
     * unticked is taken off, a tag only some of the books had and left unticked stays as it was.
     *
     * @param current the book's tags now
     * @param wereOnAll {@link #tagsOnAll} when the dialog opened
     * @param ticked the tags ticked when Apply was pressed
     */
    public static List<String> tagsAfter(Collection<String> current, Collection<String> wereOnAll, Collection<String> ticked) {
        final Set<String> result = new LinkedHashSet<>();
        if (current != null) {
            result.addAll(current);
        }
        if (wereOnAll != null) {
            for (String tag : wereOnAll) {
                if (ticked == null || !ticked.contains(tag)) {
                    result.remove(tag);
                }
            }
        }
        if (ticked != null) {
            result.addAll(ticked);
        }
        return new ArrayList<>(result);
    }
}
