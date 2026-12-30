package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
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

    @Test
    fun `schema declares block field types required and enums`() {
        val schema = tool.parameters() as InputSchema.Obj
        assertEquals(listOf("blocks"), schema.required)
        val blocks = schema.properties.getValue("blocks").jsonObject
        assertEquals("array", (blocks.getValue("type") as JsonPrimitive).contentOrNull)
        assertEquals("1", (blocks.getValue("minItems") as JsonPrimitive).contentOrNull)
        val block = blocks.getValue("items").jsonObject
        assertEquals(
            listOf("type"),
            block.getValue("required").jsonArray.map { (it as JsonPrimitive).contentOrNull },
        )
        val props = block.getValue("properties").jsonObject
        // type 必须是枚举而非自由字符串，弱模型不能发明不存在的组件类型。
        val types = props.getValue("type").jsonObject.getValue("enum").jsonArray
            .map { (it as JsonPrimitive).contentOrNull }
        assertTrue(types.toString(), "chart" in types && "science_calc" in types && "mindmap" in types)
        assertTrue(types.toString(), "unsupported_kind" !in types)
        // 数值字段声明为 number/integer，避免弱模型把 values/answer 写成字符串。
        fun typeOf(name: String): String? =
            (props.getValue(name).jsonObject.getValue("type") as JsonPrimitive).contentOrNull
        assertEquals("string", typeOf("title"))
        assertEquals("string", typeOf("expression"))
        assertEquals("integer", typeOf("answer"))
        assertEquals("array", typeOf("values"))
        assertEquals(
            "number",
            (props.getValue("values").jsonObject.getValue("items").jsonObject
                .getValue("type") as JsonPrimitive).contentOrNull,
        )
        assertEquals("array", typeOf("rows"))
        assertEquals("object", typeOf("animation"))
        // 嵌套对象声明必填：parameters/variables 要 name，outputs 要 name+expression。
        fun requiredOf(name: String): List<String?> = props.getValue(name).jsonObject
            .getValue("items").jsonObject.getValue("required").jsonArray
            .map { (it as JsonPrimitive).contentOrNull }
        assertEquals(listOf("name"), requiredOf("parameters"))
        assertEquals(listOf("name"), requiredOf("variables"))
        assertEquals(listOf("name", "expression"), requiredOf("outputs"))
        // variables.control 是枚举。
        val control = props.getValue("variables").jsonObject.getValue("items").jsonObject
            .getValue("properties").jsonObject.getValue("control").jsonObject
        assertEquals(
            listOf("slider", "select", "input", "switch"),
            (control.getValue("enum") as JsonArray).map { (it as JsonPrimitive).contentOrNull },
        )
    }
}
