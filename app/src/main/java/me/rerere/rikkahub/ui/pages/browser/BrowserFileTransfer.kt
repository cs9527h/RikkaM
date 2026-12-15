package me.rerere.rikkahub.ui.pages.browser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.util.Locale

/** 文件传输方向；上传把用户文件交给网页，下载把网页成果落到本机。 */
enum class BrowserFileDirection { UPLOAD, DOWNLOAD }

/** 拒绝原因同时是稳定错误码：界面按 [message] 显示，门禁与日志按 [code] 断言。 */
enum class BrowserFileDenyReason(val code: String, val message: String) {
    NOT_WEB_PAGE("NOT_WEB_PAGE", "只允许在 http/https 页面传输文件"),
    EMPTY_FILE("EMPTY_FILE", "文件内容为空，未传输"),
    UNKNOWN_SIZE("UNKNOWN_SIZE", "拿不到文件大小，无法校验体积上限"),
    UPLOAD_TOO_LARGE("UPLOAD_TOO_LARGE", "超过 32 MB 上传上限"),
    DOWNLOAD_TOO_LARGE("DOWNLOAD_TOO_LARGE", "超过 1 GB 下载上限"),
    TYPE_NOT_ACCEPTED("TYPE_NOT_ACCEPTED", "文件类型不在当前页面允许的范围内"),
    EXECUTABLE_BLOCKED("EXECUTABLE_BLOCKED", "安装包与可执行文件不允许在浏览器内传输"),
    TOO_MANY_FILES("TOO_MANY_FILES", "一次最多上传 10 个文件"),
}

sealed interface BrowserFileDecision {
    /**
     * [fileName] 是最终落盘/展示名（已清洗、必要时改名），[quarantined] 表示网页类内容
     * 只按纯文本保存，不给 WebView 或外部浏览器直接渲染的机会。
     */
    data class Allow(
        val fileName: String,
        val mimeType: String,
        val quarantined: Boolean = false,
        val note: String = "",
    ) : BrowserFileDecision

    data class Deny(val reason: BrowserFileDenyReason) : BrowserFileDecision
}

/**
 * RM3-076 的纯策略层：显式授权（授权动作在界面层完成）、类型校验、文件名清洗与成果命名。
 * 这里不碰任何 Android API，规则全部可以在 JVM 单测里直接验证。
 */
object BrowserFilePolicy {
    const val MAX_UPLOAD_BYTES = 32L * 1024 * 1024
    const val MAX_DOWNLOAD_BYTES = 1024L * 1024 * 1024
    const val MAX_FILE_NAME_CHARS = 96
    const val MAX_UPLOAD_FILES = 10

    private val controlChars = Regex("[\\u0000-\\u001F\\u007F]")
    // 双向控制符（RLO 之类）和零宽字符能把 report.exe 显示成 report.png，必须一起剥掉。
    private val formatChars = Regex("[\\u00AD\\u061C\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u2066-\\u2069\\uFEFF]")
    private val illegalNameChars = Regex("[\\\\/:*?\"<>|]")
    private val whitespace = Regex("\\s+")
    private val extensionPattern = Regex("[a-z0-9]{1,8}")
    private val percentEscape = Regex("[0-9A-Fa-f]{2}")

    private val reservedNames = buildSet {
        add("CON"); add("PRN"); add("AUX"); add("NUL")
        for (index in 1..9) { add("COM$index"); add("LPT$index") }
    }

    /**
     * 安装包/可执行文件：网页不能把用户文件当这些东西交出去，也不能把这类东西落进下载目录。
     * 不收 `com`/`app` 这种会被普通文件名撞上的后缀，避免把 `example.com` 判成可执行文件。
     */
    private val executableExtensions = setOf(
        "apk", "aab", "dex", "so", "exe", "msi", "msix", "bat", "cmd", "sh",
        "ps1", "scr", "vbs", "jar", "dll", "pif", "cpl", "hta", "lnk",
    )

    /** 网页/脚本类内容：允许保存，但只按纯文本落盘。 */
    private val inertExtensions = setOf("html", "htm", "xhtml", "xht", "svg", "js", "mjs")
    private val inertMimes = setOf(
        "text/html",
        "application/xhtml+xml",
        "image/svg+xml",
        "application/javascript",
        "text/javascript",
        "application/x-javascript",
    )

    private val mimeExtensions = mapOf(
        "text/plain" to "txt",
        "text/csv" to "csv",
        "text/markdown" to "md",
        "application/json" to "json",
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/octet-stream" to "bin",
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "audio/mpeg" to "mp3",
        "video/mp4" to "mp4",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
    )

    fun normalizeMime(mimeType: String?): String {
        val base = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (base.contains('/') && base.length <= 128) base else "application/octet-stream"
    }

    /** 只接受纯字母数字扩展名，`x./../../datastore/a` 这类名字拿不到扩展名。 */
    fun extensionOf(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.lastIndex) return ""
        val candidate = fileName.substring(dot + 1).lowercase(Locale.ROOT)
        return candidate.takeIf { extensionPattern.matches(it) }.orEmpty()
    }

    /** 上传发起页、下载目标地址都必须是真正的 http/https，data:/blob:/file:/javascript: 一律拒绝。 */
    fun isWebUrl(raw: String?): Boolean {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return false
        val scheme = value.substringBefore(':', "").lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return false
        return value.substringAfter("://", "").isNotBlank()
    }

    /**
     * 清洗网页给出的文件名：只取最后一段（挡目录穿越）、去掉控制字符与非法字符、
     * 丢掉不成形的扩展名、避开 Windows 保留名、限制总长度。
     */
    fun sanitizeFileName(raw: String?, fallbackBase: String = "download"): String {
        val decoded = raw?.let { percentDecodeUtf8(it) }?.trim().orEmpty()
        val segment = decoded.substringAfterLast('/').substringAfterLast('\\')
        val stripped = formatChars.replace(controlChars.replace(segment, ""), "")
        val cleaned = illegalNameChars.replace(stripped, "_")
            .replace(whitespace, " ")
            .trim()
            .trimStart('.')
            .trim()
        var base = cleaned
        var ext = ""
        val dot = cleaned.lastIndexOf('.')
        if (dot > 0) {
            val candidate = cleaned.substring(dot + 1).lowercase(Locale.ROOT)
            if (extensionPattern.matches(candidate)) {
                base = cleaned.substring(0, dot)
                ext = candidate
            }
        }
        base = base.trimEnd('.', ' ').trimStart('.')
        if (base.isEmpty()) base = fallbackBase
        if (base.uppercase(Locale.ROOT) in reservedNames) base = "_$base"
        val budget = (MAX_FILE_NAME_CHARS - if (ext.isEmpty()) 0 else ext.length + 1).coerceAtLeast(8)
        base = base.take(budget).trimEnd('.', ' ')
        if (base.isEmpty()) base = fallbackBase.take(budget)
        return if (ext.isEmpty()) base else "$base.$ext"
    }

    /** RFC 5987 的 `filename*=UTF-8''…` 与普通 `filename="…"`；前者优先，中文名走这里。 */
    fun fileNameFromDisposition(header: String?): String? {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return null
        val parameters = splitParameters(value)
        parameters.firstOrNull { it.first.equals("filename*", ignoreCase = true) }?.let { (_, raw) ->
            val encoded = if (raw.contains("''")) raw.substringAfter("''") else raw
            percentDecodeUtf8(encoded).trim().takeIf { it.isNotEmpty() }?.let { return it }
        }
        parameters.firstOrNull { it.first.equals("filename", ignoreCase = true) }?.let { (_, raw) ->
            raw.trim().takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }

    /** 解析页面 `<input accept>`：`image/…`、`.pdf`、`application/json` 这类写法都要认。 */
    fun acceptTokens(accept: String?): List<String> = accept
        ?.split(',')
        ?.map { it.trim().lowercase(Locale.ROOT) }
        ?.filter { it.isNotEmpty() }
        ?.distinct()
        .orEmpty()

    fun accepts(accept: String?, fileName: String, mimeType: String): Boolean {
        val tokens = acceptTokens(accept)
        if (tokens.isEmpty() || "*/*" in tokens) return true
        val mime = normalizeMime(mimeType)
        val ext = extensionOf(fileName)
        return tokens.any { token ->
            when {
                token.startsWith("*.") -> ext.isNotEmpty() && ext == token.removePrefix("*.").trimStart('.')
                token.startsWith('.') -> ext.isNotEmpty() && ext == token.removePrefix(".")
                token.endsWith("/*") -> mime.startsWith(token.removeSuffix("*"))
                '/' in token -> token == mime
                else -> ext.isNotEmpty() && ext == token
            }
        }
    }

    /** 把 accept 转成文件选择器的 MIME 过滤；扩展名靠 [extensionToMime] 换算。 */
    fun pickerMimeTypes(accept: String?, extensionToMime: (String) -> String?): Array<String> {
        val tokens = acceptTokens(accept)
        if (tokens.isEmpty() || "*/*" in tokens) return arrayOf("*/*")
        val mimes = tokens.mapNotNull { token ->
            when {
                token.startsWith("*.") -> extensionToMime(token.removePrefix("*."))
                token.startsWith('.') -> extensionToMime(token.removePrefix("."))
                '/' in token -> token
                else -> extensionToMime(token)
            }
        }.filter { it.contains('/') }.distinct()
        return if (mimes.isEmpty()) arrayOf("*/*") else mimes.toTypedArray()
    }

    /**
     * 上传判定。调用前界面必须已经拿到用户对该次上传的显式授权，这里只负责
     * 授权之后的类型、体积与可执行文件边界。
     */
    fun decideUpload(
        pageUrl: String,
        fileName: String,
        mimeType: String,
        sizeBytes: Long,
        accept: String? = null,
    ): BrowserFileDecision {
        if (!isWebUrl(pageUrl)) return BrowserFileDecision.Deny(BrowserFileDenyReason.NOT_WEB_PAGE)
        if (sizeBytes < 0) return BrowserFileDecision.Deny(BrowserFileDenyReason.UNKNOWN_SIZE)
        if (sizeBytes == 0L) return BrowserFileDecision.Deny(BrowserFileDenyReason.EMPTY_FILE)
        if (sizeBytes > MAX_UPLOAD_BYTES) return BrowserFileDecision.Deny(BrowserFileDenyReason.UPLOAD_TOO_LARGE)
        val name = sanitizeFileName(fileName, "upload")
        val mime = normalizeMime(mimeType)
        val ext = extensionOf(name)
        if (ext in executableExtensions && !explicitlyAccepted(accept, ext, mime)) {
            return BrowserFileDecision.Deny(BrowserFileDenyReason.EXECUTABLE_BLOCKED)
        }
        if (!accepts(accept, name, mime)) return BrowserFileDecision.Deny(BrowserFileDenyReason.TYPE_NOT_ACCEPTED)
        return BrowserFileDecision.Allow(fileName = name, mimeType = mime)
    }

    /**
     * 下载判定。[fileNameHint] 来自 Content-Disposition，[contentLength] 未知时传 -1：
     * 未知长度允许开下，但下载过程会按 [MAX_DOWNLOAD_BYTES] 截断失败。
     */
    fun decideDownload(
        url: String,
        fileNameHint: String?,
        mimeType: String?,
        contentLength: Long,
    ): BrowserFileDecision {
        if (!isWebUrl(url)) return BrowserFileDecision.Deny(BrowserFileDenyReason.NOT_WEB_PAGE)
        if (contentLength > MAX_DOWNLOAD_BYTES) return BrowserFileDecision.Deny(BrowserFileDenyReason.DOWNLOAD_TOO_LARGE)
        if (contentLength == 0L) return BrowserFileDecision.Deny(BrowserFileDenyReason.EMPTY_FILE)
        val mime = normalizeMime(mimeType)
        val fallbackExt = mimeExtensions[mime] ?: extensionOf(urlFileName(url)).ifEmpty { "bin" }
        val suggestion = fileNameHint?.takeIf { it.isNotBlank() } ?: urlFileName(url)
        var name = if (suggestion.isBlank()) {
            // 没有文件名时用主机名兜底；主机名里的点不能被当成扩展名（example.com ≠ .com 可执行）。
            val host = BrowserUrlPolicy.hostOf(url).ifBlank { "download" }
            sanitizeFileName("download-$host.$fallbackExt", "download.$fallbackExt")
        } else {
            sanitizeFileName(suggestion, "download")
        }
        if (extensionOf(name).isEmpty()) name = sanitizeFileName("$name.$fallbackExt", "download.$fallbackExt")
        val ext = extensionOf(name)
        if (ext in executableExtensions) return BrowserFileDecision.Deny(BrowserFileDenyReason.EXECUTABLE_BLOCKED)
        if (ext in inertExtensions || mime in inertMimes) {
            // 网页/脚本内容落到本机后仍可能被别的应用直接打开，统一改成纯文本名与 text/plain。
            val stem = name.substringBeforeLast('.', name)
            val renamed = sanitizeFileName("$stem.txt", "download.txt")
            return BrowserFileDecision.Allow(
                fileName = renamed,
                mimeType = "text/plain",
                quarantined = true,
                note = "网页/脚本内容按纯文本保存，不会被浏览器执行",
            )
        }
        return BrowserFileDecision.Allow(fileName = name, mimeType = mime)
    }

    /** 同名文件不覆盖：`报告.pdf` → `报告 (1).pdf`。 */
    fun uniqueFileName(desired: String, taken: Set<String>): String {
        val existing = taken.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        if (desired.lowercase(Locale.ROOT) !in existing) return desired
        val dot = desired.lastIndexOf('.')
        val stem = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        for (index in 1..999) {
            val candidate = "$stem ($index)$ext"
            if (candidate.lowercase(Locale.ROOT) !in existing) return candidate
        }
        return "$stem-${System.currentTimeMillis()}$ext"
    }

    /** 百分号解码，只按 UTF-8 处理合法转义，非法序列按原样保留。 */
    fun percentDecodeUtf8(value: String): String {
        if ('%' !in value) return value
        val output = ByteArrayOutputStream(value.length)
        var index = 0
        var literalStart = 0
        while (index < value.length) {
            val hex = if (value[index] == '%' && index + 2 < value.length) {
                value.substring(index + 1, index + 3).takeIf { percentEscape.matches(it) }?.toInt(16)
            } else {
                null
            }
            if (hex == null) {
                index++
                continue
            }
            if (literalStart < index) {
                val chunk = value.substring(literalStart, index).toByteArray(Charsets.UTF_8)
                output.write(chunk, 0, chunk.size)
            }
            output.write(hex)
            index += 3
            literalStart = index
        }
        if (literalStart < value.length) {
            val chunk = value.substring(literalStart).toByteArray(Charsets.UTF_8)
            output.write(chunk, 0, chunk.size)
        }
        return String(output.toByteArray(), Charsets.UTF_8)
    }

    private fun explicitlyAccepted(accept: String?, ext: String, mime: String): Boolean {
        if (ext.isEmpty()) return false
        return acceptTokens(accept).any { token ->
            token == ext || token == ".$ext" || token == "*.$ext" || token == mime
        }
    }

    private fun urlFileName(url: String): String {
        val tail = url.substringAfter("://", url)
        val path = tail.substringAfter('/', "")
        val last = path.substringAfterLast('/').substringBefore('?').substringBefore('#')
        return percentDecodeUtf8(last).trim()
    }

    private fun splitParameters(header: String): List<Pair<String, String>> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        var escaped = false
        for (char in header) {
            when {
                escaped -> {
                    current.append(char)
                    escaped = false
                }
                char == '\\' && quoted -> escaped = true
                char == '"' -> {
                    quoted = !quoted
                    current.append(char)
                }
                char == ';' && !quoted -> {
                    parts += current.toString()
                    current.clear()
                }
                else -> current.append(char)
            }
        }
        if (current.isNotEmpty()) parts += current.toString()
        return parts.mapNotNull { part ->
            val name = part.substringBefore('=', "").trim()
            val raw = part.substringAfter('=', "").trim()
            if (name.isEmpty() || raw.isEmpty()) return@mapNotNull null
            name to unquote(raw)
        }
    }

    private fun unquote(raw: String): String {
        if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return raw.substring(1, raw.length - 1).replace("\\\"", "\"")
        }
        return raw
    }
}

/** 下载台账状态：只有 [SAVED] 才算成果。 */
object BrowserDownloadStatus {
    const val RUNNING = "RUNNING"
    const val SAVED = "SAVED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

@Serializable
data class BrowserDownloadRecord(
    val id: String,
    val fileName: String,
    val displayName: String = "",
    val url: String = "",
    val host: String = "",
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = 0,
    val savedAtMillis: Long = 0,
    val status: String = BrowserDownloadStatus.RUNNING,
    val quarantined: Boolean = false,
    val note: String = "",
)

private val ledgerJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/**
 * 下载台账：每次下载一条记录，先记 RUNNING，落盘成功改 SAVED，失败写原因。
 * 上限 [capacity] 条（新的在后），重启后由 index.json 恢复。
 */
class BrowserDownloadLedger(private val capacity: Int = 100) {
    private val json = ledgerJson
    private val records = mutableListOf<BrowserDownloadRecord>()

    @Synchronized
    fun record(entry: BrowserDownloadRecord): BrowserDownloadRecord {
        val index = records.indexOfFirst { it.id == entry.id }
        if (index >= 0) records[index] = entry else records.add(entry)
        while (records.size > capacity) records.removeAt(0)
        return entry
    }

    @Synchronized
    fun update(
        id: String,
        status: String,
        sizeBytes: Long? = null,
        note: String? = null,
    ): BrowserDownloadRecord? {
        val index = records.indexOfFirst { it.id == id }
        if (index < 0) return null
        val current = records[index]
        val next = current.copy(
            status = status,
            sizeBytes = sizeBytes ?: current.sizeBytes,
            note = note ?: current.note,
        )
        records[index] = next
        return next
    }

    @Synchronized
    fun entries(): List<BrowserDownloadRecord> = records.toList()

    @Synchronized
    fun saved(): List<BrowserDownloadRecord> = records.filter { it.status == BrowserDownloadStatus.SAVED }

    @Synchronized
    fun find(id: String): BrowserDownloadRecord? = records.firstOrNull { it.id == id }

    @Synchronized
    fun remove(id: String): Boolean = records.removeAll { it.id == id }

    @Synchronized
    fun clear() {
        records.clear()
    }

    @Synchronized
    fun toJson(): String = json.encodeToString(records.toList())

    fun load(raw: String?) {
        val restored = decode(raw, capacity)
        records.clear()
        records.addAll(restored)
    }

    companion object {
        fun fromJson(raw: String?, capacity: Int = 100): BrowserDownloadLedger =
            BrowserDownloadLedger(capacity).apply { load(raw) }

        internal fun decode(raw: String?, capacity: Int): List<BrowserDownloadRecord> {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return emptyList()
            val parsed = runCatching {
                ledgerJson.decodeFromString<List<BrowserDownloadRecord>>(text)
            }.getOrNull().orEmpty()
            return parsed.takeLast(capacity)
        }
    }
}
/** 多文件上传里的一个候选文件。 */
data class BrowserUploadCandidate(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    /** 调用方列表里的下标：判定结果要能映射回原始 URI。 */
    val index: Int = 0,
)

data class BrowserUploadDenial(
    val candidate: BrowserUploadCandidate,
    val reason: BrowserFileDenyReason,
)

/**
 * 一次多选上传的判定结果。[allowed] 才是真正交给页面的文件，
 * 被拒的逐个带原因回给用户，不做「一个不合格就整批失败」。
 */
data class BrowserUploadBatch(
    val allowed: List<BrowserUploadCandidate>,
    val denied: List<BrowserUploadDenial>,
) {
    val total: Int get() = allowed.size + denied.size
    val allDenied: Boolean get() = allowed.isEmpty() && denied.isNotEmpty()
}

/** 逐文件判定：每个文件单独授权、单独校验，越界的只拒它自己。 */
fun BrowserFilePolicy.decideUploadBatch(
    pageUrl: String,
    candidates: List<BrowserUploadCandidate>,
    accept: String? = null,
    maxFiles: Int = BrowserFilePolicy.MAX_UPLOAD_FILES,
): BrowserUploadBatch {
    val allowed = mutableListOf<BrowserUploadCandidate>()
    val denied = mutableListOf<BrowserUploadDenial>()
    candidates.take(maxFiles).forEach { candidate ->
        when (val decision = decideUpload(pageUrl, candidate.name, candidate.mimeType, candidate.sizeBytes, accept)) {
            is BrowserFileDecision.Allow -> allowed += candidate.copy(name = decision.fileName)
            is BrowserFileDecision.Deny -> denied += BrowserUploadDenial(candidate, decision.reason)
        }
    }
    // 超出上限的部分也要明确拒绝，不能让用户以为全部上传了。
    candidates.drop(maxFiles).forEach { candidate ->
        denied += BrowserUploadDenial(candidate, BrowserFileDenyReason.TOO_MANY_FILES)
    }
    return BrowserUploadBatch(allowed = allowed, denied = denied)
}

/**
 * 拿不到文件大小时（ContentResolver 返回 -1）的兜底：读前 [PROBE_LIMIT_BYTES] 字节计数，
 * 超过上限立刻中止并返回 null，不会把整个大文件读完。
 */
object BrowserUploadSizeGuard {
    const val PROBE_LIMIT_BYTES = BrowserFilePolicy.MAX_UPLOAD_BYTES

    fun probe(open: () -> java.io.InputStream?, maxBytes: Long = PROBE_LIMIT_BYTES): Long? {
        val stream = open() ?: return null
        return stream.use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            var exceeded = false
            while (!exceeded) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                exceeded = total > maxBytes
            }
            if (exceeded) null else total
        }
    }
}
