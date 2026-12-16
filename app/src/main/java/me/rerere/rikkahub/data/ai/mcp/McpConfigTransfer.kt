package me.rerere.rikkahub.data.ai.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URI

/** Sanitized MCP configuration export/import and connection diagnostics; never exports tokens or secrets. */
object McpConfigTransfer {
    private val sensitiveHeader = Regex("(?i)(authorization|cookie|token|secret|key|credential|signature)")
    private val headerName = Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")

    fun isSensitiveHeader(name: String): Boolean = sensitiveHeader.containsMatchIn(name)

    fun exportSanitized(configs: List<McpServerConfig>): String {
        val used = HashSet<String>()
        val servers = buildJsonObject {
            for (config in configs) {
                val base = config.commonOptions.name.trim().ifBlank { "mcp-${config.id}" }
                var name = base
                var suffix = 2
                while (!used.add(name)) name = "$base-${suffix++}"
                val type = when (config) {
                    is McpServerConfig.SseTransportServer -> "sse"
                    is McpServerConfig.StreamableHTTPServer -> "streamable_http"
                }
                put(name, buildJsonObject {
                    put("type", type)
                    put("url", config.serverUrl)
                    val safeHeaders = config.commonOptions.headers.filterNot { isSensitiveHeader(it.first) }
                    if (safeHeaders.isNotEmpty()) {
                        put("headers", buildJsonObject {
                            safeHeaders.forEach { (key, value) -> put(key, value) }
                        })
                    }
                    put("enabled", config.commonOptions.enable)
                })
            }
        }
        return buildJsonObject { put("mcpServers", servers) }.toString()
    }

    /** Parses standard `mcpServers` JSON. Invalid entries are skipped; no credential fields are trusted. */
    fun parse(json: String): List<McpServerConfig> {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyList()
        val servers = root["mcpServers"]?.jsonObject ?: return emptyList()
        return servers.entries.mapNotNull { (entryName, element) ->
            val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
            val name = entryName.trim().take(80).ifBlank { return@mapNotNull null }
            val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!isSafeRemoteUrl(url)) return@mapNotNull null
            val headers = obj["headers"]?.let { h ->
                runCatching { h.jsonObject }.getOrNull()?.entries?.mapNotNull { (key, value) ->
                    val cleanKey = key.trim()
                    val cleanValue = value.jsonPrimitive.contentOrNull.orEmpty()
                    if (!headerName.matches(cleanKey) || cleanKey.length > 128 ||
                        cleanValue.length > 4096 || cleanValue.contains('\r') || cleanValue.contains('\n')
                    ) null else cleanKey to cleanValue
                }.orEmpty()
            }.orEmpty().take(32)
            val enabled = obj["enabled"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: true
            val options = McpCommonOptions(name = name, enable = enabled, headers = headers)
            when (obj["type"]?.jsonPrimitive?.contentOrNull?.lowercase()) {
                "sse" -> McpServerConfig.SseTransportServer(commonOptions = options, url = url)
                else -> McpServerConfig.StreamableHTTPServer(commonOptions = options, url = url)
            }
        }
    }

    private fun isSafeRemoteUrl(url: String): Boolean {
        if (url.length > 2048 || url.any { it.isWhitespace() || it.code < 0x20 }) return false
        return runCatching {
            val uri = URI(url)
            (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
                !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    /** Per-server diagnostics without header values, tokens, query strings or URL userinfo. */
    fun diagnose(config: McpServerConfig): String = buildJsonObject {
        val urlInfo = runCatching { URI(config.serverUrl) }.getOrNull()
        put("id", config.id.toString())
        put("name", config.commonOptions.name)
        put("transport", when (config) {
            is McpServerConfig.SseTransportServer -> "sse"
            is McpServerConfig.StreamableHTTPServer -> "streamable_http"
        })
        put("enabled", config.commonOptions.enable)
        put("scheme", urlInfo?.scheme.orEmpty())
        put("host", urlInfo?.host.orEmpty())
        put("port", urlInfo?.port ?: -1)
        put("configIssue", config.configIssue()?.name ?: "NONE")
        put("missingCredential", config.missingCredential)
        put("presetAuthMode", config.commonOptions.presetAuth?.mode ?: McpPresetAuth.MODE_NONE)
        put("oauthEnabled", config.commonOptions.oauth?.enabled == true)
        put("oauthAuthorized", config.commonOptions.oauth?.isAuthorized == true)
        put("headerNames", buildJsonArray {
            config.commonOptions.headers.forEach { (key, _) -> add(kotlinx.serialization.json.JsonPrimitive(key)) }
        })
        put("toolCount", config.commonOptions.tools.size)
        put("enabledToolCount", config.commonOptions.tools.count { it.enable })
    }.toString()

    fun diagnostics(configs: List<McpServerConfig>): String = buildJsonArray {
        configs.forEach { add(Json.parseToJsonElement(diagnose(it))) }
    }.toString()
}
