package com.foobnix.canvas.library;

/**
 * The few seconds an action can still be taken back (library idea 11): it ends either by Undo or
 * by being made final (the bar timed out, another action took its place, the screen went away),
 * and whichever comes first is the only one that runs. Later calls do nothing.
 * <p>
 * Pure (no Android types), so it is tested on the JVM. {@link UndoBar} draws it.
 */
public final class UndoWindow {

    public static final int OPEN = 0;
    public static final int UNDONE = 1;
    public static final int COMMITTED = 2;

    private final Runnable undo;
    private final Runnable onCommit;
    private int state = OPEN;

    /**
     * @param undo     puts things back as they were; may be null (nothing to put back)
     * @param onCommit makes the action final (deletes what was only hidden); may be null
     */
    public UndoWindow(Runnable undo, Runnable onCommit) {
        this.undo = undo;
        this.onCommit = onCommit;
    }

    /** Takes the action back, if the window is still open. @return it was taken back now */
    public synchronized boolean undo() {
        if (state != OPEN) {
            return false;
        }
        state = UNDONE;
        if (undo != null) {
            undo.run();
        }
        return true;
    }

    /** Makes the action final, if the window is still open. @return it was made final now */
    public synchronized boolean commit() {
        if (state != OPEN) {
            return false;
        }
        state = COMMITTED;
        if (onCommit != null) {
            onCommit.run();
        }
        return true;
    }

    public synchronized boolean isOpen() {
        return state == OPEN;
    }

    public synchronized int state() {
        return state;
    }
}
