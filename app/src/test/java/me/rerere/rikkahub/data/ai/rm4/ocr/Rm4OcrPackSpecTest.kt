package me.rerere.rikkahub.data.ai.rm4.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4OcrPackSpecTest {
    @Test
    fun `pack files have pinned sha256 and positive sizes`() {
        assertTrue(Rm4OcrPackSpec.files.isNotEmpty())
        Rm4OcrPackSpec.files.forEach { file ->
            assertEquals(64, file.sha256.length)
            assertTrue(file.sha256.all { it in '0'..'9' || it in 'a'..'f' })
            assertTrue(file.size > 0)
            assertTrue(file.urls.all { it.startsWith("https://") })
        }
        assertEquals(Rm4OcrPackSpec.files.sumOf { it.size }, Rm4OcrPackSpec.totalBytes)
        assertTrue("pack stays small and downloadable", Rm4OcrPackSpec.totalBytes < 8L * 1024 * 1024)
    }

    @Test
    fun `mirror url is prepended only for http and https bases`() {
        val worker = Rm4OcrPackSpec.files.first { it.path == "worker.min.js" }
        val withMirror = Rm4OcrPackSpec.downloadCandidates(worker, "https://mirror.example.com/rikkam/ocr/")
        assertEquals(
            "https://mirror.example.com/rikkam/ocr/${Rm4OcrPackSpec.VERSION}/worker.min.js",
            withMirror.first(),
        )
        assertEquals(worker.urls.size + 1, withMirror.size)

        assertEquals(worker.urls, Rm4OcrPackSpec.downloadCandidates(worker, "file:///etc/passwd"))
        assertEquals(worker.urls, Rm4OcrPackSpec.downloadCandidates(worker, "  "))
        val http = Rm4OcrPackSpec.downloadCandidates(worker, "http://192.168.1.2/pack")
        assertTrue(http.first().startsWith("http://192.168.1.2/pack/${Rm4OcrPackSpec.VERSION}/"))
    }

    @Test
    fun `only whitelisted relative paths are served from pack directory`() {
        assertTrue(Rm4OcrPackSpec.isAllowedPackPath("tesseract.min.js"))
        assertTrue(Rm4OcrPackSpec.isAllowedPackPath("tessdata/chi_sim.traineddata.gz"))
        assertFalse(Rm4OcrPackSpec.isAllowedPackPath("../shared_prefs/secret.xml"))
        assertFalse(Rm4OcrPackSpec.isAllowedPackPath("tessdata/../pack.lock"))
        assertFalse(Rm4OcrPackSpec.isAllowedPackPath(""))
    }
}
