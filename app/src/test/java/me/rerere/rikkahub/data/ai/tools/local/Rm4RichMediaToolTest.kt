package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.InputSchema
import me.rerere.rikkahub.data.ai.rm4.Rm4NativeRichMedia
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM4.4.0 rich_media 工具：入参宽松解析、协议校验、本地补全、错误信封与限额。
 */
class Rm4RichMediaToolTest {

    private val tool = buildRichMediaTool()

    private fun execute(args: String): JsonObject = runBlocking {
        val element = JsonInstant.parseToJsonElement(args)
        val parts = tool.execute(element)
        val text = parts.filterIsInstance<me.rerere.ai.ui.UIMessagePart.Text>().joinToString("\n") { it.text }
        JsonInstant.parseToJsonElement(text) as JsonObject
    }

    @Test
    fun `tool metadata exposes name and loose blocks schema`() {
        assertEquals("rich_media", tool.name)
        assertTrue(tool.description.length in 120..4000)
        val schema = tool.parameters()
        assertTrue(schema is InputSchema.Obj)
        val props = (schema as InputSchema.Obj).properties
        assertNotNull(props["blocks"])
    }

    @Test
    fun `valid document returns ok envelope that re-parses as a native document`() {
        val envelope = execute(
            """
            {
              "title": "欧姆定律示例",
              "blocks": [
                {"type": "text", "text": "电流等于电压除以电阻。"},
                {"type": "science_calc", "expression": "12/4", "label": "I"}
              ]
            }
            """.trimIndent(),
        )

        assertEquals(true, (envelope["ok"] as JsonPrimitive).jsonPrimitive.booleanOrNull)
        val output = envelope.toString()
        val documents = Rm4NativeRichMedia.parseToolEnvelopeDocument(output)
        assertNotNull(documents)
        assertEquals(2, documents!!.blocks.size)
        // 本地科学引擎对只写 expression 的 science_calc 补全 outputs
        val calc = documents.blocks.first { it.type == "science_calc" }
        assertTrue(calc.outputs.isNotEmpty())
    }

    @Test
    fun `invalid block returns ok false envelope without throwing`() {
        val envelope = execute(
            """
            {
              "blocks": [
                {"type": "chart", "kind": "unsupported_kind", "labels": ["a"], "values": [1]}
              ]
            }
            """.trimIndent(),
        )

        assertEquals(false, (envelope["ok"] as JsonPrimitive).jsonPrimitive.booleanOrNull)
        assertNotNull(envelope["error"])
        assertTrue(Rm4NativeRichMedia.parseToolEnvelopeDocument(envelope.toString()) == null)
    }

    @Test
    fun `oversized payload returns readable error envelope`() {
        val huge = "x".repeat(Rm4RichProtocol.MAX_BYTES)
        val envelope = execute("""{"blocks":[{"type":"text","text":"$huge"}]}""")

        assertEquals(false, (envelope["ok"] as JsonPrimitive).jsonPrimitive.booleanOrNull)
    }

    @Test
    fun `system prompt is empty so non tool models do not receive tool prose`() {
        val system = tool.systemPrompt(
            me.rerere.ai.provider.Model(modelId = "m", displayName = "m"),
            emptyList(),
        )
        assertEquals("", system)
    }
}
