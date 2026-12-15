package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** RM3-076 的成果落盘：只写自己的目录、不覆盖同名成果、不许用名字跳出目录。 */
class BrowserFileStoreTest {
    private fun store(): BrowserFileStore = BrowserFileStore(Files.createTempDirectory("browser-store").toFile())

    @Test
    fun uniqueTargetNeverOverwritesExistingResults() {
        val store = store()
        store.directory().resolve("报告.pdf").writeText("v1")
        assertEquals("报告 (1).pdf", store.uniqueTarget("报告.pdf").name)
        store.directory().resolve("报告 (1).pdf").writeText("v2")
        assertEquals("报告 (2).pdf", store.uniqueTarget("报告.pdf").name)
    }

    @Test
    fun rejectsTraversalNamesWhenResolvingAndDeleting() {
        val store = store()
        store.directory().resolve("ok.txt").writeText("ok")
        val outside = File(store.directory().parentFile, "outside.txt").apply { writeText("secret") }
        assertNotNull(store.resolveExisting("ok.txt"))
        assertNull(store.resolveExisting("../outside.txt"))
        assertFalse(store.delete("../outside.txt"))
        assertTrue(outside.exists())
        assertTrue(store.delete("ok.txt"))
        assertNull(store.resolveExisting("ok.txt"))
        outside.delete()
    }

    @Test
    fun listsOnlyFilesAndKeepsTakenNames() {
        val store = store()
        store.directory().resolve("a.txt").writeText("a")
        store.directory().resolve("sub").mkdirs()
        assertEquals(listOf("a.txt"), store.listFiles().map { it.name })
        assertEquals(setOf("a.txt"), store.takenNames())
        assertNull(store.resolveExisting("sub"))
    }
}