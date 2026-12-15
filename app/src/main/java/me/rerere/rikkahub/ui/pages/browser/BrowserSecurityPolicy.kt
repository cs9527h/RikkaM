package me.rerere.rikkahub.ui.pages.browser

import java.net.URI
import java.util.Locale

/**
 * 下载重定向策略（RM3-076 安全审计）：
 * - 只跟 http/https，`file:`/`content:`/`intent:` 一律拒绝；
 * - HTTPS → HTTP 的降级直接拒绝，避免一次 302 就把明文流量放进来；
 * - 跨 host/port/scheme 时丢弃 Cookie 与 Authorization，凭据不能跟着跳转跑到别家站点。
 */
sealed interface BrowserRedirectDecision {
    data class Follow(val url: String, val dropCredentials: Boolean, val reason: String) : BrowserRedirectDecision
    data class Reject(val reason: String) : BrowserRedirectDecision
}

object BrowserRedirectPolicy {
    const val MAX_HOPS = 4

    fun next(currentUrl: String, location: String): BrowserRedirectDecision {
        val raw = location.trim()
        if (raw.isEmpty()) return BrowserRedirectDecision.Reject("EMPTY_LOCATION")
        val target = runCatching { URI(currentUrl).resolve(raw) }.getOrNull()
            ?: return BrowserRedirectDecision.Reject("BAD_LOCATION")
        val scheme = target.scheme?.lowercase(Locale.ROOT) ?: return BrowserRedirectDecision.Reject("BAD_LOCATION")
        if (scheme != "http" && scheme != "https") return BrowserRedirectDecision.Reject("SCHEME_NOT_ALLOWED")
        if (target.host.isNullOrBlank()) return BrowserRedirectDecision.Reject("BAD_LOCATION")

        val current = runCatching { URI(currentUrl) }.getOrNull()
        val currentScheme = current?.scheme?.lowercase(Locale.ROOT)
        if (currentScheme == "https" && scheme == "http") {
            return BrowserRedirectDecision.Reject("INSECURE_DOWNGRADE")
        }
        val crossOrigin = current == null ||
            !current.host.equals(target.host, ignoreCase = true) ||
            effectivePort(current) != effectivePort(target)
        return BrowserRedirectDecision.Follow(
            url = target.toString(),
            dropCredentials = crossOrigin,
            reason = if (crossOrigin) "CROSS_ORIGIN" else "SAME_ORIGIN",
        )
    }

    private fun effectivePort(uri: URI): Int = when {
        uri.port != -1 -> uri.port
        uri.scheme?.lowercase(Locale.ROOT) == "https" -> 443
        uri.scheme?.lowercase(Locale.ROOT) == "http" -> 80
        else -> -1
    }
}

enum class BrowserContentKind {
    HTML,
    SCRIPT,
    EXECUTABLE,
    ARCHIVE,
    PDF,
    IMAGE,
    TEXT,
    UNKNOWN,
}

/**
 * 判定的含义：
 * - [blocked] 为 true 表示不能落盘（声明的类型和真实内容对不上，且真实内容是可执行格式）；
 * - [quarantined] 为 true 表示内容本身是网页/脚本，只能以 `text/plain` 存成文本；
 * - [reason] 是稳定错误码，写进台账与轨迹。
 */
data class BrowserContentReview(
    val mimeType: String,
    val kind: BrowserContentKind,
    val blocked: Boolean = false,
    val quarantined: Boolean = false,
    val reason: String = "",
)

/**
 * 内容嗅探：只看响应头会和浏览器一样被 MIME 伪装骗过去，所以落盘前读前 [HEAD_BYTES] 字节
 * 做一次真实格式判断。压缩包一律**只保存不展开**，应用内不存在解压路径，压缩炸弹的最大
 * 影响就是占一份磁盘（仍受 [BrowserFilePolicy.MAX_DOWNLOAD_BYTES] 限制）。
 */
object BrowserContentSniffer {
    const val HEAD_BYTES = 512
    const val ARCHIVE_NOTE = "压缩包只保存不展开"

    fun sniff(head: ByteArray): BrowserContentKind {
        if (head.isEmpty()) return BrowserContentKind.UNKNOWN
        if (head.startsWith(0x7F, 0x45, 0x4C, 0x46)) return BrowserContentKind.EXECUTABLE
        if (head.startsWith(0x4D, 0x5A)) return BrowserContentKind.EXECUTABLE
        if (head.startsWithAscii("dex\n")) return BrowserContentKind.EXECUTABLE
        if (head.startsWith(0x50, 0x4B, 0x03, 0x04)) return BrowserContentKind.ARCHIVE
        if (head.startsWithAscii("%PDF")) return BrowserContentKind.PDF
        if (head.startsWith(0x89, 0x50, 0x4E, 0x47)) return BrowserContentKind.IMAGE
        if (head.startsWith(0xFF, 0xD8, 0xFF)) return BrowserContentKind.IMAGE
        if (head.startsWithAscii("GIF8")) return BrowserContentKind.IMAGE
        if (head.startsWithAscii("RIFF")) return BrowserContentKind.IMAGE
        val text = String(head, Charsets.ISO_8859_1).trimStart('\uFEFF', ' ', '\r', '\n', '\t').lowercase(Locale.ROOT)
        if (text.startsWith("<!doctype html") || text.startsWith("<html") || text.startsWith("<head")) {
            return BrowserContentKind.HTML
        }
        if (text.startsWith("<script")) return BrowserContentKind.SCRIPT
        if (text.startsWith("<svg") || (text.startsWith("<?xml") && "<svg" in text)) return BrowserContentKind.HTML
        if (text.startsWith("{") || text.startsWith("[")) return BrowserContentKind.TEXT
        return BrowserContentKind.UNKNOWN
    }

    fun review(declaredMime: String, fileName: String, head: ByteArray): BrowserContentReview {
        val declared = BrowserFilePolicy.normalizeMime(declaredMime)
        val extension = BrowserFilePolicy.extensionOf(fileName)
        val kind = sniff(head)
        if (kind == BrowserContentKind.EXECUTABLE) {
            // 声明成图片/文本、实际是可执行文件的下载一律拦掉，不落盘。
            return BrowserContentReview(
                mimeType = "application/octet-stream",
                kind = kind,
                blocked = true,
                reason = "EXECUTABLE_CONTENT",
            )
        }
        val declaredHtml = declared in setOf("text/html", "application/xhtml+xml", "image/svg+xml")
        if (!declaredHtml && (kind == BrowserContentKind.HTML || kind == BrowserContentKind.SCRIPT)) {
            return BrowserContentReview(
                mimeType = "text/plain",
                kind = kind,
                quarantined = true,
                reason = "DECLARED_${declared.uppercase(Locale.ROOT).replace('/', '_')}_ACTUAL_${kind.name}",
            )
        }
        if (declared.startsWith("image/") && kind == BrowserContentKind.ARCHIVE) {
            return BrowserContentReview(
                mimeType = "application/octet-stream",
                kind = kind,
                quarantined = true,
                reason = "DECLARED_IMAGE_ACTUAL_ARCHIVE",
            )
        }
        if (declared.startsWith("image/") && kind == BrowserContentKind.UNKNOWN) {
            return BrowserContentReview(
                mimeType = "application/octet-stream",
                kind = kind,
                quarantined = true,
                reason = "IMAGE_CONTENT_UNRECOGNIZED",
            )
        }
        if (kind == BrowserContentKind.ARCHIVE && extension != "zip" && declared != "application/zip") {
            return BrowserContentReview(
                mimeType = declared,
                kind = kind,
                reason = "ARCHIVE_EXTENSION_MISMATCH",
            )
        }
        return BrowserContentReview(mimeType = declared, kind = kind)
    }

    private fun ByteArray.startsWith(vararg bytes: Int): Boolean {
        if (size < bytes.size) return false
        for (index in bytes.indices) {
            if (this[index].toInt() and 0xFF != bytes[index]) return false
        }
        return true
    }

    private fun ByteArray.startsWithAscii(prefix: String): Boolean {
        if (size < prefix.length) return false
        for (index in prefix.indices) {
            if (this[index].toInt() and 0xFF != prefix[index].code) return false
        }
        return true
    }
}