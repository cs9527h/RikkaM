package me.rerere.rikkahub.data.ai.execution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionPresentationTest {
    @Test
    fun `redacts common credentials and query secrets`() {
        val input = """{"url":"https://x.test/a?api_key=abc123&sig=zzz","headers":{"Authorization":"Bearer supersecretvalue","x-api-key":"k-123"}}"""
        val safe = ExecutionPresentation.redactSensitive(input)
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("supersecretvalue"))
        assertFalse(safe.contains("k-123"))
        assertTrue(safe.contains("api_key=***"))
        assertTrue(safe.contains("\"Authorization\":\"Bearer ***"))
        val key = ExecutionPresentation.redactSensitive("token sk-1234567890abcdef")
        assertFalse(key.contains("sk-1234567890abcdef"))
    }

    @Test
    fun `summarizes bounded output and flags truncation and redaction`() {
        val long = "Authorization: Bearer secret-token-1234567890 " + "x".repeat(500)
        val item = ExecutionPresentation.summarize(
            toolName = "t".repeat(120),
            argumentsJson = "  { \"a\":\n 1 } ",
            output = long,
            status = ExecutionDisplayStatus.SUCCEEDED,
            durationMs = -5,
            maxChars = 50,
        )
        assertEquals(80, item.toolName.length)
        assertEquals(0L, item.durationMs)
        assertTrue(item.redacted)
        assertTrue(item.truncated)
        assertTrue(item.outputSummary.length <= 51)
        assertFalse(item.outputSummary.contains("secret-token-1234567890"))
        assertEquals(ExecutionDisplayError.NONE, item.errorCategory)
    }

    @Test
    fun `classifies status and failure output`() {
        assertEquals(ExecutionDisplayError.CANCELLED, ExecutionPresentation.classify(ExecutionDisplayStatus.CANCELLED, "anything"))
        assertEquals(ExecutionDisplayError.TIMEOUT, ExecutionPresentation.classify(ExecutionDisplayStatus.TIMED_OUT, ""))
        assertEquals(ExecutionDisplayError.PERMISSION_DENIED, ExecutionPresentation.classify(ExecutionDisplayStatus.DENIED, ""))
        assertEquals(ExecutionDisplayError.TIMEOUT, ExecutionPresentation.classify(ExecutionDisplayStatus.FAILED, "request timed out"))
        assertEquals(ExecutionDisplayError.PERMISSION_DENIED, ExecutionPresentation.classify(ExecutionDisplayStatus.FAILED, "403 forbidden"))
        assertEquals(ExecutionDisplayError.NOT_FOUND, ExecutionPresentation.classify(ExecutionDisplayStatus.FAILED, "404 not found"))
        assertEquals(ExecutionDisplayError.RATE_LIMITED, ExecutionPresentation.classify(ExecutionDisplayStatus.FAILED, "HTTP 429 rate limit"))
        assertEquals(ExecutionDisplayError.NETWORK, ExecutionPresentation.classify(ExecutionDisplayStatus.FAILED, "dns connect failed"))
        assertEquals(ExecutionDisplayError.INVALID_INPUT, ExecutionPresentation.classify(ExecutionDisplayStatus.FAILED, "invalid json"))
        assertEquals(ExecutionDisplayError.UNKNOWN, ExecutionPresentation.classify(ExecutionDisplayStatus.FAILED, "boom"))
    }
}
