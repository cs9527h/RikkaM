package me.rerere.rikkahub.data.ai

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.migration.SettingsJsonMigrator
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/** RM3-016：固定消息从 Settings 持久化到请求上下文裁剪的端到端契约。 */
class PinnedContextIntegrationTest {
    private fun messages(count: Int): List<UIMessage> = List(count) { index ->
        UIMessage(
            role = if (index % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("message-$index")),
        )
    }

    @Test
    fun `pinned message ids survive settings serialization`() {
        val ids = setOf(Uuid.random(), Uuid.random())
        val settings = Settings().copy(pinnedMessageIds = ids)

        val encoded = JsonInstant.encodeToString(settings)
        val restored = JsonInstant.decodeFromString<Settings>(SettingsJsonMigrator.migrate(encoded))

        assertEquals(ids, restored.pinnedMessageIds)
    }

    @Test
    fun `buildBaseMessages keeps pinned message outside context window`() {
        val history = messages(20)
        val pinned = history[2]

        val base = buildBaseMessages(
            systemPrompt = "system",
            messages = history,
            contextMessageLimit = 10,
            pinnedMessageIds = setOf(pinned.id),
        )

        assertTrue(base.any { it.id == pinned.id })
        assertTrue(base.indexOf(pinned) >= 0)
        assertTrue(base.indexOf(pinned) < base.indexOf(history.last()))
    }
}
