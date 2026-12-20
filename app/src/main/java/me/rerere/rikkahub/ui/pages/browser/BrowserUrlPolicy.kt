package me.rerere.rikkahub.ui.pages.browser

import java.net.URI

/** 浏览器地址栏只接受 http/https（以及空白页），拒绝 file/content/javascript 等本机桥。 */
object BrowserUrlPolicy {
    fun normalize(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty()) return null
        if (input == "about:blank") return input
        val candidate = if ("://" in input) input else "https://$input"
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return candidate
    }

    fun hostOf(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")

    fun originOf(url: String): String? = runCatching {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase()
        val host = uri.host
        if ((scheme == "http" || scheme == "https") && !host.isNullOrBlank()) {
            val port = if (uri.port >= 0) ":${uri.port}" else ""
            "$scheme://$host$port"
        } else {
            null
        }
    }.getOrNull()
}

/**
 * 标签会话的站点数据清理。WebView 的 CookieManager 是全进程共享的，
 * 这里只做“按当前站点失效 Cookie”，不宣称标签级隔离。
 */
data class CookiePair(val name: String, val value: String)

/** 清理前的会话快照：仅保存当前 URL 与其 Cookie 头，恢复时按同一 URL 写回。 */
data class BrowserSessionSnapshot(
    val url: String,
    val cookieHeader: String,
    val clearedAt: Long,
) {
    val cookieCount: Int get() = BrowserSessionPolicy.parseCookiePairs(cookieHeader).size
}

object BrowserSessionPolicy {
    private fun isValidCookieName(candidate: String): Boolean =
        candidate.isNotEmpty() && candidate.length <= 64 &&
            candidate.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }

    fun cookieNames(header: String): List<String> = header.split(';')
        .mapNotNull { part ->
            val name = part.substringBefore('=', "").trim()
            name.takeIf(::isValidCookieName)
        }
        .distinct()

    /** 解析 name=value 对；拒绝换行、分号与超长值，避免把任意头内容写回 CookieManager。 */
    fun parseCookiePairs(header: String): List<CookiePair> = header.split(';')
        .mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) return@mapNotNull null
            val name = part.substring(0, index).trim()
            val value = part.substring(index + 1).trim()
            if (!isValidCookieName(name) || value.isEmpty() || value.length > 4096) return@mapNotNull null
            if (value.any { it == '\r' || it == '\n' || it == ';' }) return@mapNotNull null
            CookiePair(name, value)
        }
        .distinctBy { it.name }

    /** 按站点根路径和当前目录路径失效 Cookie，覆盖 Path=/ 与子目录 Cookie。 */
    fun clearCookieHeaders(url: String, cookieHeader: String): List<String> {
        val names = cookieNames(cookieHeader)
        if (names.isEmpty()) return emptyList()
        val paths = buildList {
            add("/")
            val uri = runCatching { URI(url) }.getOrNull()
            val raw = uri?.rawPath.orEmpty().trimEnd('/')
            val segments = raw.split('/').filter { it.isNotEmpty() }
            val acc = StringBuilder()
            segments.forEach { segment ->
                acc.append('/').append(segment)
                add(acc.toString())
            }
        }.distinct()
        return names.flatMap { name ->
            paths.map { path -> "$name=; Max-Age=0; Path=$path" }
        }
    }

    /** 清理前抓取可恢复快照；无有效 Cookie 或 URL 不是网页时返回 null。 */
    fun snapshot(url: String, cookieHeader: String, nowMillis: Long): BrowserSessionSnapshot? {
        if (BrowserUrlPolicy.normalize(url) == null) return null
        if (parseCookiePairs(cookieHeader).isEmpty()) return null
        return BrowserSessionSnapshot(url, cookieHeader.trim(), nowMillis)
    }

    /** 将快照写回 CookieManager 的头列表；按站点根路径恢复，原 Cookie 路径信息浏览器不暴露。 */
    fun restoreCookieHeaders(snapshot: BrowserSessionSnapshot): List<String> =
        parseCookiePairs(snapshot.cookieHeader).map { "${it.name}=${it.value}; Path=/" }
}
