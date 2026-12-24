package me.rerere.rikkahub.data.ai.rm4.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * 离线 OCR 资源包生命周期端到端测试：
 * 本地 HTTP 镜像下载（模拟资源包 CDN）→ SHA-256/大小校验 → 篡改检测 → 重新校验安装 →
 * 关闭服务器断网 → WebView 经仅回环临时服务同源加载脚本与 Worker → bbox/置信度解析 →
 * 删除资源包后拒绝识别 → 重新下载安装后恢复识别。
 *
 * 生命周期用例使用固定大小的测试替身脚本；真实 tesseract.js/Worker/WASM/中文模型由 CI 注入
 * 测试资产并由 realProductionPackRecognizesOfflineWhenStaged 真实执行，基础 APK 不包含它们。
 */
@RunWith(AndroidJUnit4::class)
class Rm4OfflineOcrEndToEndTest {
    private lateinit var context: Context
    private lateinit var image: File
    private val servers = mutableListOf<LocalPackServer>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Rm4OcrPackManager.delete(context)
        Rm4OcrPackManager.setMirrorBase(context, null)
        image = File(context.cacheDir, "rm4-ocr-e2e.jpg")
        val bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        Paint().apply { color = Color.BLACK; textSize = 42f }.also { canvas.drawText("RM4 OCR", 32f, 100f, it) }
        FileOutputStream(image).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
    }

    @After
    fun tearDown() {
        servers.forEach { runCatching { it.stop() } }
        servers.clear()
        Rm4OcrPackManager.delete(context)
        Rm4OcrPackManager.setMirrorBase(context, null)
        image.delete()
    }

    @Test
    fun downloadVerifyOfflineRecognizeDeleteAndReinstall() = runBlocking {
        val contents = fakePackContents()
        val fakeSpec = fakeManifest(contents)
        val firstServer = startServer(contents)
        Rm4OcrPackManager.setMirrorBase(context, firstServer.baseUrl)

        val progress = mutableListOf<Rm4OcrDownloadProgress>()
        val installed = Rm4OcrPackManager.installManifest(context, fakeSpec) { progress += it }
        assertTrue(installed.exceptionOrNull()?.message, installed.isSuccess)
        assertTrue(progress.isNotEmpty())
        assertEquals(fakeSpec.sumOf { it.size }, progress.last().bytesDownloaded)
        assertTrue(Rm4OcrPackManager.isInstalled(context))
        assertTrue(Rm4OcrPackManager.verifyManifest(context, fakeSpec))

        // 内容被篡改（大小相同但字节不同）时深度校验必须失败。
        val tampered = Rm4OcrPackManager.packFile(context, "worker.min.js")!!
        val bytes = tampered.readBytes()
        bytes[0] = (bytes[0].toInt() xor 0x5A).toByte()
        tampered.writeBytes(bytes)
        assertFalse(Rm4OcrPackManager.verifyManifest(context, fakeSpec))

        // 损坏后重新安装同版本资源包可恢复完整校验。
        val repaired = Rm4OcrPackManager.installManifest(context, fakeSpec)
        assertTrue(repaired.exceptionOrNull()?.message, repaired.isSuccess)
        assertTrue(Rm4OcrPackManager.verifyManifest(context, fakeSpec))

        // 断网：关闭镜像服务器后仍必须能通过本地拦截完成识别与 bbox 解析。
        firstServer.stop()
        val offline = Rm4LocalOcrEngine.recognize(context, image).getOrThrow()
        assertEquals("离线识别测试 RM4", offline.text)
        assertEquals(88, offline.confidence)
        assertEquals(320, offline.imageWidth)
        assertEquals(180, offline.imageHeight)
        assertEquals(2, offline.lines.size)
        assertEquals("离线识别测试", offline.lines[0].text)
        assertEquals(10, offline.lines[0].left)
        assertEquals(20, offline.lines[0].top)
        assertEquals(200, offline.lines[0].right)
        assertEquals(60, offline.lines[0].bottom)
        assertEquals(320, offline.lines[1].right)
        assertEquals(180, offline.lines[1].bottom)

        // 删除后标记、文件与识别入口全部失效。
        assertTrue(Rm4OcrPackManager.delete(context))
        assertFalse(Rm4OcrPackManager.isInstalled(context))
        assertFalse(Rm4OcrPackManager.verifyManifest(context, fakeSpec))
        assertTrue(Rm4LocalOcrEngine.recognize(context, image).isFailure)

        // 重新从镜像下载安装，再次断网识别成功。
        val secondServer = startServer(contents)
        Rm4OcrPackManager.setMirrorBase(context, secondServer.baseUrl)
        val reinstalled = Rm4OcrPackManager.installManifest(context, fakeSpec)
        assertTrue(reinstalled.exceptionOrNull()?.message, reinstalled.isSuccess)
        assertTrue(Rm4OcrPackManager.verifyManifest(context, fakeSpec))
        secondServer.stop()
        val again = Rm4LocalOcrEngine.recognize(context, image).getOrThrow()
        assertEquals("离线识别测试 RM4", again.text)
        assertEquals(2, again.lines.size)
    }

    @Test
    fun failedUpdateKeepsPreviousPackAndDeleteRemovesOldVersionResidue() = runBlocking {
        val contents = fakePackContents()
        val goodSpec = fakeManifest(contents)
        val server = startServer(contents)
        Rm4OcrPackManager.setMirrorBase(context, server.baseUrl)
        val installed = Rm4OcrPackManager.installManifest(context, goodSpec)
        assertTrue(installed.exceptionOrNull()?.message, installed.isSuccess)
        assertTrue(Rm4OcrPackManager.verifyManifest(context, goodSpec))

        // 新版本清单校验和错误：下载后校验失败必须回滚/保留原包，不得破坏已安装内容。
        val badSpec = goodSpec.mapIndexed { index, spec ->
            if (index == 0) spec.copy(sha256 = "0".repeat(64)) else spec
        }
        val failed = Rm4OcrPackManager.installManifest(context, badSpec)
        assertTrue("bad checksum update must fail", failed.isFailure)
        assertTrue(Rm4OcrPackManager.isInstalled(context))
        assertTrue(Rm4OcrPackManager.verifyManifest(context, goodSpec))

        // 旧版本/降级残留目录与临时目录在删除时一并清理。
        val residue = File(context.filesDir, "rm4_ocr_pack/legacy-3.x/old.bin")
        residue.parentFile?.mkdirs()
        residue.writeBytes(byteArrayOf(1, 2, 3))
        val staging = File(context.cacheDir, "rm4_ocr_pack/staging/partial.bin")
        staging.parentFile?.mkdirs()
        staging.writeBytes(byteArrayOf(4, 5, 6))
        assertTrue(Rm4OcrPackManager.delete(context))
        assertFalse(File(context.filesDir, "rm4_ocr_pack").exists())
        assertFalse(File(context.cacheDir, "rm4_ocr_pack").exists())

        // 删除后重新安装恢复正常。
        val reinstalled = Rm4OcrPackManager.installManifest(context, goodSpec)
        assertTrue(reinstalled.exceptionOrNull()?.message, reinstalled.isSuccess)
        assertTrue(Rm4OcrPackManager.verifyManifest(context, goodSpec))
    }

    @Test
    fun cancellingDownloadCleansStagingAndAllowsRetry() = runBlocking {
        val contents = fakePackContents()
        val spec = fakeManifest(contents)
        val slow = startServer(contents, slowPath = "tesseract.min.js", chunkDelayMs = 40)
        Rm4OcrPackManager.setMirrorBase(context, slow.baseUrl)
        val job = launch(Dispatchers.IO) {
            Rm4OcrPackManager.installManifest(context, spec)
        }
        val staging = File(context.cacheDir, "rm4_ocr_pack/staging")
        val partial = File(staging, "tesseract.min.js.part")
        var waited = 0
        while (job.isActive && !partial.exists() && waited < 10_000) {
            delay(20)
            waited += 20
        }
        assertTrue("download did not start", partial.exists() || !job.isActive)
        job.cancel()
        job.join()
        assertFalse("cancelled install must clean staging", staging.exists())
        assertFalse("cancelled install must not be marked installed", Rm4OcrPackManager.isInstalled(context))

        val fast = startServer(contents)
        Rm4OcrPackManager.setMirrorBase(context, fast.baseUrl)
        val retried = Rm4OcrPackManager.installManifest(context, spec)
        assertTrue(retried.exceptionOrNull()?.message, retried.isSuccess)
        assertTrue(Rm4OcrPackManager.verifyManifest(context, spec))
        slow.stop()
    }

    @Test
    fun loopbackResourceServerServesOnlyWhitelistedAssetsWithMimeAndStops() = runBlocking {
        val contents = fakePackContents()
        val spec = fakeManifest(contents)
        val server = startServer(contents)
        Rm4OcrPackManager.setMirrorBase(context, server.baseUrl)
        val installed = Rm4OcrPackManager.installManifest(context, spec)
        assertTrue(installed.exceptionOrNull()?.message, installed.isSuccess)
        server.stop()

        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        val loopback = Rm4OcrLoopbackServer(context) { relative -> requests += relative }
        try {
            assertTrue(loopback.origin.startsWith("http://127.0.0.1:"))
            assertFalse(loopback.origin.contains("appassets.androidplatform.net"))
            loopback.start("<html><body>loopback-ok</body></html>")

            val html = httpGet("${loopback.origin}index.html")
            assertEquals(200, html.status)
            assertTrue(html.contentType.startsWith("text/html"))
            assertEquals("<html><body>loopback-ok</body></html>", html.body.toString(Charsets.UTF_8))

            val script = httpGet("${loopback.origin}pack/tesseract.min.js")
            assertEquals(200, script.status)
            assertEquals("application/javascript", script.contentType.substringBefore(';'))
            assertArrayEquals(contents.getValue("tesseract.min.js"), script.body)

            val model = httpGet("${loopback.origin}pack/tessdata/chi_sim.traineddata.gz")
            assertEquals(200, model.status)
            assertEquals("application/octet-stream", model.contentType.substringBefore(';'))
            assertArrayEquals(contents.getValue("tessdata/chi_sim.traineddata.gz"), model.body)

            val missing = httpGet("${loopback.origin}pack/not-in-whitelist.bin")
            assertEquals(404, missing.status)
            val port = URL(loopback.origin).port
            val wrongPrefix = httpGet("http://127.0.0.1:$port/index.html")
            assertEquals(404, wrongPrefix.status)
            assertTrue(requests.toString(), requests.contains("index.html"))
            assertTrue(requests.toString(), requests.contains("tesseract.min.js"))
            assertTrue(requests.any { it.startsWith("miss:") })
        } finally {
            loopback.close()
        }
        val afterClose = runCatching { httpGet("${loopback.origin}index.html") }
        assertTrue("loopback OCR server must stop after recognition", afterClose.isFailure)
    }

    /**
     * 真实生产资源包在 Android WebView 中执行断网 WASM 识别。
     * CI 用 scripts/ci/fetch-real-ocr-pack.sh 下载真实四文件后打包进 androidTest assets；
     * 测试运行在目标应用进程内，将资产复制到应用私有目录并校验 SHA-256 后走真实下载/断网识别流程。
     * 资产缺失直接失败（不再 assumeTrue 跳过）。
     */
    @Test
    fun realProductionPackRecognizesOfflineWhenStaged() = runBlocking {
        val fixtureDir = File(context.filesDir, "rm4-real-ocr")
        stageRealFixtureFromTestAssets(fixtureDir)
        val staged = Rm4OcrPackSpec.files.all { spec ->
            val file = File(fixtureDir, spec.path)
            file.isFile && file.length() == spec.size && sha256(file) == spec.sha256
        }
        assertTrue(
            "real OCR pack fixture must be packaged in androidTest assets and staged with matching SHA-256; skipping is not acceptance",
            staged,
        )
        val realImage = File(context.cacheDir, "rm4-ocr-real-e2e.jpg")
        createRealSampleImage(realImage)
        val contents = Rm4OcrPackSpec.files.associate { spec -> spec.path to File(fixtureDir, spec.path).readBytes() }
        val server = startServer(contents)
        Rm4OcrPackManager.setMirrorBase(context, server.baseUrl)
        try {
            val installed = Rm4OcrPackManager.install(context)
            assertTrue(installed.exceptionOrNull()?.message, installed.isSuccess)
            assertTrue(Rm4OcrPackManager.isInstalled(context))
            assertTrue(Rm4OcrPackManager.verifyInstalled(context))
            // 关闭本地镜像服务器后再识别，证明页面不使用网络。
            server.stop()
            val result = Rm4LocalOcrEngine.recognize(context, realImage).getOrElse {
                error("real WASM OCR failed: ${it.message}")
            }
            val compact = result.text.replace(Regex("\\s+"), "")
            assertTrue("real OCR text=${result.text}", compact.contains("2026") || compact.contains("测试") || compact.contains("离线"))
            assertTrue("real OCR confidence=${result.confidence}", result.confidence > 0)
            assertTrue("real OCR lines=${result.lines.size}", result.lines.isNotEmpty())
            assertEquals(900, result.imageWidth)
            assertEquals(240, result.imageHeight)
            assertTrue(result.lines.all { it.left >= 0 && it.top >= 0 && it.right <= 900 && it.bottom <= 240 })
        } finally {
            server.stop()
            Rm4OcrPackManager.delete(context)
            Rm4OcrPackManager.setMirrorBase(context, null)
            realImage.delete()
        }
    }


    private fun fixtureAssetName(relativePath: String): String =
        if (relativePath.endsWith("chi_sim.traineddata.gz")) "chi_sim.traineddata.bin" else relativePath

    private fun stageRealFixtureFromTestAssets(fixtureDir: File) {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        fixtureDir.mkdirs()
        Rm4OcrPackSpec.files.forEach { spec ->
            val target = File(fixtureDir, spec.path)
            target.parentFile?.mkdirs()
            val assetName = fixtureAssetName(spec.path)
            try {
                assets.open("rm4-real-ocr-assets/$assetName").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            } catch (t: Throwable) {
                throw AssertionError("real OCR pack fixture asset missing: rm4-real-ocr-assets/$assetName", t)
            }
        }
    }

    private fun createRealSampleImage(file: File) {
        val bitmap = Bitmap.createBitmap(900, 240, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        Paint().apply {
            color = Color.BLACK
            textSize = 64f
            isAntiAlias = true
        }.also { canvas.drawText("离线识别测试 2026", 40f, 145f, it) }
        FileOutputStream(file).use { output -> bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output) }
        bitmap.recycle()
    }

    private fun startServer(
        contents: Map<String, ByteArray>,
        slowPath: String? = null,
        chunkDelayMs: Long = 0,
    ): LocalPackServer {
        val server = LocalPackServer(contents, slowPath, chunkDelayMs)
        server.start()
        servers += server
        return server
    }

    private fun fakePackContents(): Map<String, ByteArray> {
        val js = """
            window.Tesseract = {
              createWorker: async function() {
                return {
                  recognize: async function() {
                    return {
                      data: {
                        text: '离线识别测试 RM4',
                        confidence: 87.6,
                        lines: [
                          { text: '离线识别测试', confidence: 88, bbox: { x0: 10, y0: 20, x1: 200, y1: 60 } },
                          { text: 'RM4', confidence: 81, bbox: { x0: 220, y0: 20, x1: 999, y1: 999 } }
                        ]
                      }
                    };
                  },
                  terminate: async function() {}
                };
              }
            };
        """.trimIndent().toByteArray()
        return Rm4OcrPackSpec.files.associate { spec ->
            val size = spec.size.toInt()
            val bytes = if (spec.path == "tesseract.min.js") {
                require(js.size + 4 <= size) { "fake script larger than manifest slot" }
                val pad = size - js.size - 4
                js + "/*".toByteArray() + ByteArray(pad) { 'x'.code.toByte() } + "*/".toByteArray()
            } else {
                ByteArray(size) { index -> ((index * 31 + 7) and 0x7F).toByte().let { if (it == 0.toByte()) 1.toByte() else it } }
            }
            spec.path to bytes
        }
    }

    private fun fakeManifest(contents: Map<String, ByteArray>): List<Rm4OcrPackFile> =
        Rm4OcrPackSpec.files.map { spec ->
            val bytes = contents.getValue(spec.path)
            spec.copy(
                urls = emptyList(),
                sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
                size = bytes.size.toLong(),
            )
        }

    private data class HttpGetResult(
        val status: Int,
        val contentType: String,
        val body: ByteArray,
    )

    private fun httpGet(url: String): HttpGetResult {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 4_000
        connection.readTimeout = 4_000
        connection.requestMethod = "GET"
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { it.readBytes() } ?: ByteArray(0)
            HttpGetResult(status, connection.contentType.orEmpty(), body)
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private class LocalPackServer(
        private val contents: Map<String, ByteArray>,
        private val slowPath: String? = null,
        private val chunkDelayMs: Long = 0,
    ) {
        private lateinit var socket: ServerSocket
        private var worker: Thread? = null
        val baseUrl: String get() = "http://127.0.0.1:${socket.localPort}/mirror"

        fun start() {
            socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
            worker = thread(isDaemon = true, name = "rm4-ocr-pack-http") {
                while (!socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: SocketException) {
                        break
                    }
                    runCatching {
                        client.use { connection ->
                            val input = connection.getInputStream()
                            val requestLine = buildString {
                                while (true) {
                                    val c = input.read()
                                    if (c < 0 || c == '\n'.code) break
                                    if (c != '\r'.code) append(c.toChar())
                                }
                            }
                            // 排空请求头再响应，避免未读字节导致 close 时发送 TCP RST，客户端偶发 Connection reset。
                            while (true) {
                                var lineLength = 0
                                while (true) {
                                    val c = input.read()
                                    if (c < 0 || c == '\n'.code) break
                                    if (c != '\r'.code) lineLength++
                                }
                                if (lineLength == 0) break
                            }
                            val requestPath = requestLine.split(' ').getOrNull(1)?.substringBefore('?')?.removePrefix("/mirror/${Rm4OcrPackSpec.VERSION}/")
                            val payload = requestPath?.let(contents::get)
                            val output = connection.getOutputStream()
                            if (payload == null) {
                                val body = "not found".toByteArray()
                                output.write(
                                    ("HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()
                                )
                                output.write(body)
                            } else {
                                output.write(
                                    ("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n").toByteArray()
                                )
                                if (requestPath == slowPath && chunkDelayMs > 0) {
                                    var offset = 0
                                    while (offset < payload.size) {
                                        val count = minOf(4096, payload.size - offset)
                                        output.write(payload, offset, count)
                                        output.flush()
                                        offset += count
                                        Thread.sleep(chunkDelayMs)
                                    }
                                } else {
                                    output.write(payload)
                                }
                            }
                            output.flush()
                            runCatching { connection.shutdownOutput() }
                        }
                    }
                }
            }
        }

        fun stop() {
            runCatching { socket.close() }
            worker?.join(1500)
        }
    }
}
