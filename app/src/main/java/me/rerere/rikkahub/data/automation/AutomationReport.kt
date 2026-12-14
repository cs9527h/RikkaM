package me.rerere.rikkahub.data.automation

import kotlinx.serialization.Serializable
import java.net.URI

/**
 * 定时检索/摘要的报告要求：模板、来源白名单、是否必须给出来源。
 * 白名单为空表示沿用助手已启用的搜索源，不额外收紧。
 */
@Serializable
data class AutomationReportConfig(
    val summaryTemplate: String = "",
    val allowedHosts: List<String> = emptyList(),
    val requireCitations: Boolean = false,
) {
    val isDefault: Boolean
        get() = summaryTemplate.isBlank() && allowedHosts.isEmpty() && !requireCitations
}

object AutomationReportPolicy {
    // 只吃 ASCII URL 字符：遇到中文标点（。，）】）自然截断，不会把后文并进链接。
    private val URL = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""", RegexOption.IGNORE_CASE)

    /** 用户可能粘贴完整 URL，这里只留主机名，避免把协议和路径写进白名单。 */
    fun normalizeHosts(raw: String): List<String> = raw.split(',', '，', ' ', '\n')
        .mapNotNull { part ->
            val text = part.trim()
            if (text.isEmpty()) return@mapNotNull null
            val host = runCatching { URI(if ("://" in text) text else "https://$text").host }.getOrNull()
                ?: text.substringBefore('/')
            host.lowercase().removePrefix("www.").takeIf { it.isNotBlank() && '.' in it }
        }
        .distinct()

    fun hostsIn(text: String): List<String> = URL.findAll(text)
        .map { it.value.trimEnd('。', '，', ',', '.', ';', '：', ':') }
        .mapNotNull { link -> runCatching { URI(link).host }.getOrNull() }
        .map { it.lowercase().removePrefix("www.") }
        .distinct()
        .toList()

    fun composePrompt(base: String, config: AutomationReportConfig): String {
        if (config.isDefault) return base
        val rules = buildString {
            append("\n\n[自动化报告要求]\n")
            append("只使用能核验的真实来源；需要外部信息时使用已启用的搜索/工具，不要编造来源。\n")
            if (config.allowedHosts.isNotEmpty()) {
                append("来源白名单：${config.allowedHosts.joinToString(", ")}\n")
            }
            if (config.requireCitations) {
                append("回答必须给出至少一个 http/https 来源链接。\n")
            }
            if (config.summaryTemplate.isNotBlank()) {
                append("按以下模板输出：\n")
                append(config.summaryTemplate.trim())
            }
        }
        return base.trimEnd() + rules
    }

    /** 返回 null 表示合规，否则返回可直接展示给用户的失败原因。 */
    fun verify(reply: String?, config: AutomationReportConfig): String? {
        if (!config.requireCitations) return null
        val text = reply?.trim().orEmpty()
        if (text.isEmpty()) return "没有返回内容，无法核验来源"
        val hosts = hostsIn(text)
        if (hosts.isEmpty()) return "回答未给出可核验的来源链接"
        if (config.allowedHosts.isEmpty()) return null
        val allowed = config.allowedHosts.map { it.lowercase().removePrefix("www.") }
        val blocked = hosts.filterNot { host -> allowed.any { host == it || host.endsWith(".$it") } }
        return if (blocked.isEmpty()) null else "来源不在白名单：${blocked.joinToString(", ")}"
    }
}
