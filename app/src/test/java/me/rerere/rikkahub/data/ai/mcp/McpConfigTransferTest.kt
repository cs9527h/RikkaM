package me.rerere.rikkahub.data.ai.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class McpConfigTransferTest {
    private fun config(
        name: String = "demo",
        url: String = "https://mcp.example.com/mcp",
        headers: List<Pair<String, String>> = emptyList(),
        auth: McpPresetAuth? = null,
        enabled: Boolean = true,
    ) = McpServerConfig.StreamableHTTPServer(
        id = Uuid.parse("00000000-0000-0000-0000-000000000777"),
        commonOptions = McpCommonOptions(name = name, headers = headers, enable = enabled, presetAuth = auth),
        url = url,
    )

    @Test
    fun `export strips credential headers preset credential and query secret`() {
        val c = config(
            headers = listOf("Authorization" to "Bearer top-secret", "X-Api-Key" to "k", "X-Trace" to "trace-ok"),
            auth = McpPresetAuth(mode = McpPresetAuth.MODE_API_KEY, credential = "preset-secret"),
        )
        val exported = McpConfigTransfer.exportSanitized(listOf(c))
        assertFalse(exported.contains("top-secret"))
        assertFalse(exported.contains("preset-secret"))
        assertFalse(exported.contains("X-Api-Key"))
        assertTrue(exported.contains("X-Trace"))
        assertFalse(exported.contains("presetAuth"))
        assertTrue(exported.contains("https://mcp.example.com/mcp"))
    }

    @Test
    fun `parse skips unsafe entries and header injection while preserving valid settings`() {
        val json = """
            {"mcpServers":{
              "ok":{"type":"sse","url":"https://good.example/sse","headers":{"X-Trace":"ok","Bad":"a\nb"}},
              "bad-scheme":{"url":"file:///etc/passwd"},
              "bad-url":{"url":"not a url"},
              "bad-header":{"url":"https://x.example/m","headers":{"Bad Name":"v"}},
              "off":{"url":"http://localhost:3000/mcp","enabled":false}
            }}
        """.trimIndent()
        val parsed = McpConfigTransfer.parse(json)
        assertEquals(setOf("ok", "bad-header", "off"), parsed.map { it.commonOptions.name }.toSet())
        val ok = parsed.first { it.commonOptions.name == "ok" }
        assertTrue(ok is McpServerConfig.SseTransportServer)
        assertEquals(listOf("X-Trace" to "ok"), ok.commonOptions.headers)
        assertFalse(parsed.first { it.commonOptions.name == "off" }.commonOptions.enable)
    }

    @Test
    fun `round trip keeps names unique and does not break on missing mcpServers`() {
        val configs = listOf(config(name = "same"), config(name = "same"))
        val exported = McpConfigTransfer.exportSanitized(configs)
        val reimported = McpConfigTransfer.parse(exported)
        assertEquals(listOf("same", "same-2"), reimported.map { it.commonOptions.name })
        assertTrue(McpConfigTransfer.parse("{}").isEmpty())
        assertTrue(McpConfigTransfer.parse("not-json").isEmpty())
    }

    @Test
    fun `diagnostics expose status and hosts without secrets or path query`() {
        val c = config(
            url = "https://user:pass@mcp.example.com:8443/secret/path?token=abc",
            headers = listOf("Authorization" to "Bearer secret"),
        )
        val parsed = Json.parseToJsonElement(McpConfigTransfer.diagnostics(listOf(c))).jsonArray.single().jsonObject
        val text = parsed.toString()
        assertFalse(text.contains("pass"))
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("Bearer"))
        assertEquals("mcp.example.com", parsed["host"]?.jsonPrimitive?.content)
        assertEquals("https", parsed["scheme"]?.jsonPrimitive?.content)
        assertEquals("streamable_http", parsed["transport"]?.jsonPrimitive?.content)
    }
}
