package me.rerere.rikkahub.data.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RemoteTaskProtocolTest {
    @Test
    fun acceptsHttpsAndLoopbackHttpOnly() {
        assertEquals("https://node.example.com", RemoteTaskProtocol.validateBaseUrl("https://node.example.com/"))
        assertEquals("https://node.example.com:8443", RemoteTaskProtocol.validateBaseUrl("https://node.example.com:8443"))
        assertEquals("http://127.0.0.1:8787", RemoteTaskProtocol.validateBaseUrl("http://127.0.0.1:8787/"))
        assertEquals("http://10.0.2.2:8787", RemoteTaskProtocol.validateBaseUrl("http://10.0.2.2:8787"))

        listOf(
            "http://node.example.com",
            "ftp://node.example.com",
            "https://user:pass@node.example.com",
            "https://node.example.com/v1",
            "https://node.example.com?token=x",
            "not a url",
        ).forEach { bad ->
            try {
                RemoteTaskProtocol.validateBaseUrl(bad)
                fail("should reject $bad")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun endpointKeepsApiPrefix() {
        assertEquals(
            "https://node.example.com/v1/jobs/abc",
            RemoteTaskProtocol.endpoint("https://node.example.com/", "/jobs/abc"),
        )
    }

    @Test
    fun parsesKnownAndUnknownStates() {
        assertEquals(RemoteJobState.RUNNING, RemoteTaskProtocol.parseState("running"))
        assertEquals(RemoteJobState.SUCCEEDED, RemoteTaskProtocol.parseState("DONE"))
        assertEquals(RemoteJobState.CANCELLED, RemoteTaskProtocol.parseState("canceled"))
        assertEquals(RemoteJobState.UNKNOWN, RemoteTaskProtocol.parseState("weird"))
        assertEquals(RemoteJobState.UNKNOWN, RemoteTaskProtocol.parseState(null))
        assertTrue(RemoteJobState.SUCCEEDED.isTerminal)
        assertFalse(RemoteJobState.RUNNING.isTerminal)
    }

    @Test
    fun backoffGrowsAndCaps() {
        val first = RemoteTaskProtocol.backoffMillis(0)
        val second = RemoteTaskProtocol.backoffMillis(1)
        val far = RemoteTaskProtocol.backoffMillis(20)
        assertEquals(RemoteTaskProtocol.MIN_POLL_MILLIS, first)
        assertTrue(second > first)
        assertEquals(RemoteTaskProtocol.MAX_POLL_MILLIS, far)
        assertEquals(far, RemoteTaskProtocol.backoffMillis(20, jitter = 1.0))
    }

    @Test
    fun givesUpAfterDeadlineOrDayOfSilence() {
        val base = RemoteJobBinding(
            taskId = "t", nodeId = "n", jobId = "j", idempotencyKey = "j",
            deadlineAt = 10_000, submittedAt = 1_000, lastPolledAt = 2_000,
        )
        assertFalse(RemoteTaskProtocol.shouldGiveUp(base, 9_000))
        assertTrue(RemoteTaskProtocol.shouldGiveUp(base.copy(deadlineAt = 1), 9_000))
        assertTrue(
            RemoteTaskProtocol.shouldGiveUp(
                base.copy(lastPolledAt = 0, deadlineAt = Long.MAX_VALUE),
                RemoteTaskProtocol.OFFLINE_GIVE_UP_MILLIS + 1,
            )
        )
    }

    @Test
    fun redactsTokensFromLogsAndErrors() {
        val text = "GET https://node/x?token=abc123&key=secret Bearer abc.def"
        val redacted = RemoteTaskProtocol.redact(text)
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("secret"))
        assertFalse(redacted.contains("abc.def"))
        assertTrue(redacted.contains("token=***"))
    }

    @Test
    fun truncatesResultsAndErrors() {
        assertEquals(RemoteTaskProtocol.MAX_RESULT_CHARS, RemoteTaskProtocol.sanitizeResult("x".repeat(9_999))!!.length)
        assertEquals(RemoteTaskProtocol.MAX_ERROR_CHARS, RemoteTaskProtocol.sanitizeError("e".repeat(9_999))!!.length)
        assertEquals(null, RemoteTaskProtocol.sanitizeResult("  "))
    }
}