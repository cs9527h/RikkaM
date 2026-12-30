package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4RichProtocolTest {
    @Test
    fun `mixed markdown and component keep original order`() {
        val content = """
            前缀说明

            ```rm4-ui
            {"version":1,"blocks":[{"type":"heading","text":"结论"},{"type":"math","text":"E=mc^2"}]}
            ```

            结尾补充
        """.trimIndent()
        val parsed = Rm4RichProtocol.parse(content)
        assertTrue(parsed.hasProtocol)
        assertTrue(parsed.errors.isEmpty())
        assertEquals(3, parsed.segments.size)
        assertTrue(parsed.segments[0] is Rm4RichSegment.Markdown)
        val component = parsed.segments[1] as Rm4RichSegment.Component
        assertEquals("heading", component.document.blocks[0].type)
        assertEquals("E=mc^2", component.document.blocks[1].text)
        assertTrue(parsed.segments[2] is Rm4RichSegment.Markdown)
    }

    @Test
    fun `plain markdown is untouched and has no protocol`() {
        val markdown = "# 标题\n\n```kotlin\nprintln(1)\n```\n"
        val parsed = Rm4RichProtocol.parse(markdown)
        assertFalse(parsed.hasProtocol)
        assertEquals(1, parsed.segments.size)
        assertEquals(markdown, (parsed.segments.single() as Rm4RichSegment.Markdown).text)
    }

    @Test
    fun `unclosed streaming fence falls back to markdown instead of crashing`() {
        val streaming = "开始\n\n```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"text\",\"text\":\"半截"
        val parsed = Rm4RichProtocol.parse(streaming)
        assertFalse(parsed.hasProtocol)
        assertTrue(parsed.segments.all { it is Rm4RichSegment.Markdown })
        assertEquals(streaming, parsed.segments.joinToString("") { (it as Rm4RichSegment.Markdown).text })
        assertTrue(parsed.errors.any { it.contains("未闭合") })
    }

    @Test
    fun `unclosed streaming fence preserves exact trailing boundary`() {
        val streaming = "前缀\n```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"text\",\"text\":\"半截"
        val parsed = Rm4RichProtocol.parse(streaming)
        assertFalse(parsed.hasProtocol)
        val rebuilt = parsed.segments.joinToString("") { (it as Rm4RichSegment.Markdown).text }
        assertEquals(streaming, rebuilt)
        assertFalse(rebuilt.endsWith("\n"))
    }

    @Test
    fun `rich segments serialize with stable discriminators`() {
        val markdown = Json.encodeToString(Rm4RichSegment.serializer(), Rm4RichSegment.Markdown("hello"))
        assertTrue(markdown.contains("\"type\":\"markdown\""))
        assertEquals(Rm4RichSegment.Markdown("hello"), Json.decodeFromString(Rm4RichSegment.serializer(), markdown))
        val invalid = Json.encodeToString(Rm4RichSegment.serializer(), Rm4RichSegment.Invalid("raw", "bad"))
        assertTrue(invalid.contains("\"type\":\"invalid\""))
        assertEquals(Rm4RichSegment.Invalid("raw", "bad"), Json.decodeFromString(Rm4RichSegment.serializer(), invalid))
    }

    @Test
    fun `invalid json duplicate ids and validation errors degrade to invalid segment with raw text`() {
        fun invalid(payload: String): Rm4RichSegment.Invalid {
            val parsed = Rm4RichProtocol.parse("前\n```rm4-ui\n$payload\n```\n后")
            assertTrue(parsed.hasProtocol)
            return parsed.segments.filterIsInstance<Rm4RichSegment.Invalid>().single()
        }
        assertTrue(invalid("{not json").reason.contains("JSON"))
        assertTrue(invalid("""{"version":2,"blocks":[{"type":"text","text":"x"}]}""").reason.contains("版本"))
        assertTrue(invalid("""{"version":1,"blocks":[{"type":"text","id":"a","text":"x"},{"type":"text","id":"a","text":"y"}]}""").reason.contains("重复"))
        assertTrue(invalid("""{"version":1,"blocks":[{"type":"table","columns":["a","b"],"rows":[["1"]]}]}""").reason.contains("行列"))
        assertTrue(invalid("""{"version":1,"blocks":[{"type":"quiz","title":"q","options":["a","b"],"answer":5}]}""").reason.contains("答案"))
        assertTrue(invalid("""{"version":1,"blocks":[{"type":"function_plot","expression":"x" ,"parameters":[{"name":"a","min":1,"max":0}]}]}""").reason.contains("参数"))
        // 原始内容必须保留作为纯文本降级
        val raw = invalid("{not json").raw
        assertTrue(raw.contains("```rm4-ui"))
        assertTrue(raw.contains("{not json"))
    }

    @Test
    fun `unknown block type remains forward compatible`() {
        val payload = """{"version":1,"blocks":[{"type":"future_widget","title":"未来组件"}]}"""
        val parsed = Rm4RichProtocol.parse("```rm4-ui\n$payload\n```")
        assertTrue(parsed.hasProtocol)
        val doc = (parsed.segments.single() as Rm4RichSegment.Component).document
        assertEquals("future_widget", doc.blocks.single().type)
        assertFalse(Rm4RichProtocol.isKnownType("future_widget"))
    }

    @Test
    fun `encode and parse roundtrip chart and interactive plot`() {
        val document = Rm4RichDocument(
            version = 1,
            title = "数据分析",
            blocks = listOf(
                Rm4RichBlock(type = "chart", kind = "bar", labels = listOf("一", "二"), values = listOf(1.0, 2.0)),
                Rm4RichBlock(
                    type = "function_plot",
                    expression = "a*sin(x)+x^2",
                    parameters = listOf(Rm4Parameter(name = "a", min = -2.0, max = 2.0, default = 1.0)),
                    xMin = -6.0,
                    xMax = 6.0,
                ),
            ),
        )
        val encoded = Rm4RichProtocol.encode(document)
        val parsed = Rm4RichProtocol.parse(encoded)
        val decoded = (parsed.segments.single() as Rm4RichSegment.Component).document
        assertEquals(document, decoded)
    }

    @Test
    fun `nested component depth and oversized string are rejected`() {
        val deep = (1..6).fold("""{"type":"text","text":"leaf"}""") { inner, _ ->
            """{"type":"details","title":"d","items":[$inner]}"""
        }
        val parsedDeep = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[$deep]}\n```")
            .segments.filterIsInstance<Rm4RichSegment.Invalid>().single()
        assertTrue(parsedDeep.reason.contains("嵌套"))
        val longText = "x".repeat(Rm4RichProtocol.MAX_STRING + 1)
        val parsedLong = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"text\",\"text\":\"$longText\"}]}\n```")
            .segments.filterIsInstance<Rm4RichSegment.Invalid>().single()
        assertTrue(parsedLong.reason.contains("文本超过"))
    }

    @Test
    fun `expression evaluator supports arithmetic functions variables and blocks unsafe input`() {
        assertEquals(7.0, Rm4Expression.evaluate("1+2*3")!!, 1e-9)
        assertEquals(2.0, Rm4Expression.evaluate("2^3/4")!!, 1e-9)
        assertEquals(0.0, Rm4Expression.evaluate("sin(x)", mapOf("x" to 0.0))!!, 1e-9)
        assertEquals(3.5, Rm4Expression.evaluate("max(1, min(3.5, 4))")!!, 1e-9)
        assertEquals(1.0, Rm4Expression.evaluate("sin(pi/2)")!!, 1e-9)
        assertEquals(4.0, Rm4Expression.evaluate("a*x", mapOf("a" to 2.0, "x" to 2.0))!!, 1e-9)
        assertNull(Rm4Expression.evaluate("import os"))
        assertNull(Rm4Expression.evaluate("system('ls')"))
        assertNull(Rm4Expression.evaluate("1/0"))
        assertNull(Rm4Expression.evaluate("1+"))
        assertNull(Rm4Expression.evaluate("x".repeat(600)))
        assertNotNull(Rm4Expression.evaluate("sqrt(abs(x))", mapOf("x" to -4.0)))
    }

    @Test
    fun `streaming helper hides only trailing unclosed rich block`() {
        val content = """
            先看结论

            ```rm4-ui
            {"version":1,"blocks":[{"type":"text","text":"完整"}]}
            ```

            接着生成

            ```rm4-ui
            {"version":1,"blocks":[{"type":"chart","kind":"ba
        """.trimIndent()
        val visible = Rm4RichProtocol.dropUnclosedRichBlock(content)
        assertTrue(visible.contains("先看结论"))
        assertTrue(visible.contains("接着生成"))
        assertTrue(visible.contains("\"text\":\"完整\""))
        assertFalse(visible.contains("\"type\":\"chart\""))
        val parsed = Rm4RichProtocol.parse(visible)
        assertTrue(parsed.hasProtocol)
        assertEquals(1, parsed.segments.filterIsInstance<Rm4RichSegment.Component>().size)

        val normalCode = "```kotlin\nval x = 1\n```"
        assertEquals(normalCode, Rm4RichProtocol.dropUnclosedRichBlock(normalCode))
    }

    @Test
    fun `rm4 visual and writing block types are recognized and parsed`() {
        val payload = """
            {"version":1,"title":"图示","blocks":[
              {"type":"images","title":"图片","items":[{"type":"image","url":"https://example.com/a.png","caption":"示意图"}]},
              {"type":"flow","title":"流程","items":[{"title":"输入"},{"title":"处理"},{"title":"输出"}]},
              {"type":"mindmap","title":"中心主题","items":[{"title":"分支一","text":"要点","items":[{"text":"叶子"}]}]},
              {"type":"writing","title":"草稿","text":"可编辑文本"}
            ]}
        """.trimIndent()
        val parsed = Rm4RichProtocol.parse("```rm4-ui\n$payload\n```")
        assertTrue(parsed.errors.isEmpty())
        val doc = (parsed.segments.single() as Rm4RichSegment.Component).document
        assertEquals(listOf("images", "flow", "mindmap", "writing"), doc.blocks.map { it.type })
        assertTrue(Rm4RichProtocol.isKnownType("writing"))
    }

    @Test
    fun `chemistry block and statistics time series plot validation are forward compatible`() {
        val valid = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"chemistry\",\"text\":\"2H2 + O2 -> 2H2O\"},{\"type\":\"science_plot\",\"kind\":\"statistics\",\"values\":[1,2,3]},{\"type\":\"science_plot\",\"kind\":\"time_series\",\"series\":[{\"name\":\"s\",\"x\":[0,1],\"values\":[1,2]}]}]}\n```")
        assertTrue(valid.errors.joinToString("; "), valid.errors.isEmpty())
        assertTrue(Rm4RichProtocol.isKnownType("chemistry"))
        val emptyChem = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"chemistry\",\"text\":\"\"}]}\n```")
        assertTrue(emptyChem.segments.filterIsInstance<Rm4RichSegment.Invalid>().single().reason.contains("化学式"))
        val badSeries = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"science_plot\",\"kind\":\"time_series\",\"series\":[{\"name\":\"s\",\"x\":[0,1],\"values\":[1]}]}]}\n```")
        assertTrue(badSeries.segments.filterIsInstance<Rm4RichSegment.Invalid>().single().reason.contains("时间序列"))
        val badStats = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"science_plot\",\"kind\":\"statistics\",\"values\":[]}]}\n```")
        assertTrue(badStats.segments.filterIsInstance<Rm4RichSegment.Invalid>().single().reason.contains("统计图"))
        val geometry = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"science_plot\",\"kind\":\"geometry\",\"series\":[{\"name\":\"g\",\"x\":[0,1,0],\"values\":[0,0,1]}]},{\"type\":\"science_plot\",\"kind\":\"phasor\",\"series\":[{\"name\":\"u\",\"values\":[1,2]}]},{\"type\":\"science_plot\",\"kind\":\"matrix_transform\",\"matrix\":[[0,-1],[1,0]],\"series\":[{\"x\":[1,1],\"values\":[1,-1]}]}]}\n```")
        assertTrue(geometry.errors.joinToString("; "), geometry.errors.isEmpty())
        val badMatrix = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"science_plot\",\"kind\":\"matrix_transform\",\"matrix\":[[0,-1]],\"series\":[{\"x\":[1,1],\"values\":[1,-1]}]}]}\n```")
        assertTrue(badMatrix.segments.filterIsInstance<Rm4RichSegment.Invalid>().single().reason.contains("2x2"))
    }

    @Test
    fun `one invalid block does not discard valid siblings`() {
        val payload = """{"version":1,"blocks":[{"type":"math","id":"eq1","text":"E=mc^2"},{"type":"quiz","options":["a"],"answer":0},{"type":"text","text":"保留我"}]}"""
        val parsed = Rm4RichProtocol.parse("```rm4-ui\n$payload\n```")
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        val doc = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document
        assertEquals(listOf("math", "text"), doc.blocks.map { it.type })
    }

    @Test
    fun `duplicate block ids are renamed instead of rejecting document`() {
        val payload = """{"version":1,"blocks":[{"type":"math","id":"eq","text":"a=b"},{"type":"math","id":"eq","text":"c=d"}]}"""
        val parsed = Rm4RichProtocol.parse("```rm4-ui\n$payload\n```")
        val doc = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document
        assertEquals(listOf("eq", "eq-2"), doc.blocks.map { it.id })
    }

    @Test
    fun `equation references collect across documents and resolve in text`() {
        val first = Rm4RichDocument(blocks = listOf(Rm4RichBlock(type = "math", id = "ohm", text = "U=IR")))
        val second = Rm4RichDocument(blocks = listOf(Rm4RichBlock(type = "math", id = "power", text = "P=UI")))
        val refs = Rm4EquationReferences.collect(listOf(first, second))
        assertEquals(mapOf("ohm" to 1, "power" to 2), refs)
        assertEquals("由 (1) 与 (2) 可得", Rm4EquationReferences.resolveText("由 \\eqref{ohm} 与 \\ref{power} 可得", refs))
    }

    @Test
    fun `tool payload reports unknown type and specific validation reason`() {
        val (unknownDoc, unknownReason) = Rm4NativeRichMedia.decodeToolPayloadDetailed(
            """{"blocks":[{"type":"chrat","values":[1,2]}]}"""
        )
        assertNull(unknownDoc)
        assertTrue(unknownReason.contains("chrat"))
        val (badDoc, badReason) = Rm4NativeRichMedia.decodeToolPayloadDetailed(
            """{"blocks":[{"type":"quiz","options":["a"],"answer":0}]}"""
        )
        assertNull(badDoc)
        assertTrue(badReason, badReason.contains("测验"))
    }

    @Test
    fun `chart point caps cover scatter and top level values`() {
        val many = (1..2001).joinToString(",")
        val scatter = Rm4RichProtocol.parse(
            "```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"chart\",\"kind\":\"scatter\",\"series\":[{\"x\":[$many],\"values\":[$many]}]}]}\n```"
        )
        assertTrue(scatter.segments.filterIsInstance<Rm4RichSegment.Invalid>().single().reason.contains("散点图"))
        val topLevel = Rm4RichProtocol.parse(
            "```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"chart\",\"values\":[$many]}]}\n```"
        )
        assertTrue(topLevel.segments.filterIsInstance<Rm4RichSegment.Invalid>().single().reason.contains("数据点"))
    }
}
