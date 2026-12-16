package me.rerere.rikkahub.data.ai.diagnostics

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextBudgetTest {
    private fun params(contextLength: Int = 1000, maxTokens: Int? = 200) =
        TextGenerationParams(model = Model(modelId = "m", contextLength = contextLength), maxTokens = maxTokens)

    @Test
    fun `breakdown separates image attachment tool and memory buckets`() {
        val message = UIMessage(
            role = MessageRole.USER,
            parts = listOf(
                UIMessagePart.Text("hello world 你好"),
                UIMessagePart.Image("https://example.invalid/a.png"),
                UIMessagePart.Document("https://example.invalid/a.pdf", "a.pdf"),
                UIMessagePart.Audio("https://example.invalid/a.mp3"),
            ),
        )
        val toolMessage = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.ToolCall("1", "search", "{\"q\":\"x\"}"),
                UIMessagePart.Tool("1", "search", "{}", output = listOf(UIMessagePart.Text("result text"))),
            ),
        )
        val budget = summarizeContextBudget(
            messages = listOf(message, toolMessage),
            params = params(contextLength = 10_000, maxTokens = 500),
            memoryTokens = 2,
            contextLength = 10_000,
        )
        assertEquals(256, budget.imageTokens)
        assertEquals(512, budget.attachmentTokens)
        assertTrue(budget.toolResultTokens > 0)
        assertTrue(budget.toolCallTokens > 0)
        assertEquals(2, budget.memoryTokens)
        assertEquals(
            budget.totalTokens,
            budget.textTokens + budget.imageTokens + budget.attachmentTokens + budget.toolResultTokens +
                budget.toolCallTokens + budget.toolDefinitionTokens + budget.memoryTokens +
                budget.reasoningTokens + budget.otherTokens,
        )
        assertFalse(budget.exceedsContextWindow)
    }

    @Test
    fun `warns when input plus reserved output exceeds context window`() {
        val medium = UIMessage.user("a".repeat(3600))
        val huge = UIMessage.user("a".repeat(6000))
        val overInput = summarizeContextBudget(listOf(medium), params(contextLength = 1000, maxTokens = 200), contextLength = 1000)
        assertTrue(overInput.exceedsInputBudget)
        assertTrue("EXCEEDS_INPUT_BUDGET" in overInput.warnings)
        assertFalse(overInput.exceedsContextWindow)

        val overWindow = summarizeContextBudget(listOf(huge), params(contextLength = 1000, maxTokens = 0), contextLength = 1000)
        assertTrue(overWindow.exceedsContextWindow)
        assertTrue("EXCEEDS_CONTEXT_WINDOW" in overWindow.warnings)
    }

    @Test
    fun `memory tokens are not double counted inside text bucket`() {
        val user = UIMessage.user("x".repeat(400))
        val budget = summarizeContextBudget(listOf(user), params(contextLength = 10_000, maxTokens = null), memoryTokens = 1000, contextLength = 10_000)
        assertEquals(0, budget.textTokens)
        assertEquals(100, budget.memoryTokens)
        assertEquals(0, budget.warnings.size)
    }
}
