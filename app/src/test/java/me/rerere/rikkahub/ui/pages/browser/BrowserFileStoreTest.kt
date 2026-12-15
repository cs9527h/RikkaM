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

    @Test
    fun reserveTargetIsAtomicSoConcurrentDownloadsNeverCollide() {
        val store = store()
        val threads = 8
        val names = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val workers = (1..threads).map {
            Thread { names += store.reserveTarget("report.pdf").name }
        }
        workers.forEach { it.start() }
        workers.forEach { it.join() }
        // 每个线程都拿到一个独占的名字，且占位文件真的存在（createNewFile 抢到的那个）。
        assertEquals(threads, names.size)
        names.forEach { name -> assertTrue(store.directory().resolve(name).isFile) }
        assertEquals(threads, store.directory().listFiles()?.count { it.isFile })
    }

    @Test
    fun cleanupOrphansOnlyRemovesStalePartialFiles() {
        val store = store()
        val dir = store.directory()
        val stale = File(dir, "old.pdf.part").apply {
            writeText("x")
            setLastModified(1_000L)
        }
        val fresh = File(dir, "running.pdf.part").apply { writeText("y") }
        val saved = File(dir, "keep.pdf").apply {
            writeText("z")
            setLastModified(1_000L)
        }
        val removed = store.cleanupOrphans(now = System.currentTimeMillis(), maxAgeMillis = 60_000L)
        assertEquals(1, removed)
        assertFalse(stale.exists())
        assertTrue(fresh.exists())
        assertTrue(saved.exists())
    }

    @Test
    fun downloadGuardsKeepBoundedTimeoutsAndSizes() {
        assertTrue(BrowserFileRepository.CONNECT_TIMEOUT_MS in 1..60_000)
        assertTrue(BrowserFileRepository.READ_TIMEOUT_MS in 1..120_000)
        assertEquals("browser_downloads", BrowserFileRepository.DOWNLOAD_DIR)
        assertTrue(BrowserFilePolicy.MAX_DOWNLOAD_BYTES > 0)
        assertTrue(BrowserFileStore.DEFAULT_ORPHAN_AGE_MS > 0)
    }
}
