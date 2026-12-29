package me.rerere.rikkahub.data.datastore

import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM4.4.0：既有助手的 rich_media 本地工具一次性迁移。
 * 保留了本地工具的助手追加 RichMedia；主动清空工具列表的助手不追加；迁移只跑一次。
 */
class RichMediaToolMigrationTest {

    @Test
    fun `assistant with local tools gets rich media appended once`() {
        val settings = Settings(
            assistants = listOf(
                Assistant(localTools = listOf(LocalToolOption.TimeInfo, LocalToolOption.ScienceEngine)),
            ),
        ).normalized()

        val assistant = settings.assistants.single()
        assertTrue(assistant.localTools.contains(LocalToolOption.RichMedia))
        assertTrue(settings.richMediaToolMigrated)
    }

    @Test
    fun `assistant that disabled tools keeps an empty list`() {
        val settings = Settings(
            assistants = listOf(Assistant(localTools = emptyList())),
        ).normalized()

        assertTrue(settings.assistants.single().localTools.isEmpty())
        assertTrue(settings.richMediaToolMigrated)
    }

    @Test
    fun `already migrated assistants keep their tool list`() {
        val settings = Settings(
            assistants = listOf(Assistant(localTools = listOf(LocalToolOption.TimeInfo))),
            richMediaToolMigrated = true,
        ).normalized()

        assertEquals(
            listOf(LocalToolOption.TimeInfo),
            settings.assistants.single().localTools,
        )
    }
}
