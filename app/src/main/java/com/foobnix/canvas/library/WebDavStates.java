package com.foobnix.canvas.library;

import java.io.InterruptedIOException;
import java.net.SocketException;
import java.net.UnknownHostException;

/**
 * What the WebDAV tab shows when it has nothing, or not everything, from the server (idea 14).
 * Pure logic: no Android in it.
 */
public final class WebDavStates {

    /** What the tab is in, after a listing. */
    public enum State {
        /** Sync is off: a centred explanation and a button that opens the set-up. */
        NOT_SET_UP,
        /** The server cannot be reached; the last listing, when there is one, stays shown. */
        OFFLINE,
        /** The server answered with a failure (a login, a missing folder, a fault). */
        SERVER_ERROR,
        /** Listed fine. */
        OK
    }

    private WebDavStates() {
    }

    /** Connection failures: no network, no route, a name that does not resolve, a timeout. */
    public static boolean isOffline(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof UnknownHostException || t instanceof SocketException || t instanceof InterruptedIOException) {
                return true;
            }
        }
        return false;
    }

    public static State of(boolean enabled, Throwable failure) {
        if (!enabled) {
            return State.NOT_SET_UP;
        }
        if (failure == null) {
            return State.OK;
        }
        return isOffline(failure) ? State.OFFLINE : State.SERVER_ERROR;
    }

    /**
     * Whether the full-screen empty state is due: nothing to show and either not set up or the
     * listing failed. With a listing on screen the failure is only a chip.
     */
    public static boolean needsEmptyState(State state, int shownItems) {
        return state == State.NOT_SET_UP || (state != State.OK && shownItems == 0);
    }

    /** Whether the chip (offline, last listing shown) is due. */
    public static boolean needsChip(State state, int shownItems) {
        return state == State.OFFLINE && shownItems > 0;
    }
}
