package me.rerere.rikkahub.ui.pages.extensions.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitStatusParserTest {
    @Test
    fun parsesBranchUpstreamAndAheadBehind() {
        val status = GitStatusParser.parse("## main...origin/main [ahead 2, behind 1]\n")
        assertEquals("main", status.branch)
        assertEquals("origin/main", status.upstream)
        assertEquals(2, status.ahead)
        assertEquals(1, status.behind)
        assertTrue(status.clean)
    }

    @Test
    fun parsesFileEntriesAndLabels() {
        val output = """
            ## feat/x
             M app/src/Main.kt
            M  app/src/Staged.kt
            A  app/src/Added.kt
            D  app/src/Deleted.kt
            ?? notes.txt
            R  old/name.kt -> new/name.kt
        """.trimIndent()
        val status = GitStatusParser.parse(output)
        assertEquals(6, status.entries.size)
        val labels = status.entries.map { it.label() }
        assertEquals(
            listOf("MODIFIED", "MODIFIED", "ADDED", "DELETED", "UNTRACKED", "RENAMED"),
            labels,
        )
        assertTrue(status.entries[0].staged.not())
        assertTrue(status.entries[1].staged)
        val renamed = status.entries.last()
        assertEquals("new/name.kt", renamed.path)
        assertEquals("old/name.kt", renamed.originalPath)
    }

    @Test
    fun detectsConflictsAndCountsThem() {
        val status = GitStatusParser.parse("UU merge.txt\nAA other.txt\n M clean.txt\n")
        assertEquals(2, status.conflicts)
        assertEquals("CONFLICT", status.entries.first().label())
    }

    @Test
    fun ignoresNoiseThatIsNotStatusLines() {
        val output = """
            user@host:~/repo${'$'} git status --porcelain=v1 -b
            ## main
             M real.kt
            On branch main
            nothing to commit, working tree clean
            some older command output
        """.trimIndent()
        val status = GitStatusParser.parse(output)
        assertEquals(1, status.entries.size)
        assertEquals("real.kt", status.entries.single().path)
        assertFalse(status.entries.single().untracked)
    }

    @Test
    fun unquotesEscapedPathsAndHandlesArrowInsideQuotes() {
        val status = GitStatusParser.parse(
            "?? \"dir/with space/文件.kt\"\nR  \"a -> b\" -> \"c.kt\"\n"
        )
        assertEquals("dir/with space/文件.kt", status.entries[0].path)
        assertEquals("c.kt", status.entries[1].path)
        assertEquals("a -> b", status.entries[1].originalPath)
    }

    @Test
    fun extractAfterSentinelDropsPreviousOutput() {
        val transcript = "旧输出\nSENTINEL-1\n## main\n M a.kt\n"
        val sliced = GitStatusParser.extractAfter(transcript, "SENTINEL-1")
        assertEquals("\n## main\n M a.kt\n", sliced)
        val status = GitStatusParser.parse(sliced)
        assertEquals("main", status.branch)
        assertEquals(1, status.entries.size)
        assertEquals("", GitStatusParser.extractAfter(transcript, "MISSING"))
    }

    @Test
    fun emptyOutputIsCleanWithoutBranch() {
        val status = GitStatusParser.parse("")
        assertNull(status.branch)
        assertTrue(status.clean)
        assertEquals(0, status.conflicts)
    }

    @Test
    fun statusScriptQuotesDirectory() {
        val script = GitStatusParser.statusScript("/home/user/my repo")
        assertTrue(script.startsWith("cd '/home/user/my repo' && git status --porcelain=v1 -b"))
    }
}
