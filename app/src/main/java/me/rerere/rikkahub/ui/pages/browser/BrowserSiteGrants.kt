package me.rerere.rikkahub.ui.pages.browser

import java.util.Locale

/**
 * RM3-075 项目授权：自动化只允许在用户授权过的站点上操作。
 *
 * 规则：
 * - 授权列表为空表示「未启用限制」，保持既有行为，避免升级后静默阻断；
 * - 条目是精确主机名（`example.com`）或通配子域（`*.example.com`，不匹配根域本身）；
 * - 主机名统一小写、去掉端口和末尾点，非法条目直接丢弃。
 */
object BrowserSiteGrants {
    private const val MAX_GRANTS = 64
    private const val MAX_HOST_LENGTH = 253

    fun normalizeHost(raw: String): String? {
        val host = raw.trim().lowercase(Locale.ROOT).removeSuffix(".")
        if (host.isEmpty() || host.length > MAX_HOST_LENGTH) return null
        if (host.startsWith("*.")) {
            val suffix = host.removePrefix("*.")
            return if (isValidHostname(suffix)) host else null
        }
        return if (isValidHostname(host)) host else null
    }

    private fun isValidHostname(host: String): Boolean {
        if (host.isEmpty() || host.length > MAX_HOST_LENGTH) return false
        if (host.startsWith(".") || host.endsWith(".") || host.contains("..")) return false
        return host.split('.').all { label ->
            label.isNotEmpty() && label.length <= 63 &&
                label.all { it.isLetterOrDigit() || it == '-' } && !label.startsWith("-") && !label.endsWith("-")
        }
    }

    fun parse(raw: String): Set<String> = raw.split('\n', ',', ';')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull(::normalizeHost)
        .distinct()
        .take(MAX_GRANTS)
        .toSet()

    fun serialize(grants: Set<String>): String = grants.sorted().joinToString("\n")

    fun isAuthorized(host: String, grants: Set<String>): Boolean {
        if (grants.isEmpty()) return true
        val normalized = normalizeHost(host) ?: return false
        return grants.any { grant ->
            when {
                grant.startsWith("*.") -> normalized.endsWith(grant.removePrefix("*")).let { it && normalized != grant.removePrefix("*.") }
                else -> normalized == grant
            }
        }
    }

    /** 给界面与轨迹用的一句话说明。 */
    fun describe(host: String, grants: Set<String>): String = when {
        grants.isEmpty() -> "未启用站点授权限制"
        isAuthorized(host, grants) -> "站点 $host 已授权"
        else -> "站点 $host 未授权，自动化已拦截"
    }
}
