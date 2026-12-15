package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RM3-076：显式授权之后要做的类型校验、文件名清洗与成果保存规则。 */
class BrowserFileTransferTest {
    @Test
    fun sanitizesTraversalAndControlCharacters() {
        val evil = BrowserFilePolicy.sanitizeFileName("../../datastore/settings.preferences_pb")
        assertFalse(evil.contains('/'))
        assertFalse(evil.contains(".."))
        assertEquals("settings.preferences_pb", evil)

        val controlled = BrowserFilePolicy.sanitizeFileName("报\u0000告\n.pdf")
        assertEquals("报告.pdf", controlled)

        val windowsReserved = BrowserFilePolicy.sanitizeFileName("CON.txt")
        assertEquals("_CON.txt", windowsReserved)

        val dotted = BrowserFilePolicy.sanitizeFileName("...")
        assertEquals("download", dotted)
    }

    @Test
    fun keepsNormalNameAndDropsUnsafeExtension() {
        assertEquals("季度报告.xlsx", BrowserFilePolicy.sanitizeFileName("季度报告.xlsx"))
        val script = BrowserFilePolicy.sanitizeFileName("a.<script>.js")
        assertFalse(script.contains('<'))
        assertFalse(script.contains('>'))
        assertEquals("a._script_.js", script)
        assertEquals("", BrowserFilePolicy.extensionOf("archive.verylongextension"))
    }

    @Test
    fun parsesContentDispositionVariants() {
        assertEquals("a b.txt", BrowserFilePolicy.fileNameFromDisposition("attachment; filename=\"a b.txt\""))
        // RFC 5987 的中文名优先于普通 filename
        assertEquals(
            "报告.pdf",
            BrowserFilePolicy.fileNameFromDisposition(
                "attachment; filename=\"fallback.pdf\"; filename*=UTF-8''%E6%8A%A5%E5%91%8A.pdf",
            ),
        )
        // 引号里的分号不能截断参数
        assertEquals("a;b.txt", BrowserFilePolicy.fileNameFromDisposition("attachment; filename=\"a;b.txt\""))
        assertNull(BrowserFilePolicy.fileNameFromDisposition("attachment"))
        assertNull(BrowserFilePolicy.fileNameFromDisposition(null))
    }

    @Test
    fun uploadRequiresWebPageKnownSizeAndAcceptedType() {
        assertEquals(
            BrowserFileDenyReason.NOT_WEB_PAGE,
            denyReason(BrowserFilePolicy.decideUpload("file:///sdcard/a.txt", "a.txt", "text/plain", 10)),
        )
        assertEquals(
            BrowserFileDenyReason.UNKNOWN_SIZE,
            denyReason(BrowserFilePolicy.decideUpload("https://example.com", "a.txt", "text/plain", -1)),
        )
        assertEquals(
            BrowserFileDenyReason.EMPTY_FILE,
            denyReason(BrowserFilePolicy.decideUpload("https://example.com", "a.txt", "text/plain", 0)),
        )
        assertEquals(
            BrowserFileDenyReason.UPLOAD_TOO_LARGE,
            denyReason(
                BrowserFilePolicy.decideUpload(
                    "https://example.com",
                    "big.bin",
                    "application/octet-stream",
                    BrowserFilePolicy.MAX_UPLOAD_BYTES + 1,
                ),
            ),
        )
        assertEquals(
            BrowserFileDenyReason.TYPE_NOT_ACCEPTED,
            denyReason(BrowserFilePolicy.decideUpload("https://example.com", "a.pdf", "application/pdf", 10, "image/*")),
        )

        val allowed = BrowserFilePolicy.decideUpload("https://example.com/upload", "照片.PNG", "image/png", 2048, "image/*")
        assertTrue(allowed is BrowserFileDecision.Allow)
        assertEquals("照片.png", (allowed as BrowserFileDecision.Allow).fileName)
        assertEquals("image/png", allowed.mimeType)
    }

    @Test
    fun uploadBlocksExecutablesUnlessPageExplicitlyAccepts() {
        assertEquals(
            BrowserFileDenyReason.EXECUTABLE_BLOCKED,
            denyReason(BrowserFilePolicy.decideUpload("https://example.com", "app.apk", "application/octet-stream", 1024)),
        )
        assertEquals(
            BrowserFileDenyReason.EXECUTABLE_BLOCKED,
            denyReason(BrowserFilePolicy.decideUpload("https://example.com", "run.sh", "text/plain", 1024, "text/*")),
        )
        val explicit = BrowserFilePolicy.decideUpload(
            "https://example.com",
            "app.apk",
            "application/vnd.android.package-archive",
            1024,
            "application/vnd.android.package-archive",
        )
        assertTrue(explicit is BrowserFileDecision.Allow)
    }

    @Test
    fun downloadRejectsNonWebUrlsExecutablesAndEmptyFiles() {
        assertEquals(
            BrowserFileDenyReason.NOT_WEB_PAGE,
            denyReason(BrowserFilePolicy.decideDownload("data:text/html,<b>x</b>", "x.html", "text/html", 10)),
        )
        assertEquals(
            BrowserFileDenyReason.NOT_WEB_PAGE,
            denyReason(BrowserFilePolicy.decideDownload("blob:https://example.com/uuid", "x.bin", null, 10)),
        )
        assertEquals(
            BrowserFileDenyReason.EXECUTABLE_BLOCKED,
            denyReason(BrowserFilePolicy.decideDownload("https://example.com/a.apk", "a.apk", "application/vnd.android.package-archive", 10)),
        )
        assertEquals(
            BrowserFileDenyReason.EMPTY_FILE,
            denyReason(BrowserFilePolicy.decideDownload("https://example.com/a.pdf", "a.pdf", "application/pdf", 0)),
        )
        assertEquals(
            BrowserFileDenyReason.DOWNLOAD_TOO_LARGE,
            denyReason(
                BrowserFilePolicy.decideDownload(
                    "https://example.com/big.iso",
                    "big.iso",
                    "application/octet-stream",
                    BrowserFilePolicy.MAX_DOWNLOAD_BYTES + 1,
                ),
            ),
        )
    }

    @Test
    fun downloadQuarantinesHtmlAndScriptsAsPlainText() {
        val html = BrowserFilePolicy.decideDownload("https://example.com/a.html", "a.html", "text/html", 100)
        assertTrue(html is BrowserFileDecision.Allow)
        html as BrowserFileDecision.Allow
        assertEquals("a.txt", html.fileName)
        assertEquals("text/plain", html.mimeType)
        assertTrue(html.quarantined)

        // 扩展名看不出来但 MIME 是脚本时同样要隔离
        val script = BrowserFilePolicy.decideDownload("https://example.com/run", "run", "application/javascript", 100)
        script as BrowserFileDecision.Allow
        assertEquals("run.txt", script.fileName)
        assertTrue(script.quarantined)
    }

    @Test
    fun downloadDerivesNameFromUrlAndDisposition() {
        val fromUrl = BrowserFilePolicy.decideDownload(
            "https://example.com/files/%E6%8A%A5%E5%91%8A.pdf?v=2",
            null,
            "application/pdf",
            100,
        )
        assertEquals("报告.pdf", (fromUrl as BrowserFileDecision.Allow).fileName)

        val fromHeader = BrowserFilePolicy.decideDownload(
            "https://example.com/download?id=7",
            BrowserFilePolicy.fileNameFromDisposition("attachment; filename*=UTF-8''%E5%AD%A3%E5%BA%A6.xlsx"),
            null,
            100,
        )
        assertEquals("季度.xlsx", (fromHeader as BrowserFileDecision.Allow).fileName)

        // 只有主机名时不能把 .com 当扩展名判成可执行文件
        val hostOnly = BrowserFilePolicy.decideDownload("https://example.com", null, null, -1)
        hostOnly as BrowserFileDecision.Allow
        assertEquals("download-example.com.bin", hostOnly.fileName)
        assertFalse(hostOnly.quarantined)
    }

    @Test
    fun uniqueFileNameNeverOverwrites() {
        assertEquals("报告.pdf", BrowserFilePolicy.uniqueFileName("报告.pdf", emptySet()))
        assertEquals("报告 (1).pdf", BrowserFilePolicy.uniqueFileName("报告.pdf", setOf("报告.pdf")))
        assertEquals("报告 (2).pdf", BrowserFilePolicy.uniqueFileName("报告.pdf", setOf("报告.pdf", "报告 (1).pdf")))
        // 大小写不同也算同名，避免在大小写不敏感的存储上互相覆盖
        assertEquals("A (1).PDF", BrowserFilePolicy.uniqueFileName("A.PDF", setOf("a.pdf")))
        assertEquals("noext (1)", BrowserFilePolicy.uniqueFileName("noext", setOf("noext")))
    }

    @Test
    fun pickerMimeTypesFollowAcceptAttribute() {
        assertArrayEquals(arrayOf("*/*"), BrowserFilePolicy.pickerMimeTypes(null, { null }))
        assertArrayEquals(arrayOf("*/*"), BrowserFilePolicy.pickerMimeTypes("*/*", { null }))
        assertArrayEquals(
            arrayOf("image/jpeg", "image/png", "application/pdf"),
            BrowserFilePolicy.pickerMimeTypes("image/jpeg,image/png,.pdf", { extension ->
                when (extension) {
                    "pdf" -> "application/pdf"
                    else -> null
                }
            }),
        )
        // 认不出来的扩展名整体退回 */*，不要让用户选不了文件
        assertArrayEquals(arrayOf("*/*"), BrowserFilePolicy.pickerMimeTypes(".weirdext", { null }))
    }

    @Test
    fun percentDecodeKeepsUnknownSequences() {
        assertEquals("100%完成.txt", BrowserFilePolicy.percentDecodeUtf8("100%完成.txt"))
        assertEquals("..", BrowserFilePolicy.percentDecodeUtf8("%2e%2e"))
        assertEquals("a b", BrowserFilePolicy.percentDecodeUtf8("a b"))
        assertEquals("%zz", BrowserFilePolicy.percentDecodeUtf8("%zz"))
    }

    @Test
    fun ledgerUpdatesStatusCapsAndSurvivesRestart() {
        val ledger = BrowserDownloadLedger(capacity = 2)
        ledger.record(BrowserDownloadRecord(id = "1", fileName = "a.pdf", status = BrowserDownloadStatus.RUNNING))
        ledger.record(BrowserDownloadRecord(id = "2", fileName = "b.pdf", status = BrowserDownloadStatus.RUNNING))
        ledger.record(BrowserDownloadRecord(id = "3", fileName = "c.pdf", status = BrowserDownloadStatus.RUNNING))
        assertEquals(listOf("2", "3"), ledger.entries().map { it.id })

        ledger.update("3", BrowserDownloadStatus.SAVED, sizeBytes = 1024)
        assertEquals(1024L, ledger.find("3")!!.sizeBytes)
        assertEquals(listOf("3"), ledger.saved().map { it.id })
        assertNull(ledger.update("missing", BrowserDownloadStatus.SAVED))

        val restored = BrowserDownloadLedger.fromJson(ledger.toJson(), capacity = 2)
        assertEquals(listOf("2", "3"), restored.entries().map { it.id })
        assertEquals(BrowserDownloadStatus.SAVED, restored.find("3")!!.status)

        // 台账文件被写坏时按空台账处理，不能把界面一起带崩
        assertEquals(0, BrowserDownloadLedger.fromJson("{not json").entries().size)
        assertEquals(0, BrowserDownloadLedger.fromJson(null).entries().size)

        assertTrue(restored.remove("2"))
        assertFalse(restored.remove("2"))
        assertEquals(listOf("3"), restored.entries().map { it.id })
    }

    private fun denyReason(decision: BrowserFileDecision): BrowserFileDenyReason {
        assertTrue("expected deny but was $decision", decision is BrowserFileDecision.Deny)
        return (decision as BrowserFileDecision.Deny).reason
    }

    private fun assertArrayEquals(expected: Array<String>, actual: Array<String>) {
        assertEquals(expected.toList(), actual.toList())
    }
}