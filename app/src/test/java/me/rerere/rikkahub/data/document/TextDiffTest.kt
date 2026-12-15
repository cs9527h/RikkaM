package me.rerere.rikkahub.data.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextDiffTest {
    @Test
    fun identicalTextIsAllSame() {
        val result = TextDiff.diff("a\nb\nc", "a\nb\nc")
        assertFalse(result.truncated)
        assertEquals(3, result.lines.size)
        assertTrue(result.lines.all { it.kind == DiffLine.Kind.SAME })
    }

    @Test
    fun middleChangeKeepsSurroundingLines() {
        val result = TextDiff.diff("a\nb\nc", "a\nB\nc")
        assertFalse(result.truncated)
        assertEquals(
            listOf(DiffLine.Kind.SAME, DiffLine.Kind.REMOVED, DiffLine.Kind.ADDED, DiffLine.Kind.SAME),
            result.lines.map { it.kind },
        )
        assertEquals("b", result.lines[1].text)
        assertEquals("B", result.lines[2].text)
    }

    @Test
    fun insertionAndDeletionHaveCorrectLineNumbers() {
        val added = TextDiff.diff("a\nc", "a\nb\nc")
        assertEquals(DiffLine.Kind.ADDED, added.lines[1].kind)
        assertEquals(2, added.lines[1].newLine)
        assertEquals(null, added.lines[1].oldLine)

        val removed = TextDiff.diff("a\nb\nc", "a\nc")
        assertEquals(DiffLine.Kind.REMOVED, removed.lines[1].kind)
        assertEquals(2, removed.lines[1].oldLine)
        assertEquals(null, removed.lines[1].newLine)
    }

    @Test
    fun crlfIsNormalized() {
        val result = TextDiff.diff("a\r\nb", "a\nb")
        assertFalse(result.truncated)
        assertTrue(result.lines.all { it.kind == DiffLine.Kind.SAME })
    }

    @Test
    fun emptyTextIsZeroLines() {
        assertTrue(TextDiff.diff("", "").lines.isEmpty())
        assertEquals(DiffLine.Kind.ADDED, TextDiff.diff("", "x").lines.single().kind)
    }

    @Test
    fun oversizedMiddleFallsBackAndMarksTruncated() {
        val old = (1..900).joinToString("\n") { "old-$it" }
        val new = (1..900).joinToString("\n") { "new-$it" }
        val result = TextDiff.diff(old, new)
        assertTrue(result.truncated)
        assertTrue(result.lines.size <= 4_000)
    }
}
