package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRetentionPolicyTest {
    private fun file(path: String, frontmatter: String = "") = MemoryFile(
        path = path,
        content = "---\nname: x\n$frontmatter---\nbody",
        updatedAt = 1,
    )

    @Test
    fun `high importance confidence and pinned paths are protected`() {
        val policy = MemoryRetentionPolicy()
        assertTrue(policy.isProtected(file("/a.md", "importance: 3\n")))
        assertTrue(policy.isProtected(file("/b.md", "confidence: 0.9\n")))
        assertTrue(policy.isProtected(file(MemoryFile.PROFILE_PATH)))
        assertTrue(policy.isProtected(file("/c.md", "category: fact\nsource: user chat\n")))
        assertFalse(policy.isProtected(file("/d.md", "importance: 1\nconfidence: 0.2\n")))
    }

    @Test
    fun `policy thresholds are configurable and partition keeps protected apart`() {
        val low = file("/low.md", "importance: 1\n")
        val high = file("/high.md", "importance: 4\n")
        val strict = MemoryRetentionPolicy(minProtectedImportance = 5, protectPinnedPaths = emptySet(), protectFactsWithSource = false)
        assertFalse(strict.isProtected(low))
        assertFalse(strict.isProtected(high))
        val (protected, purgeable) = MemoryRetentionPolicy().partitionTrashed(listOf(low, high))
        assertEquals(listOf(high), protected)
        assertEquals(listOf(low), purgeable)
    }
}
