package com.foobnix.ai;

import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AiRetryTest {

    private static final AiClient.AiException NETWORK = new AiClient.AiException("no network", false, true);
    private static final AiClient.AiException BAD_KEY = new AiClient.AiException("401: bad key", false, false);
    private static final AiClient.AiException REFUSED = new AiClient.AiException("declined", true, false);

    @Test
    public void passingFailuresAreAskedTwiceMoreInsideTheTask() {
        assertEquals(5000, AiRetry.inTaskWait(NETWORK, 1));
        assertEquals(15000, AiRetry.inTaskWait(NETWORK, 2));
        assertEquals(-1, AiRetry.inTaskWait(NETWORK, 3));
        assertEquals("a plain IO failure is the network too", 5000, AiRetry.inTaskWait(new SocketTimeoutException(), 1));
        assertEquals(-1, AiRetry.inTaskWait(BAD_KEY, 1));
        assertEquals(-1, AiRetry.inTaskWait(REFUSED, 1));
        assertEquals(-1, AiRetry.inTaskWait(new IllegalStateException(), 1));
    }

    @Test
    public void theTaskRunsAgainUpToFiveTimes() {
        assertTrue(AiRetry.retryable(NETWORK));
        assertTrue(AiRetry.retryable(new IOException()));
        assertFalse(AiRetry.retryable(BAD_KEY));
        assertFalse(AiRetry.retryable(new RuntimeException()));
        assertTrue(AiRetry.retryTask(true, 0));
        assertTrue(AiRetry.retryTask(true, 3));
        assertFalse(AiRetry.retryTask(true, 4));
        assertFalse(AiRetry.retryTask(false, 0));
    }

    @Test
    public void busyServersAndCutStreamsMayPassRefusalsDoNot() throws Exception {
        assertTrue(AiClient.retryableStatus(429));
        assertTrue(AiClient.retryableStatus(408));
        assertTrue(AiClient.retryableStatus(500));
        assertTrue(AiClient.retryableStatus(529));
        assertFalse(AiClient.retryableStatus(400));
        assertFalse(AiClient.retryableStatus(401));
        assertFalse(AiClient.retryableStatus(404));
        assertTrue(AiClient.retryableError("overloaded_error"));
        assertTrue(AiClient.retryableError("rate_limit_error"));
        assertFalse(AiClient.retryableError("invalid_request_error"));
        assertFalse(AiClient.retryableError(null));
    }

    @Test
    public void noAnswerAtAllIsALostConnection() {
        assertTrue("the server not reached", AiRetry.connectionLost(new AiClient.AiException("Network error: timeout", false, true, true)));
        final IOException wrapped = new IOException("look failed");
        wrapped.initCause(new AiClient.AiException("reset", false, true, true));
        assertTrue("marked by the call, under another failure", AiRetry.connectionLost(wrapped));
        // only what an HTTP call marked: a local failure is a plain IOException too, and would
        // never end, holding the queue
        assertFalse("storage full", AiRetry.connectionLost(new IOException("cannot create /data/x")));
        assertFalse(AiRetry.connectionLost(new java.io.FileNotFoundException("/data/x (No space left on device)")));
        assertFalse("not marked", AiRetry.connectionLost(new SocketTimeoutException()));
        assertFalse("a busy server answered", AiRetry.connectionLost(NETWORK));
        assertFalse(AiRetry.connectionLost(BAD_KEY));
        assertFalse(AiRetry.connectionLost(new RuntimeException()));
        assertTrue("a lost connection may pass", new AiClient.AiException("x", false, false, true).retryable);
    }

    @Test
    public void aCallThatCanNeverWorkIsNotALostConnection() {
        // the server may be reached later: the task waits for it
        assertTrue(AiRetry.notReached(new SocketTimeoutException()));
        assertTrue(AiRetry.notReached(new java.net.UnknownHostException("api.anthropic.com")));
        assertTrue(AiRetry.notReached(new java.net.ConnectException("refused")));
        assertTrue("broke off mid-answer", AiRetry.notReached(new IOException("unexpected end of stream")));
        assertTrue("reset during a TLS read", AiRetry.notReached(new javax.net.ssl.SSLException("Connection reset")));
        assertTrue("closed during the handshake", AiRetry.notReached(new javax.net.ssl.SSLHandshakeException("connection closed")));
        // a set-up that never works would hold the task, and the queue behind it, for good
        final javax.net.ssl.SSLHandshakeException untrusted = new javax.net.ssl.SSLHandshakeException("Trust anchor not found");
        untrusted.initCause(new java.security.cert.CertificateException("Trust anchor for certification path not found"));
        assertFalse("a certificate the device does not trust", AiRetry.notReached(untrusted));
        assertFalse("another host's certificate", AiRetry.notReached(new javax.net.ssl.SSLPeerUnverifiedException("Hostname not verified")));
        assertFalse("plain http refused by the system", AiRetry.notReached(new java.net.UnknownServiceException("CLEARTEXT communication not permitted")));
    }

    @Test
    public void runsWithoutAServerAreNotFailures() {
        // DHP 2026-12-17: offline, "Mark the whole book" waits instead of stopping after five tries
        assertEquals(0, AiRetry.failedRuns(7, 0, 7));
        assertEquals(1, AiRetry.failedRuns(7, 2, 4));
        assertEquals(3, AiRetry.failedRuns(3, 0, 0));
        assertEquals("never below none", 0, AiRetry.failedRuns(1, 3, 3));
        assertTrue(AiRetry.retryTask(true, AiRetry.failedRuns(40, 0, 38)));
    }

    @Test
    public void aHeldTaskGoesFirst() {
        // DHP 2026-12-17: while one task is held, the queue does not move on to others
        assertTrue(AiRetry.waitsForHolder("highlights:book", "map:other", true));
        assertFalse("its own hold", AiRetry.waitsForHolder("highlights:book", "highlights:book", true));
        assertFalse("nothing holds", AiRetry.waitsForHolder(null, "map:other", true));
        assertFalse("the holder's work is gone", AiRetry.waitsForHolder("highlights:book", "map:other", false));
    }
}
