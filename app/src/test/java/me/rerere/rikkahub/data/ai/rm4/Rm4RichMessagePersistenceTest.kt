package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.Json
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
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
