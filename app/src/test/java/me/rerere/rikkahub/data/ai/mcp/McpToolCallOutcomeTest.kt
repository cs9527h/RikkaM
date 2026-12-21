package me.rerere.rikkahub.data.ai.mcp

import kotlinx.coroutines.CancellationException
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.mcpUnavailableMessage
import me.rerere.rikkahub.data.ai.execution.ExecutionError
import me.rerere.rikkahub.data.ai.execution.ExecutionErrorCode
import me.rerere.rikkahub.data.ai.execution.ExecutionOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolCallOutcomeTest {
    private val parts = listOf(UIMessagePart.Text("mapped"))

    @Test
    fun `success returns mapped parts unless gateway truncated output`() {
        assertSame(
            parts,
            resolveMcpToolCallOutcome(ExecutionOutcome.Success("full"), parts, null, "search"),
        )
        assertEquals(
            listOf(UIMessagePart.Text("cut")),
            resolveMcpToolCallOutcome(ExecutionOutcome.Success("cut", truncated = true), parts, null, "search"),
        )
    }

    @Test
    fun `disconnected or unapproved server hides internal error details`() {
        val disconnected = McpClientUnavailableException("ws://10.0.0.2:8080 refused")
        assertEquals(
            listOf(UIMessagePart.Text(mcpUnavailableMessage("search"))),
            resolveMcpToolCallOutcome(
                ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.ADAPTER_FAILURE, "raw")),
                null,
                disconnected,
                "search",
            ),
        )
        for (code in listOf(ExecutionErrorCode.NOT_AVAILABLE, ExecutionErrorCode.PERMISSION_DENIED)) {
            assertEquals(
                listOf(UIMessagePart.Text(mcpUnavailableMessage("search"))),
                resolveMcpToolCallOutcome(
                    ExecutionOutcome.Failure(ExecutionError(code, "ws://internal")),
                    null,
                    null,
                    "search",
                ),
            )
        }
    }

    @Test
    fun `cancellation and ordinary failures preserve their semantics`() {
        val cancelled = runCatching {
            resolveMcpToolCallOutcome(
                ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.CANCELLED, "user stopped")),
                null,
                null,
                "search",
            )
        }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)

        val boom = IllegalStateException("adapter exploded")
        val rethrown = runCatching {
            resolveMcpToolCallOutcome(
                ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.ADAPTER_FAILURE, "ignored")),
                null,
                boom,
                "search",
            )
        }.exceptionOrNull()
        assertSame(boom, rethrown)

        val ordinary = runCatching {
            resolveMcpToolCallOutcome(
                ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.TIMEOUT, "timed out")),
                null,
                null,
                "search",
            )
        }.exceptionOrNull()
        assertTrue(ordinary is IllegalStateException)
        assertEquals("timed out", ordinary?.message)
    }
}
