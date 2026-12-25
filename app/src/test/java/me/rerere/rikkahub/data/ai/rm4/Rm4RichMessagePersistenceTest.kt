package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.Json
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM4-066：rm4-ui 富媒体消息随普通文本持久化，复制、编辑、分支与分享不能破坏协议块。
 * 这里走真实 UIMessage JSON 序列化/反序列化边界，并与历史 Markdown 混排。
 */
class Rm4RichMessagePersistenceTest {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private val content = """
        结论如下：

        ```rm4-ui
        {"version":1,"blocks":[{"type":"heading","text":"电路分析"},{"type":"circuit","mode":"series","r":10,"l":0.01,"c":1e-6},{"type":"chart","chart":"line","labels":["0","1"],"series":[{"name":"V","values":[0,5]}]}]}
        ```

        补充 Markdown **说明**。
    """.trimIndent()

    @Test
    fun `rich ui message survives database and backup json roundtrip`() {
        val original = UIMessage(
            id = Uuid.random(),
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text(content)),
        )
        val encoded = json.encodeToString(UIMessage.serializer(), original)
        val decoded = json.decodeFromString(UIMessage.serializer(), encoded)
        assertEquals(original.id, decoded.id)
        assertEquals(content, (decoded.parts.single() as UIMessagePart.Text).text)
        val parsed = Rm4RichProtocol.parse(decoded.toText())
        assertTrue(parsed.hasProtocol)
        assertTrue(parsed.errors.isEmpty())
        assertEquals(3, parsed.segments.size)
    }

    @Test
    fun `native pipeline output survives history reload identically`() {
        val nativeContent = """
            历史回复：由本地引擎计算。

            ```rm4-ui
            {"title":"历史恢复","blocks":[
              {"type":"science_calc","id":"hist-calc","group":"hist","expression":"I = \\frac{U}{R}","variables":[
                {"name":"U","label":"电压","unit":"V","min":1,"max":24,"default":12,"step":1},
                {"name":"R","label":"电阻","unit":"Ω","min":1,"max":20,"default":4,"step":1}
              ]},
              {"type":"table","id":"hist-table","columns":["量","值"],"rows":[["电流","3 A"]]}
            ]}
            ```
        """.trimIndent()
        val before = Rm4NativeRichMedia.prepare(nativeContent)
        val original = UIMessage(
            id = Uuid.random(),
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text(nativeContent)),
        )
        val encoded = json.encodeToString(UIMessage.serializer(), original)
        val decoded = json.decodeFromString(UIMessage.serializer(), encoded)
        val restoredText = decoded.toText()
        assertEquals(nativeContent, restoredText)
        val after = Rm4NativeRichMedia.prepare(restoredText)
        assertEquals(before, after)
        val blocks = after.result.segments.filterIsInstance<Rm4RichSegment.Component>()
            .flatMap { it.document.blocks }
        val calc = blocks.first { it.normalizedType == "science_calc" }
        assertEquals("I", calc.outputs.single().name)
        assertEquals(
            3.0,
            Rm4ScienceOperations.executeEvaluateReal(
                calc.outputs.single().expression,
                calc.variables.associate { it.name to it.default },
            ).value!!,
            1e-9,
        )

        // 历史纯 Markdown 消息不经过任何富媒体协议，重载后仍原样显示。
        val plain = UIMessage(
            id = Uuid.random(),
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("旧回复 **Markdown** 内容")),
        )
        val plainReloaded = json.decodeFromString(UIMessage.serializer(), json.encodeToString(UIMessage.serializer(), plain))
        val plainPrepared = Rm4NativeRichMedia.prepare(plainReloaded.toText())
        assertFalse(plainPrepared.result.hasProtocol)
        assertEquals("旧回复 **Markdown** 内容", (plainPrepared.result.segments.single() as Rm4RichSegment.Markdown).text)
    }

    @Test
    fun `copy edit branch and share keep the rich block parseable`() {
        val original = UIMessage(
            id = Uuid.random(),
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text(content)),
        )
        // 复制：内容逐字节一致，解析结果一致。
        val copy = original.copy(id = original.id)
        assertEquals(original.toText(), copy.toText())
        assertEquals(Rm4RichProtocol.parse(original.toText()), Rm4RichProtocol.parse(copy.toText()))

        // 编辑：仅生成新消息，原消息正文不被就地修改。
        val editedText = content.replace("结论如下：", "结论已修订：")
        val edited = original.copy(id = Uuid.random(), parts = listOf(UIMessagePart.Text(editedText)))
        assertNotEquals(original.toText(), edited.toText())
        assertEquals(content, original.toText())
        assertTrue(Rm4RichProtocol.parse(edited.toText()).errors.isEmpty())

        // 分支：新分支节点引用同一份原始内容，互不影响。
        val branch = original.copy(id = Uuid.random())
        assertNotEquals(original.id, branch.id)
        assertSame((original.parts.single() as UIMessagePart.Text).text, (branch.parts.single() as UIMessagePart.Text).text)
        assertTrue(Rm4RichProtocol.parse(branch.toText()).hasProtocol)

        // 分享：toText() 导出文本仍包含完整协议块，不丢组件。
        val shared = original.toText()
        assertEquals(content, shared)
        val component = Rm4RichProtocol.parse(shared).segments[1] as Rm4RichSegment.Component
        assertEquals(listOf("heading", "circuit", "chart"), component.document.blocks.map { it.type })
    }
}
