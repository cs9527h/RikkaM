package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * RM3-076 多文件上传：一次最多 10 个、逐文件判定、越界的单独拒绝，
 * 以及「拿不到大小时读前 N MB 计数」的兜底（不把整个大文件读完）。
 */
class BrowserUploadBatchTest {
    private val page = "https://example.com/upload"

    private fun candidate(
        name: String,
        mime: String = "image/png",
        size: Long = 1_024L,
        index: Int = 0,
    ) = BrowserUploadCandidate(name = name, mimeType = mime, sizeBytes = size, index = index)

    @Test
    fun everyFileInTheBatchIsCheckedOnItsOwn() {
        val batch = BrowserFilePolicy.decideUploadBatch(
            pageUrl = page,
            candidates = listOf(
                candidate("photo.png", index = 0),
                candidate("setup.exe", mime = "application/octet-stream", index = 1),
                candidate("evil.html", mime = "text/html", index = 2),
                candidate("notes.pdf", mime = "application/pdf", index = 3),
            ),
            accept = "image/png,application/pdf",
        )
        // 一个不合格不会把整批拖下水：合格的两个照常上传。
        assertEquals(listOf(0, 3), batch.allowed.map { it.index })
        assertEquals(listOf(1, 2), batch.denied.map { it.candidate.index })
        assertEquals(4, batch.total)
        assertFalse(batch.allDenied)
        assertTrue(batch.denied.any { it.reason.code == "EXECUTABLE_BLOCKED" })
    }

    @Test
    fun extraFilesBeyondTheCapAreExplicitlyDenied() {
        val candidates = (1..12).map { index -> candidate("file-$index.png", index = index - 1) }
        val batch = BrowserFilePolicy.decideUploadBatch(pageUrl = page, candidates = candidates)
        assertEquals(BrowserFilePolicy.MAX_UPLOAD_FILES, batch.allowed.size)
        assertEquals(2, batch.denied.size)
        assertTrue(batch.denied.all { it.reason == BrowserFileDenyReason.TOO_MANY_FILES })
        assertEquals(12, batch.total)
    }

    @Test
    fun pageAcceptListIsHonouredPerFile() {
        val batch = BrowserFilePolicy.decideUploadBatch(
            pageUrl = page,
            candidates = listOf(
                candidate("shot.png", mime = "image/png", index = 0),
                candidate("movie.mp4", mime = "video/mp4", index = 1),
            ),
            accept = "image/*",
        )
        assertEquals(listOf(0), batch.allowed.map { it.index })
        assertEquals(BrowserFileDenyReason.TYPE_NOT_ACCEPTED, batch.denied.single().reason)
    }

    @Test
    fun allDeniedBatchIsReportedAsSuch() {
        val batch = BrowserFilePolicy.decideUploadBatch(
            pageUrl = page,
            candidates = listOf(candidate("a.apk", mime = "application/vnd.android.package-archive", index = 0)),
        )
        assertTrue(batch.allowed.isEmpty())
        assertTrue(batch.allDenied)
    }

    @Test
    fun unknownSizeIsMeasuredUpToTheLimitAndAbortsEarly() {
        val small = BrowserUploadSizeGuard.probe({ ByteArrayInputStream(ByteArray(2_048)) })
        assertEquals(2_048L, small)

        // 2 MB 的流、上限 1 KB：读一小段就要判定超限，返回 null 而不是把流读完。
        var readTotal = 0L
        val huge: InputStream = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val chunk = minOf(len, 8 * 1024)
                readTotal += chunk
                java.util.Arrays.fill(b, off, off + chunk, 0)
                return chunk
            }
        }
        assertNull(BrowserUploadSizeGuard.probe({ huge }, maxBytes = 1_024L))
        assertTrue("探测必须在超限后立刻停止，实际读了 $readTotal 字节", readTotal <= 16L * 1024)

        assertNull(BrowserUploadSizeGuard.probe({ null }))
        assertEquals(BrowserFilePolicy.MAX_UPLOAD_BYTES, BrowserUploadSizeGuard.PROBE_LIMIT_BYTES)
    }

    @Test
    fun explicitSizeOverTheLimitIsRejectedByThePolicy() {
        val batch = BrowserFilePolicy.decideUploadBatch(
            pageUrl = page,
            candidates = listOf(candidate("huge.png", size = BrowserFilePolicy.MAX_UPLOAD_BYTES + 1, index = 0)),
        )
        assertTrue(batch.allowed.isEmpty())
        assertEquals(BrowserFileDenyReason.UPLOAD_TOO_LARGE, batch.denied.single().reason)
    }

    @Test
    fun runIdAndTraceAreNotTouchedByPurePolicyCode() {
        // 纯策略层不该产生任何 IO/状态：这里只确认常量语义，防止有人把上传判定写回页面里。
        assertEquals(10, BrowserFilePolicy.MAX_UPLOAD_FILES)
        assertEquals(32L * 1024 * 1024, BrowserFilePolicy.MAX_UPLOAD_BYTES)
        assertTrue(BrowserFilePolicy.MAX_DOWNLOAD_BYTES > BrowserFilePolicy.MAX_UPLOAD_BYTES)
    }
}