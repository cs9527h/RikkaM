package me.rerere.ai.diagnostics

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestShapeTest {
    private val params = TextGenerationParams(
        model = Model(modelId = "m", displayName = "m"),
        maxTokens = 4096,
        tools = listOf(
            Tool(name = "secret_tool_name", description = "do not leak", execute = { emptyList() }),
            Tool(name = "another", description = "also hidden", execute = { emptyList() }),
        ),
    )

    @Test
    fun `shape counts parts and text without retaining any content`() {
        val secret = "sk-super-secret https://private.example.com/file"
        val messages = listOf(
            UIMessage(
                role = MessageRole.SYSTEM,
                parts = listOf(UIMessagePart.Text("system prompt $secret")),
            ),
            UIMessage(
                role = MessageRole.USER,
                parts = listOf(
                    UIMessagePart.Text("hello $secret"),
                    UIMessagePart.Image("https://private.example.com/image.png"),
                    UIMessagePart.Document("https://private.example.com/doc.pdf", "secret.pdf"),
                ),
            ),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Reasoning("thinking"),
                    UIMessagePart.Tool("call", "secret_tool_name", "{}", emptyList()),
                    UIMessagePart.Notice("t", "notice"),
                ),
            ),
        )

        val shape = summarizeRequestShape(messages, params)

        assertEquals(3, shape.messageCount)
        assertEquals(mapOf("SYSTEM" to 1, "USER" to 1, "ASSISTANT" to 1), shape.roles)
        assertEquals(2, shape.textParts)
        assertEquals(1, shape.imageParts)
        assertEquals(1, shape.documentParts)
        assertEquals(1, shape.reasoningParts)
        assertEquals(1, shape.toolCallParts)
        assertEquals(1, shape.otherParts)
        assertEquals(2, shape.toolDefinitionCount)
        assertEquals(4096, shape.maxOutputTokens)
        assertTrue(shape.textCharacters > 0)

        val rendered = shape.toString()
        assertFalse(rendered.contains("sk-super-secret"))
        assertFalse(rendered.contains("private.example.com"))
        assertFalse(rendered.contains("secret_tool_name"))
        assertFalse(rendered.contains("secret.pdf"))
    }

    @Test
    fun `text token estimate is a bounded approximation not a claim`() {
        val shape = summarizeRequestShape(
            listOf(UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("12345678")))),
            params,
        )
        assertEquals(2, shape.approxTextTokens)
    }

    @Test
    fun `failures collapse to stable codes without exception text`() {
        assertEquals("TIMEOUT", classifyFailure(java.net.SocketTimeoutException("host=private.example.com")))
        assertEquals("NETWORK", classifyFailure(java.net.UnknownHostException("private.example.com")))
        assertEquals("IO", classifyFailure(java.io.IOException("key=sk-secret")))
        assertEquals("INVALID_ARGUMENT", classifyFailure(IllegalArgumentException("bad key sk-secret")))
        assertEquals("UNKNOWN", classifyFailure(RuntimeException("sk-secret")))
    }
}
