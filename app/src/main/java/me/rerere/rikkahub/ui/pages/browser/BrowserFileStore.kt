package me.rerere.rikkahub.ui.pages.browser

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.CookieManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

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
}

sealed interface BrowserDownloadOutcome {
    data class Saved(val file: File, val bytes: Long) : BrowserDownloadOutcome
    data class Failed(val message: String) : BrowserDownloadOutcome
    data object Cancelled : BrowserDownloadOutcome
}

/**
 * 下载执行器：先写 `.part` 临时文件，成功后再改名成正式成果；任何失败/取消都会删掉临时文件。
 * 体积上限在这里再兜一次底，防止服务端不报 Content-Length 或谎报长度。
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

    suspend fun download(
        url: String,
        desiredName: String,
        maxBytes: Long = BrowserFilePolicy.MAX_DOWNLOAD_BYTES,
        onProgress: (Long) -> Unit = {},
    ): BrowserDownloadOutcome = withContext(Dispatchers.IO) {
        val target = store.uniqueTarget(desiredName)
        val partial = File(target.parentFile, "${target.name}.part")
        var connection: HttpURLConnection? = null
        try {
            connection = open(url)
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext BrowserDownloadOutcome.Failed("服务器返回 HTTP $code")
            }
            val declared = connection.contentLengthLong
            if (declared > maxBytes) {
                return@withContext BrowserDownloadOutcome.Failed("文件超过 ${maxBytes / (1024 * 1024)} MB 下载上限")
            }
            var copied = 0L
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        copied += read
                        if (copied > maxBytes) {
                            partial.delete()
                            return@withContext BrowserDownloadOutcome.Failed("文件超过 ${maxBytes / (1024 * 1024)} MB 下载上限")
                        }
                        output.write(buffer, 0, read)
                        onProgress(copied)
                    }
                    output.flush()
                }
            }
            if (copied == 0L) {
                partial.delete()
                return@withContext BrowserDownloadOutcome.Failed("服务器返回空文件")
            }
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            BrowserDownloadOutcome.Saved(target, copied)
        } catch (e: CancellationException) {
            partial.delete()
            throw e
        } catch (e: IOException) {
            partial.delete()
            BrowserDownloadOutcome.Failed(e.message ?: "网络读写失败")
        } catch (e: RuntimeException) {
            partial.delete()
            BrowserDownloadOutcome.Failed(e.message ?: "下载失败")
        } finally {
            connection?.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        var current = url
        repeat(4) {
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
                CookieManager.getInstance().getCookie(current)?.takeIf { it.isNotBlank() }?.let { cookie ->
                    setRequestProperty("Cookie", cookie)
                }
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) throw IOException("重定向缺少目标地址")
                current = if (location.startsWith("http", ignoreCase = true)) {
                    location
                } else {
                    URL(URL(current), location).toString()
                }
            } else {
                return connection
            }
        }
        throw IOException("重定向次数过多")
    }

    companion object {
        const val DOWNLOAD_DIR = "browser_downloads"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Rikkahub-M Browser"
    }
}