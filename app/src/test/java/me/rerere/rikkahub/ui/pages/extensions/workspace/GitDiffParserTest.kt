package me.rerere.rikkahub.ui.pages.extensions.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitDiffParserTest {
    @Test
    fun `classifies added removed context hunk and meta lines`() {
        val raw = listOf(
            "cd '/srv/app' && git diff -- 'a.kt'",
            "diff --git a/a.kt b/a.kt",
            "index 111..222 100644",
            "--- a/a.kt",
            "+++ b/a.kt",
            "@@ -1,3 +1,3 @@",
            " context",
            "-old line",
            "+new line",
            "\\ No newline at end of file",
        ).joinToString("\n")
        val lines = GitDiffParser.parse(raw)
        assertEquals(
            listOf(
                GitDiffParser.LineKind.META,
                GitDiffParser.LineKind.META,
                GitDiffParser.LineKind.META,
                GitDiffParser.LineKind.META,
                GitDiffParser.LineKind.HUNK,
                GitDiffParser.LineKind.CONTEXT,
                GitDiffParser.LineKind.REMOVED,
                GitDiffParser.LineKind.ADDED,
                GitDiffParser.LineKind.NO_NEWLINE,
            ),
            lines.map { it.kind },
        )
        assertEquals("+new line", lines[7].text)
    }

    @Test
    fun `returns empty without diff header`() {
        assertTrue(GitDiffParser.parse("").isEmpty())
        assertTrue(GitDiffParser.parse("user@host:\$ git diff -- missing.kt\n").isEmpty())
        assertTrue(GitDiffParser.parse("some unrelated output\n+not a diff").isEmpty())
    }
}
