package me.rerere.rikkahub.data.ai.diagnostics

import me.rerere.ai.diagnostics.RequestShape
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class RequestDiagnosticsStoreTest {
    @After
    fun tearDown() {
        RequestDiagnosticsStore.clear()
    }

    private val shape = RequestShape(
        messageCount = 2,
        roles = mapOf("USER" to 1, "ASSISTANT" to 1),
        textParts = 2,
        imageParts = 0,
        documentParts = 0,
        audioParts = 0,
        videoParts = 0,
        reasoningParts = 0,
        toolCallParts = 0,
        otherParts = 0,
        textCharacters = 120,
        toolDefinitionCount = 3,
        approxTextTokens = 30,
        maxOutputTokens = 2048,
    )

    @Test
    fun `entry keeps structure but no request content`() {
        RequestDiagnosticsStore.record(
            source = "CHAT",
            conversationId = Uuid.random(),
            provider = ProviderSetting.OpenAI(),
            model = Model(modelId = "m", displayName = "Model"),
            shape = shape,
            at = 1000,
        )

        val entry = RequestDiagnosticsStore.entries.value.single()
        assertEquals("CHAT", entry.source)
        assertEquals("OpenAI", entry.providerType)
        assertEquals(2, entry.shape.messageCount)
        assertEquals(120, entry.shape.textCharacters)
        assertEquals(3, entry.shape.toolDefinitionCount)
        assertNull(entry.failure)
    }

    @Test
    fun `failure is attached to the latest successful-looking request of the same conversation`() {
        val conversation = Uuid.random()
        RequestDiagnosticsStore.record(
            source = "CHAT",
            conversationId = conversation,
            provider = ProviderSetting.OpenAI(),
            model = Model(modelId = "m", displayName = "Model"),
            shape = shape,
            at = 1000,
        )

        RequestDiagnosticsStore.recordFailure(conversation, java.net.SocketTimeoutException())

        assertEquals("TIMEOUT", RequestDiagnosticsStore.entries.value.single().failure)
    }

    @Test
    fun `failure without a request leaves a standalone classified record`() {
        val conversation = Uuid.random()
        RequestDiagnosticsStore.recordFailure(conversation, java.net.UnknownHostException())

        val entry = RequestDiagnosticsStore.entries.value.single()
        assertEquals("FAILURE", entry.source)
        assertEquals("NETWORK", entry.failure)
        assertEquals(conversation.toString(), entry.conversationId)
    }

    @Test
    fun `store is bounded and clear removes everything`() {
        repeat(40) {
            RequestDiagnosticsStore.record(
                source = "CHAT",
                conversationId = null,
                provider = ProviderSetting.OpenAI(),
                model = Model(modelId = "m$it", displayName = "Model"),
                shape = shape,
                at = it.toLong(),
            )
        }
        assertTrue(RequestDiagnosticsStore.entries.value.size <= 30)

        RequestDiagnosticsStore.clear()
        assertTrue(RequestDiagnosticsStore.entries.value.isEmpty())
    }

    @Test
    fun `server usage and first divergence attach to latest request without content`() {
        val first = Uuid.random()
        val second = Uuid.random()
        RequestDiagnosticsStore.record(
            source = "CHAT",
            conversationId = first,
            provider = ProviderSetting.OpenAI(),
            model = Model(modelId = "m", displayName = "Model"),
            shape = shape,
            at = 1000,
            firstDivergence = 3,
        )
        RequestDiagnosticsStore.record(
            source = "CHAT",
            conversationId = second,
            provider = ProviderSetting.OpenAI(),
            model = Model(modelId = "m", displayName = "Model"),
            shape = shape,
            at = 2000,
        )

        RequestDiagnosticsStore.recordActualUsage(first, promptTokens = 42, completionTokens = 7)
        RequestDiagnosticsStore.recordActualUsage(first, promptTokens = 99, completionTokens = 9)
        RequestDiagnosticsStore.recordActualUsage(null, promptTokens = 1, completionTokens = 1)

        val entries = RequestDiagnosticsStore.entries.value
        val firstEntry = entries.first { it.conversationId == first.toString() }
        assertEquals(3, firstEntry.firstDivergence)
        assertEquals(42, firstEntry.serverPromptTokens)
        assertEquals(7, firstEntry.serverCompletionTokens)
        val secondEntry = entries.first { it.conversationId == second.toString() }
        assertNull(secondEntry.serverPromptTokens)
        assertNull(secondEntry.firstDivergence)
    }
}
