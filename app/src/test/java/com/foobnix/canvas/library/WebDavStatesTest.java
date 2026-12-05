package com.foobnix.canvas.library;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

public class WebDavStatesTest {

    @Test
    public void connectionFailuresAreOffline() {
        assertTrue(WebDavStates.isOffline(new UnknownHostException("cloud.example")));
        assertTrue(WebDavStates.isOffline(new ConnectException("refused")));
        assertTrue(WebDavStates.isOffline(new SocketTimeoutException("timeout")));
        assertTrue(WebDavStates.isOffline(new RuntimeException(new UnknownHostException("x"))));
        assertFalse(WebDavStates.isOffline(new IOException("401 Unauthorized")));
        assertFalse(WebDavStates.isOffline(null));
    }

    @Test
    public void stateFollowsSetupThenFailure() {
        assertEquals(WebDavStates.State.NOT_SET_UP, WebDavStates.of(false, null));
        assertEquals(WebDavStates.State.NOT_SET_UP, WebDavStates.of(false, new ConnectException()));
        assertEquals(WebDavStates.State.OK, WebDavStates.of(true, null));
        assertEquals(WebDavStates.State.OFFLINE, WebDavStates.of(true, new ConnectException()));
        assertEquals(WebDavStates.State.SERVER_ERROR, WebDavStates.of(true, new IOException("500")));
    }

    @Test
    public void aListingOnScreenIsNeverReplacedByAnEmptyState() {
        assertTrue(WebDavStates.needsEmptyState(WebDavStates.State.NOT_SET_UP, 0));
        assertTrue(WebDavStates.needsEmptyState(WebDavStates.State.OFFLINE, 0));
        assertFalse(WebDavStates.needsEmptyState(WebDavStates.State.OFFLINE, 5));
        assertFalse(WebDavStates.needsEmptyState(WebDavStates.State.OK, 0));
        assertTrue(WebDavStates.needsChip(WebDavStates.State.OFFLINE, 5));
        assertFalse(WebDavStates.needsChip(WebDavStates.State.OFFLINE, 0));
        assertFalse(WebDavStates.needsChip(WebDavStates.State.SERVER_ERROR, 5));
    }
}
