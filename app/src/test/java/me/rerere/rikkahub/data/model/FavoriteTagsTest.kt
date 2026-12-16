package me.rerere.rikkahub.data.model

import me.rerere.rikkahub.data.db.entity.FavoriteEntity
import me.rerere.rikkahub.data.repository.NodeFavoriteAdapter
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteTagsTest {
    @Test
    fun `old meta json without tags decodes as empty and new tags round trip`() {
        val old = JsonInstant.decodeFromString<FavoriteMeta>("""{"title":"t","previewText":"p"}""")
        assertTrue(old.tags.isEmpty())

        val meta = old.copy(tags = listOf("work", "重要"))
        val decoded = JsonInstant.decodeFromString<FavoriteMeta>(JsonInstant.encodeToString(meta))
        assertEquals(listOf("work", "重要"), decoded.tags)
    }

    @Test
    fun `tags normalize trims dedups and caps`() {
        val tags = FavoriteTags.parse(" #work, 重要，work; , ${(1..20).joinToString(",") { "t$it" }}")
        assertEquals("work", tags.first())
        assertEquals("重要", tags[1])
        assertEquals(tags.distinct(), tags)
        assertTrue(tags.size <= FavoriteTags.MAX_TAGS)
    }

    @Test
    fun `search matches title preview and tags`() {
        assertTrue(FavoriteTags.matches("", "t", "p", emptyList()))
        assertTrue(FavoriteTags.matches("PLAN", "plan review", "x", emptyList()))
        assertTrue(FavoriteTags.matches("work", "t", "p", listOf("deep-work")))
        assertFalse(FavoriteTags.matches("music", "t", "p", listOf("work")))
    }

    @Test
    fun `favorite entity meta survives backup decode with tags`() {
        val meta = FavoriteMeta(title = "t", previewText = "p", tags = listOf("a", "b"))
        val entity = FavoriteEntity(
            id = "node:1:2", type = "node", refKey = "node:1:2", refJson = "{}", snapshotJson = "",
            metaJson = JsonInstant.encodeToString(meta), createdAt = 1, updatedAt = 1,
        )
        assertEquals(listOf("a", "b"), NodeFavoriteAdapter.decodeMeta(entity)?.tags)
        assertEquals(entity, JsonInstant.decodeFromString(JsonInstant.encodeToString(entity)))
    }
}
