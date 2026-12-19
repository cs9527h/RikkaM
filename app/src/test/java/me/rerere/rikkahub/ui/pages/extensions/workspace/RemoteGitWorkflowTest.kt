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
}
