package me.rerere.rikkahub.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectArtifactSharePolicyTest {
    @Test
    fun fileNameKeepsTextExtensionAndStripsTraversal() {
        assertEquals("规格说明.md", ProjectArtifactSharePolicy.fileName("规格说明", "../../docs/spec.md"))
        assertEquals("main.kt", ProjectArtifactSharePolicy.fileName("main", "src/main.kt"))
    }

    @Test
    fun executableExtensionFallsBackToTxt() {
        val name = ProjectArtifactSharePolicy.fileName("installer", "bin/payload.apk")
        assertEquals("installer.txt", name)
    }

    @Test
    fun controlCharactersAndEmptyTitleAreSanitized() {
        assertEquals("artifact.md", ProjectArtifactSharePolicy.fileName("\u0000../../", "a.md"))
        assertFalse(ProjectArtifactSharePolicy.fileName("a/b:c", "a.md").contains('/'))
        assertFalse(ProjectArtifactSharePolicy.fileName("a/b:c", "a.md").contains(':'))
        assertTrue(ProjectArtifactSharePolicy.fileName("x".repeat(200), "a.md").length <= 48 + 3)
    }

    @Test
    fun oversizeTextIsRejected() {
        assertNull(ProjectArtifactSharePolicy.rejectionReason("small"))
        assertTrue(
            ProjectArtifactSharePolicy.rejectionReason("x".repeat(ProjectArtifactSharePolicy.MAX_SHARE_BYTES + 1))!!
                .contains("10MB"),
        )
    }

    @Test
    fun onlyWhitelistedTextExtensionsAreShareable() {
        assertTrue(ProjectArtifactSharePolicy.isTextExtension("docs/spec.md"))
        assertTrue(ProjectArtifactSharePolicy.isTextExtension("src/main.KT"))
        assertFalse(ProjectArtifactSharePolicy.isTextExtension("app.apk"))
        assertFalse(ProjectArtifactSharePolicy.isTextExtension("no-extension"))
    }
}
