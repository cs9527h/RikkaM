package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemoryClassificationTest {
    @Test
    fun `category and tags round trip through frontmatter`() {
        val file = MemoryFile(
            path = "/topics/java.md",
            content = "---\nname: java\ntitle: Java\n---\nbody",
            updatedAt = 1,
        )
        val next = file.contentWith(
            title = "Java",
            description = "backend",
            aliases = emptyList(),
            body = "body",
            category = MemoryKind.PREFERENCE,
            tags = listOf("work", "work", " favorite "),
        )
        val parsed = MemoryFile(path = "/topics/java.md", content = next, updatedAt = 2)
        assertEquals(MemoryKind.PREFERENCE, parsed.kind)
        assertEquals(listOf("work", "favorite"), parsed.tags)
        assertEquals("body\n", parsed.body)
    }

    @Test
    fun `legacy four argument edit preserves classification and unknown category is null`() {
        val content = "---\nname: a\ndescription: old\ncategory: task\ntags: [x, y]\n---\nold body"
        val file = MemoryFile(path = "/a.md", content = content, updatedAt = 1)
        val next = file.contentWith("Title", "new", emptyList(), "new body")
        val parsed = MemoryFile(path = "/a.md", content = next, updatedAt = 2)
        assertEquals(MemoryKind.TASK, parsed.kind)
        assertEquals(listOf("x", "y"), parsed.tags)
        assertEquals("new", parsed.description)

        val cleared = file.contentWith("Title", "new", emptyList(), "body", category = null, tags = emptyList())
        val clearedParsed = MemoryFile(path = "/a.md", content = cleared, updatedAt = 3)
        assertNull(clearedParsed.kind)
        assertEquals(emptyList<String>(), clearedParsed.tags)
    }

    @Test
    fun `tags are normalized and capped`() {
        val many = (1..30).map { "t$it" } + listOf("", "  ", "#dup", "dup")
        val normalized = MemoryFile.normalizeTags(many)
        assertEquals(MemoryFile.MAX_TAGS, normalized.size)
        assertEquals(normalized.distinct(), normalized)
        assertEquals(listOf("a", "b"), MemoryFile.normalizeTags(listOf("a, b，a")))
        assertEquals(MemoryKind.KNOWLEDGE, MemoryKind.fromKey(" Knowledge "))
        assertNull(MemoryKind.fromKey("unknown"))
    }

    @Test
    fun `confidence and source are bounded and editable`() {
        val file = MemoryFile(
            path = "/facts/a.md",
            content = "---\nname: a\nconfidence: 0.7\nsource: user chat\n---\nbody",
            updatedAt = 1,
        )
        assertEquals(0.7, file.confidence!!, 0.0001)
        assertEquals("user chat", file.source)

        val edited = file.contentWith("A", "d", emptyList(), "body", confidence = 1.5, source = "  doc  ")
        val parsed = MemoryFile("/facts/a.md", edited, 2)
        assertNull(parsed.confidence)
        assertEquals("doc", parsed.source)

        val invalid = MemoryFile("/facts/b.md", "---\nname: b\nconfidence: 2.0\n---\nbody", 1)
        assertNull(invalid.confidence)
        val cleared = file.contentWith("A", "d", emptyList(), "body", confidence = null, source = null)
        val clearedParsed = MemoryFile("/facts/a.md", cleared, 3)
        assertNull(clearedParsed.confidence)
        assertNull(clearedParsed.source)
    }
}
