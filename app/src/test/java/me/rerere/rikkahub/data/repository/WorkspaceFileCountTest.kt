package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.runBlocking
import me.rerere.workspace.WorkspaceFileEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceFileCountTest {
    private fun file(path: String) = WorkspaceFileEntry(path, path.substringAfterLast('/'), false, 1, 0)
    private fun dir(path: String) = WorkspaceFileEntry(path, path.substringAfterLast('/'), true, 0, 0)

    @Test
    fun `counts files recursively and bounds traversal`() = runBlocking {
        val tree = mapOf(
            "/" to listOf(file("/a.txt"), dir("/sub")),
            "/sub" to listOf(file("/sub/b.md"), file("/sub/c.kt")),
        )
        assertEquals(3, countWorkspaceEntries(100) { tree[it].orEmpty() })
        assertEquals(1, countWorkspaceEntries(2) { tree[it].orEmpty() })
    }

    @Test
    fun `listing failure does not crash and sibling directories count`() = runBlocking {
        val tree = mapOf("/" to listOf(dir("/bad"), dir("/ok")), "/ok" to listOf(file("/ok/x")))
        assertEquals(1, countWorkspaceEntries(100) { path ->
            if (path == "/bad") error("io") else tree[path].orEmpty()
        })
        assertEquals(0, countWorkspaceEntries(0) { error("not called") })
    }
}
