package me.rerere.rikkahub.data.search

import me.rerere.rikkahub.data.db.entity.FavoriteEntity
import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.model.FavoriteMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossScopeSearchTest {
    private fun favorite(refKey: String, title: String?, preview: String?, tags: List<String> = emptyList()) =
        FavoriteEntity(
            id = refKey,
            type = "node",
            refKey = refKey,
            refJson = "{}",
            snapshotJson = "",
            metaJson = null,
            createdAt = 1L,
            updatedAt = 2L,
        ) to FavoriteMeta(title = title, subtitle = null, previewText = preview, tags = tags)

    @Test
    fun `escapes like wildcards so user input cannot widen the query`() {
        assertEquals("100\\%\\_x", CrossScopeSearch.escapeLike("100%_x"))
        assertEquals("%a\\\\b%", CrossScopeSearch.likePattern(" a\\b "))
    }

    @Test
    fun `favorite hits match title preview and tags and skip undecodable rows`() {
        val rows = listOf(
            favorite("node:1", "Kotlin notes", "coroutines"),
            favorite("node:2", "Recipe", "cake", listOf("dessert")),
            favorite("node:3", null, null),
        )
        val hits = CrossScopeSearch.favoriteHits("kotlin", rows.map { it.first }) { entity ->
            rows.firstOrNull { it.first.refKey == entity.refKey }?.second
        }
        assertEquals(listOf("node:1"), hits.map { it.id })
        val tagHits = CrossScopeSearch.favoriteHits("dessert", rows.map { it.first }) { entity ->
            rows.firstOrNull { it.first.refKey == entity.refKey }?.second
        }
        assertEquals(listOf("node:2"), tagHits.map { it.id })
        assertTrue(CrossScopeSearch.favoriteHits("  ", rows.map { it.first }) { null }.isEmpty())
    }

    @Test
    fun `file hits fall back to relative path and respect the cap`() {
        val files = (1..60).map { index ->
            ManagedFileEntity(
                id = index.toLong(),
                folder = "files",
                relativePath = "files/doc$index.txt",
                displayName = if (index == 1) "" else "doc$index.txt",
                mimeType = "text/plain",
                sizeBytes = 10,
                createdAt = 1L,
                updatedAt = index.toLong(),
            )
        }
        val hits = CrossScopeSearch.fileHits(files)
        assertEquals(CrossScopeSearch.MAX_HITS, hits.size)
        assertEquals("files/doc1.txt", hits.first().title)
        assertEquals(CrossScopeKind.FILE, hits.first().kind)
    }
}
