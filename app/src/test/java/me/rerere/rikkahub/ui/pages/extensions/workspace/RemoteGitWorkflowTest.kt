package me.rerere.rikkahub.ui.pages.extensions.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteGitWorkflowTest {
    @Test
    fun `normalizes directories and rejects traversal`() {
        assertEquals("/srv/app", RemoteGitWorkflow.normalizeDir("/srv//app/./"))
        assertEquals("/srv", RemoteGitWorkflow.normalizeDir("/srv/app/.."))
        assertNull(RemoteGitWorkflow.normalizeDir("relative/path"))
        assertNull(RemoteGitWorkflow.normalizeDir("/srv/../../etc"))
        assertNull(RemoteGitWorkflow.normalizeDir("/srv/app\nrm -rf /"))
    }

    @Test
    fun `authorizes only workspace root and descendants`() {
        assertTrue(RemoteGitWorkflow.isAuthorized("/srv/app", "/srv/app"))
        assertTrue(RemoteGitWorkflow.isAuthorized("/srv/app", "/srv/app/sub"))
        assertFalse(RemoteGitWorkflow.isAuthorized("/srv/app", "/srv/app2"))
        assertFalse(RemoteGitWorkflow.isAuthorized("/srv/app", "/"))
        assertFalse(RemoteGitWorkflow.isAuthorized("/srv/app", "/srv/app/../other"))
    }

    @Test
    fun `builds status diff and recover commands inside authorized directory`() {
        assertTrue(RemoteGitWorkflow.build("/srv/app", "/srv/app", RemoteGitAction.STATUS)!!.script.contains("git status --short --branch"))
        assertTrue(RemoteGitWorkflow.build("/srv/app", "/srv/app", RemoteGitAction.DIFF)!!.script.contains("git diff --stat && git diff"))
        assertNotNull(RemoteGitWorkflow.build("/srv/app", "/srv/app", RemoteGitAction.RECOVER))
        assertNull(RemoteGitWorkflow.build("/srv/app", "/tmp", RemoteGitAction.STATUS))
    }

    @Test
    fun `escapes commit messages and requires explicit push authorization`() {
        val commit = RemoteGitWorkflow.build(
            "/srv/app",
            "/srv/app",
            RemoteGitAction.COMMIT,
            "fix: don't break\nnext line",
        )!!
        assertTrue(commit.script.contains("git add -A && git commit -m 'fix: don'\\''t break next line'"))
        assertNull(RemoteGitWorkflow.build("/srv/app", "/srv/app", RemoteGitAction.COMMIT, "   "))
        assertNull(RemoteGitWorkflow.build("/srv/app", "/srv/app", RemoteGitAction.PUSH))
        assertTrue(RemoteGitWorkflow.build("/srv/app", "/srv/app", RemoteGitAction.PUSH, allowPush = true)!!.script.endsWith("git push"))
    }

    @Test
    fun `stages and diffs a single authorized file with option injection blocked`() {
        val staged = RemoteGitWorkflow.stageFile("/srv/app", "/srv/app/sub", "src/Main.kt")!!
        assertEquals("cd '/srv/app/sub' && git add -- 'src/Main.kt'", staged.script)
        val odd = RemoteGitWorkflow.stageFile("/srv/app", "/srv/app", "--cached; rm -rf /")!!
        assertTrue(odd.script.endsWith("git add -- '--cached; rm -rf /'"))

        val diff = RemoteGitWorkflow.diffFile("/srv/app", "/srv/app", "dir with space/a.kt")!!
        assertTrue(diff.script.endsWith("git diff -- 'dir with space/a.kt'"))
        assertNull(RemoteGitWorkflow.stageFile("/srv/app", "/srv/app", "../outside.kt"))
        assertNull(RemoteGitWorkflow.stageFile("/srv/app", "/srv/app", "/etc/passwd"))
        assertNull(RemoteGitWorkflow.stageFile("/srv/app", "/srv/app", "bad\npath"))
        assertNull(RemoteGitWorkflow.stageFile("/srv/app", "/tmp", "a.kt"))
        assertNull(RemoteGitWorkflow.diffFile("/srv/app", "/srv/app", ""))
    }
}
