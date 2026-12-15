package me.rerere.rikkahub.ui.pages.browser

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.CookieManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 用户在选择器里挑中的文件；名字、类型、大小都来自 ContentResolver，可能是 -1（未知）。 */
data class BrowserPickedFile(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
)

fun queryPickedFile(context: Context, uri: Uri): BrowserPickedFile {
    val resolver = context.contentResolver
    var name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    var size = -1L
    runCatching {
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let { name = it }
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
    }
    val mimeType = resolver.getType(uri) ?: "application/octet-stream"
    return BrowserPickedFile(name = name, mimeType = mimeType, sizeBytes = size)
}

/**
 * 多选上传的 URI 授权：ACTION_OPEN_DOCUMENT（OpenMultipleDocuments）会给可持久化授权，
 * ACTION_GET_CONTENT 这类来源不给。拿不到就降级为「本次会话有效」，不阻塞上传。
 */
fun persistUploadPermission(context: Context, uris: List<Uri>): Int {
    var persisted = 0
    uris.forEach { uri ->
        val granted = runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
        if (granted) persisted++
    }
    return persisted
}

/** 浏览器成果的唯一落盘目录；和聊天附件分开，网页下载不写进用户资料目录。 */
class BrowserFileStore(rootDir: File) {
    private val root = rootDir

    fun directory(): File = root.apply { if (!exists()) mkdirs() }

    fun listFiles(): List<File> = directory()
        .listFiles()
        ?.filter { it.isFile }
        ?.sortedByDescending { it.lastModified() }
        .orEmpty()

    fun takenNames(): Set<String> = listFiles().mapTo(HashSet()) { it.name }

    fun uniqueTarget(desiredName: String): File = File(directory(), BrowserFilePolicy.uniqueFileName(desiredName, takenNames()))

    /**
     * 原子地占住一个名字：并发下载同名文件时，`createNewFile` 只有一个能成功，
     * 失败的一方重新按当前目录内容算名字，不会互相覆盖。
     */
    fun reserveTarget(desiredName: String): File {
        directory()
        var candidate = BrowserFilePolicy.uniqueFileName(desiredName, takenNames())
        repeat(64) {
            val file = File(directory(), candidate)
            if (runCatching { file.createNewFile() }.getOrDefault(false)) return file
            candidate = BrowserFilePolicy.uniqueFileName(desiredName, takenNames())
        }
        val fallback = File(directory(), BrowserFilePolicy.uniqueFileName("${System.currentTimeMillis()}-$desiredName", takenNames()))
        runCatching { fallback.createNewFile() }
        return fallback
    }

    /** 启动时清理进程被杀留下的 `.part`；只删超过 [maxAgeMillis] 的，避免误删正在写的。 */
    fun cleanupOrphans(now: Long = System.currentTimeMillis(), maxAgeMillis: Long = DEFAULT_ORPHAN_AGE_MS): Int {
        val cutoff = now - maxAgeMillis
        return listFiles().count { file ->
            file.name.endsWith(".part") && file.lastModified() < cutoff && runCatching { file.delete() }.getOrDefault(false)
        }
    }

    /** 只解析本目录内的文件；带 `../` 或绝对路径的名字一律不认。 */
    fun resolveExisting(fileName: String): File? {
        val base = runCatching { directory().canonicalFile }.getOrNull() ?: return null
        val target = runCatching { File(base, fileName).canonicalFile }.getOrNull() ?: return null
        if (!target.path.startsWith(base.path + File.separator)) return null
        return target.takeIf { it.isFile }
    }

    fun delete(fileName: String): Boolean {
        val target = resolveExisting(fileName) ?: return false
        return target.delete()
    }

    companion object {
        const val DEFAULT_ORPHAN_AGE_MS = 6L * 60 * 60 * 1000
    }
}

sealed interface BrowserDownloadOutcome {
    data class Saved(
        val file: File,
        val bytes: Long,
        val mimeType: String,
        val quarantined: Boolean = false,
        val note: String = "",
    ) : BrowserDownloadOutcome

    data class Failed(val message: String) : BrowserDownloadOutcome

    data object Cancelled : BrowserDownloadOutcome
}

/**
 * 下载执行器：先占名字、再写 `.part`、成功后改名成正式成果；任何失败/取消都会删掉临时文件。
 *
 * 体积上限兜三次底：声明长度、流式累计、以及调用方的 [BrowserFilePolicy.MAX_DOWNLOAD_BYTES]；
 * 落盘前读前 512 字节做内容嗅探，声明 image 实际是 html/可执行文件的会被拦下或改存纯文本。
 */
class BrowserFileRepository(context: Context) {
    private val appContext = context.applicationContext
    private val store = BrowserFileStore(File(appContext.filesDir, DOWNLOAD_DIR))
    // 台账放在下载目录之外：否则 index.json 会被当成一个「成果文件」参与重名与删除
    private val indexFile = File(appContext.filesDir, "${DOWNLOAD_DIR}_index.json")
    val ledger = BrowserDownloadLedger()

    fun loadLedger(): BrowserDownloadLedger {
        val raw = runCatching { indexFile.takeIf { it.isFile }?.readText() }.getOrNull()
        ledger.load(raw)
        return ledger
    }

    fun persistLedger() {
        runCatching {
            store.directory()
            indexFile.writeText(ledger.toJson())
        }
    }

    fun deleteSaved(record: BrowserDownloadRecord): Boolean = store.delete(record.fileName)

    /** 只解析下载目录内的成果文件；台账里的名字来自网页，必须再挡一次目录穿越。 */
    fun savedFile(fileName: String): File? = store.resolveExisting(fileName)

    /** 启动时清理孤儿 `.part`，顺手返回删掉的个数（界面上不打扰用户）。 */
    fun cleanupOrphanPartials(): Int = store.cleanupOrphans()

    /**
     * 下载执行器。能力边界（与 `docs/audit/2026-12-15-browser-file-and-takeover.md` 第 1 节一致）：
     *
     * - 只处理 GET 导航触发的下载。页面用 `method="post"` 提交表单触发的下载不会回调
     *   `DownloadListener`，WebView 也不给出响应体，所以**不支持 POST 表单下载**；
     * - 不做断点续传（没有 Range 请求与 `.part` 元数据），失败就是整份丢弃重下；
     * - 这两点都不在 RM3-076「成果可保存、打开与分享，权限与失败可解释」的原文要求内，
     *   不要为了「看起来完整」把范围扩到改写网页语义。
     */
    suspend fun download(
        url: String,
        desiredName: String,
        declaredMime: String,
        maxBytes: Long = BrowserFilePolicy.MAX_DOWNLOAD_BYTES,
        onProgress: (Long) -> Unit = {},
    ): BrowserDownloadOutcome = withContext(Dispatchers.IO) {
        val reserved = store.reserveTarget(desiredName)
        val partial = File(reserved.parentFile, "${reserved.name}.part")
        var connection: HttpURLConnection? = null
        try {
            connection = open(url)
            val code = connection.responseCode
            if (code !in 200..299) {
                reserved.delete()
                return@withContext BrowserDownloadOutcome.Failed("服务器返回 HTTP $code")
            }
            val declaredLength = connection.contentLengthLong
            if (declaredLength > maxBytes) {
                reserved.delete()
                return@withContext BrowserDownloadOutcome.Failed(tooLarge(maxBytes))
            }
            var copied = 0L
            var finalName = reserved.name
            var mimeType = BrowserFilePolicy.normalizeMime(declaredMime)
            var quarantined = false
            var note = ""
            connection.inputStream.use { rawInput ->
                val input = BufferedInputStream(rawInput, 64 * 1024)
                val head = ByteArray(BrowserContentSniffer.HEAD_BYTES)
                var headLength = 0
                while (headLength < head.size) {
                    val read = input.read(head, headLength, head.size - headLength)
                    if (read < 0) break
                    headLength += read
                }
                val review = BrowserContentSniffer.review(mimeType, finalName, head.copyOf(headLength))
                if (review.blocked) {
                    partial.delete()
                    reserved.delete()
                    return@withContext BrowserDownloadOutcome.Failed("内容与声明类型不符（${review.reason}）")
                }
                if (review.quarantined) {
                    quarantined = true
                    note = review.reason
                    mimeType = review.mimeType
                    val stem = finalName.substringBeforeLast('.', finalName)
                    finalName = BrowserFilePolicy.sanitizeFileName("$stem.txt", "download.txt")
                } else {
                    mimeType = review.mimeType
                    if (review.reason.isNotBlank()) note = review.reason
                }
                partial.outputStream().use { output ->
                    if (headLength > 0) output.write(head, 0, headLength)
                    copied = headLength.toLong()
                    if (copied > maxBytes) {
                        throw IOException(tooLarge(maxBytes))
                    }
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        copied += read
                        if (copied > maxBytes) throw IOException(tooLarge(maxBytes))
                        output.write(buffer, 0, read)
                        onProgress(copied)
                    }
                    output.flush()
                }
            }
            if (copied == 0L) {
                partial.delete()
                reserved.delete()
                return@withContext BrowserDownloadOutcome.Failed("服务器返回空文件")
            }
            val target = if (finalName == reserved.name) {
                reserved
            } else {
                reserved.delete()
                store.reserveTarget(finalName)
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            BrowserDownloadOutcome.Saved(
                file = target,
                bytes = copied,
                mimeType = mimeType,
                quarantined = quarantined,
                note = note,
            )
        } catch (e: CancellationException) {
            // 取消（用户点取消 / 页面销毁）必须留下干净的目录，不能残留半份文件。
            partial.delete()
            reserved.delete()
            throw e
        } catch (e: IOException) {
            partial.delete()
            reserved.delete()
            BrowserDownloadOutcome.Failed(e.message ?: "网络读写失败")
        } catch (e: RuntimeException) {
            partial.delete()
            reserved.delete()
            BrowserDownloadOutcome.Failed(e.message ?: "下载失败")
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * 跟随重定向时按 [BrowserRedirectPolicy] 判断：拒绝非 http(s)、拒绝 HTTPS→HTTP 降级、
     * 跨域之后不再携带 Cookie（Authorization 本来就不加，将来加了也必须走同一条规则）。
     */
    private fun open(url: String): HttpURLConnection {
        var current = url
        var dropCredentials = false
        var hops = 0
        while (true) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
                if (!dropCredentials) {
                    CookieManager.getInstance().getCookie(current)?.takeIf { it.isNotBlank() }?.let { cookie ->
                        setRequestProperty("Cookie", cookie)
                    }
                }
            }
            val code = connection.responseCode
            if (code !in 300..399) return connection
            val location = connection.getHeaderField("Location")
            connection.disconnect()
            if (location.isNullOrBlank()) throw IOException("重定向缺少目标地址")
            hops++
            if (hops > BrowserRedirectPolicy.MAX_HOPS) throw IOException("重定向次数超过 ${BrowserRedirectPolicy.MAX_HOPS}")
            when (val decision = BrowserRedirectPolicy.next(current, location)) {
                is BrowserRedirectDecision.Reject -> throw IOException("重定向被拒绝：${decision.reason}")
                is BrowserRedirectDecision.Follow -> {
                    if (decision.dropCredentials) dropCredentials = true
                    current = decision.url
                }
            }
        }
    }

    private fun tooLarge(maxBytes: Long): String = "文件超过 ${maxBytes / (1024 * 1024)} MB 下载上限"

    companion object {
        const val DOWNLOAD_DIR = "browser_downloads"
        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 30_000
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Rikkahub-M Browser"
    }
}

/** 轨迹文件的分享入口：走已有的 FileProvider（file_paths.xml 已覆盖 filesDir）。 */
fun createTraceShareIntent(context: Context, file: File, runId: String): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "浏览器执行轨迹 $runId")
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}