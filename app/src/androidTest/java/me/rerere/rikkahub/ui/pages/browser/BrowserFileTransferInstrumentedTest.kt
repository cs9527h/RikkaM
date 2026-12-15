package me.rerere.rikkahub.ui.pages.browser

import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * RM3-076 真机部分：真实 `filesDir`、真实 ContentResolver、真实 FileProvider。
 *
 * 覆盖 JVM 测不到的三件事：
 *  1) 下载成果/占位文件真的落在应用私有目录里（含并发占名与孤儿 `.part` 清理）；
 *  2) 未知大小的流用真实 `ContentResolver.openInputStream` 做「读前 N MB 计数」；
 *  3) 轨迹/成果能通过 FileProvider 变成可分享的 content:// Uri（导出/分享入口）。
 */
@RunWith(AndroidJUnit4::class)
class BrowserFileTransferInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var workDir: File

    @Before
    fun setUp() {
        workDir = File(context.filesDir, "browser-it-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        workDir.deleteRecursively()
    }

    @Test
    fun reserveTargetNeverHandsTheSameNameToTwoDownloads() {
        val store = BrowserFileStore(workDir)
        val threads = 6
        val names = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val workers = (1..threads).map { Thread { names += store.reserveTarget("report.pdf").name } }
        workers.forEach { it.start() }
        workers.forEach { it.join() }
        assertEquals(threads, names.size)
        names.forEach { name -> assertTrue(store.directory().resolve(name).isFile) }
    }

    @Test
    fun cleanupOrphansRemovesStalePartialsOnly() {
        val store = BrowserFileStore(workDir)
        val stale = File(store.directory(), "half.pdf.part").apply {
            writeText("x")
            setLastModified(1_000L)
        }
        val fresh = File(store.directory(), "active.pdf.part").apply { writeText("y") }
        val saved = File(store.directory(), "done.pdf").apply { writeText("z") }
        assertEquals(1, store.cleanupOrphans(maxAgeMillis = 60_000L))
        assertFalse(stale.exists())
        assertTrue(fresh.exists())
        assertTrue(saved.exists())
    }

    @Test
    fun unknownSizeIsMeasuredThroughTheRealContentResolver() {
        val payload = ByteArray(3_000) { index -> (index % 251).toByte() }
        val file = File(workDir, "upload.bin").apply { writeBytes(payload) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val resolver = context.contentResolver
        // 模拟 ContentResolver 拿不到 DISPLAY_NAME/SIZE 的情形：直接按流读，最多读上限。
        val measured = BrowserUploadSizeGuard.probe(
            open = { resolver.openInputStream(uri) },
            maxBytes = 64 * 1024,
        )
        assertEquals(payload.size.toLong(), measured)

        val tooSmallLimit = BrowserUploadSizeGuard.probe(
            open = { resolver.openInputStream(uri) },
            maxBytes = 1_024,
        )
        assertEquals("超过上限必须中止并返回 null", null, tooSmallLimit)
    }

    @Test
    fun ledgerSurvivesRestartAndPointsAtTheRealFile() = runBlocking {
        val repository = BrowserFileRepository(context)
        repository.ledger.clear()
        val store = BrowserFileStore(File(context.filesDir, BrowserFileRepository.DOWNLOAD_DIR))
        val saved = store.reserveTarget("saved.txt").apply { writeText("hello") }
        repository.ledger.record(
            BrowserDownloadRecord(
                id = "it-1",
                fileName = saved.name,
                displayName = "saved.txt",
                url = "https://example.com/saved.txt",
                host = "example.com",
                mimeType = "text/plain",
                sizeBytes = 5,
                savedAtMillis = 1L,
                status = BrowserDownloadStatus.SAVED,
            ),
        )
        repository.persistLedger()

        // 新实例 = 冷启动：台账从磁盘恢复，且文件名仍能在下载目录里解析到真实文件。
        val restarted = BrowserFileRepository(context).loadLedger()
        val record = restarted.entries().firstOrNull { it.id == "it-1" }
        assertNotNull(record)
        val file = BrowserFileRepository(context).savedFile(requireNotNull(record).fileName)
        assertNotNull("savedFile 必须能解析到真实文件", file)
        assertEquals("hello", file?.readText())

        // 台账里的名字来自网页：带 ../ 的一律解析失败。
        assertEquals(null, BrowserFileRepository(context).savedFile("../datastore/settings.preferences_pb"))
    }

    @Test
    fun traceFileCanBeSharedThroughFileProvider() {
        val traceStore = BrowserTraceStore(File(context.filesDir, "browser_traces"))
        traceStore.append(
            "it-run",
            BrowserTraceEntry(
                seq = 1,
                atMillis = 1L,
                kind = BrowserActionKind.NAVIGATE.code,
                outcome = BrowserActionOutcome.OK.code,
                target = "https://example.com/a?token=SECRET",
                host = "example.com",
            ),
        )
        val exported = File(context.cacheDir, "browser-trace-it-run.jsonl")
        assertTrue(traceStore.export("it-run", exported) > 0)
        val intent = createTraceShareIntent(context, exported, "it-run")
        assertEquals(Intent.ACTION_SEND, intent.action)
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertNotNull("分享意图必须带 content:// 附件", uri)
        assertTrue(uri.toString().startsWith("content://"))
        val text = context.contentResolver.openInputStream(requireNotNull(uri))!!.use { it.readBytes().decodeToString() }
        assertTrue(text.contains("token=***"))
        assertFalse("分享出去的文件不能带原始 token", text.contains("SECRET"))
        exported.delete()
    }

    @Test
    fun persistablePermissionRequestDegradesInsteadOfThrowing() {
        // 不是 ACTION_OPEN_DOCUMENT 给的 Uri 拿不到持久授权：必须安静降级，不能把上传打断。
        val forged = Uri.parse("content://me.rerere.rikkahub.fileprovider/browser-it-forged.txt")
        val persisted = persistUploadPermission(context, listOf(forged))
        assertEquals(0, persisted)
    }
}