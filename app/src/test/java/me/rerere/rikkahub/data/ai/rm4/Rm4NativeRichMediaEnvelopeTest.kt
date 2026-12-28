package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * RM4.4.0 第二轮审计：工具输出信封的成功/失败判定。
 *
 * 显式 `ok:false` 的信封必须被拒为不可渲染，即使附带了合法 `document` 字段；
 * 成功信封仍需正常反解为原生文档。
 */
class Rm4NativeRichMediaEnvelopeTest {

    @Test
    fun `explicit failed envelope with attached document is rejected`() {
        val envelope = """
            {"ok":false,"error":"invalid block","document":{"version":1,"blocks":[{"type":"text","text":"x"}]}}
        """.trimIndent()
        assertNull(Rm4NativeRichMedia.parseToolEnvelopeDocument(envelope))
    }

    @Test
    fun `failed envelope without document stays rejected`() {
        val envelope = """
            {"ok":false,"error":"invalid block"}
        """.trimIndent()
        assertNull(Rm4NativeRichMedia.parseToolEnvelopeDocument(envelope))
    }

    @Test
    fun `successful envelope still parses to a native document`() {
        val envelope = """
            {"ok":true,"document":{"version":1,"blocks":[{"type":"text","text":"x"},{"type":"science_calc","expression":"12/4","label":"I"}]}}
        """.trimIndent()
        assertNotNull(Rm4NativeRichMedia.parseToolEnvelopeDocument(envelope))
    }

    @Test
    fun `deeply nested payload is rejected without throwing`() {
        val nested = "{" + "{\"blocks\":".repeat(40) + "[]" + "}".repeat(40) + "}"
        assertNull(Rm4NativeRichMedia.decodeToolPayload(nested))
        assertNull(Rm4NativeRichMedia.parseToolEnvelopeDocument("""{"ok":true,"document":$nested}"""))
    }
}
