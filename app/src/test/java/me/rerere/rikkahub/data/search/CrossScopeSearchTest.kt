package me.rerere.rikkahub.data.search

import me.rerere.rikkahub.data.db.entity.FavoriteEntity
import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.model.ProjectTask
import me.rerere.rikkahub.data.model.ProjectTaskStatus
import me.rerere.rikkahub.data.repository.ProjectTaskSearchHit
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

    @Test
    fun `memory hits include global and assistant scopes but never session or project scopes`() {
        val memories = listOf(
            MemoryFileEntity("__global__", "/prefs/editor.md", "---\ndescription: editor\n---\nUse Kotlin formatting", 10L),
            MemoryFileEntity("assistant-1", "/notes/kotlin.md", "Kotlin coroutines notes", 20L),
            MemoryFileEntity("session:abc", "/private.md", "kotlin secret", 30L),
            MemoryFileEntity("project:xyz", "/project.md", "kotlin project", 40L),
            MemoryFileEntity("assistant-1", "/deleted.md", "kotlin", 50L, deletedAt = 1L),
        )
        val hits = CrossScopeSearch.memoryHits(memories)
        assertEquals(listOf("memory:__global__:/prefs/editor.md", "memory:assistant-1:/notes/kotlin.md"), hits.map { it.id })
        assertEquals(CrossScopeKind.MEMORY, hits.first().kind)
        assertEquals("editor", hits.first().title)
        assertEquals("__global__", hits.first().scope)
        assertEquals("/notes/kotlin.md", hits.last().path)
        assertTrue(hits.all { it.subtitle.isNotBlank() })
    }

    @Test
    fun `task hits keep workspace and task ids for board navigation`() {
        val hits = CrossScopeSearch.taskHits(
            listOf(
                ProjectTaskSearchHit(
                    workspaceId = "ws-1",
                    workspaceName = "Alpha",
                    task = ProjectTask(id = "t-1", title = "Kotlin migration", detail = "step 2", status = ProjectTaskStatus.OPEN, updatedAt = 50L),
                ),
                ProjectTaskSearchHit(
                    workspaceId = "ws-2",
                    workspaceName = "Beta",
                    task = ProjectTask(id = "t-2", title = "Release notes", detail = "", status = ProjectTaskStatus.DONE, updatedAt = 60L),
                ),
            ),
        )
        assertEquals(2, hits.size)
        assertEquals(CrossScopeKind.TASK, hits.first().kind)
        assertEquals("task:ws-1:t-1", hits.first().id)
        assertEquals("ws-1", hits.first().workspaceId)
        assertEquals("t-1", hits.first().taskId)
        assertTrue(hits.first().subtitle.contains("Alpha"))
        assertTrue(hits.first().subtitle.contains("待办"))
        assertTrue(hits.last().subtitle.contains("已完成"))
    }
}
