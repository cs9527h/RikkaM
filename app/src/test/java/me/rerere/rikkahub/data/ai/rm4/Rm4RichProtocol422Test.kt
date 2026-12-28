package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4RichProtocol422Test {

    private fun components(markdown: String, streaming: Boolean = false) =
        Rm4NativeRichMedia.prepare(markdown, streaming).result.segments
            .filterIsInstance<Rm4RichSegment.Component>()
            .flatMap { it.document.blocks }

    private fun fenceDocument(blocksJson: String): String =
        "```rm4-ui\n{\"version\":1,\"blocks\":[$blocksJson]}\n```"

    @Test
    fun `type aliases normalize to full protocol types`() {
        val markdown = fenceDocument(
            """
            {"type":"calc","expr":"P = U*I","vars":[{"name":"U","lbl":"电压","default":12.0,"min":0.0,"max":24.0},{"name":"I","lbl":"电流","default":2.0,"min":0.0,"max":10.0}],"outs":[{"name":"P","expression":"U*I","unit":"W","digits":2}]},
            {"type":"plot","kind":"function","expr":"x^2"},
            {"type":"func","expr":"a*sin(x)","params":[{"name":"a","min":-2.0,"max":2.0,"default":1.0}]},
            {"type":"sim","kind":"projectile"},
            {"type":"wave","kind":"sine"}
            """.trimIndent(),
        )
        val blocks = components(markdown)
        assertEquals(5, blocks.size)
        assertEquals("science_calc", blocks[0].normalizedType)
        assertEquals("science_plot", blocks[1].normalizedType)
        assertEquals("function_plot", blocks[2].normalizedType)
        assertEquals("simulator", blocks[3].normalizedType)
        assertEquals("waveform", blocks[4].normalizedType)
    }

    @Test
    fun `field aliases map to full fields and keep variable labels`() {
        val markdown = fenceDocument(
            """
            {"type":"calc","expr":"P = U*I","vars":[
              {"name":"U","lbl":"电压","unit":"V","default":12.0,"min":0.0,"max":24.0},
              {"name":"R","lbl":"电阻","unit":"Ω","default":4.0,"min":1.0,"max":20.0}
            ],"outs":[{"name":"P","expression":"U*R","unit":"W","digits":2}]}
            """.trimIndent(),
        )
        val calc = components(markdown).single()
        assertEquals("science_calc", calc.normalizedType)
        assertEquals("P = U*I", calc.expression)
        assertEquals(2, calc.variables.size)
        assertEquals("电压", calc.variables[0].label)
        assertEquals("电阻", calc.variables[1].label)
        assertEquals("V", calc.variables[0].unit)
        assertEquals(1, calc.outputs.size)
        assertEquals("P", calc.outputs.single().name)

        val funcMarkdown = fenceDocument(
            """{"type":"func","expr":"a*sin(x)","params":[{"name":"a","min":-2.0,"max":2.0,"default":1.0}]}""",
        )
        val func = components(funcMarkdown).single()
        assertEquals("function_plot", func.normalizedType)
        assertEquals("a*sin(x)", func.expression)
        assertEquals(1, func.parameters.size)
        assertEquals("a", func.parameters.single().name)
    }

    @Test
    fun `aliases also apply inside nested items`() {
        val markdown = fenceDocument(
            """
            {"type":"data_card","items":[
              {"type":"item","lbl":"温度","value":"25 °C"},
              {"type":"calc","expr":"A = 1+1","vars":[],"outs":[{"name":"A","expression":"1+1"}]}
            ]}
            """.trimIndent(),
        )
        val card = components(markdown).single()
        assertEquals("data_card", card.normalizedType)
        assertEquals(2, card.items.size)
        assertEquals("温度", card.items[0].title)
        assertEquals("25 °C", card.items[0].text)
        assertEquals("science_calc", card.items[1].normalizedType)
        assertEquals("A = 1+1", card.items[1].expression)
    }

    @Test
    fun `full name fields take precedence over aliases`() {
        val markdown = fenceDocument(
            """
            {"type":"func","expr":"sin(x)","expression":"cos(x)","params":[{"name":"a","min":-2.0,"max":2.0,"default":1.0}],"parameters":[{"name":"b","min":-3.0,"max":3.0,"default":2.0}]}
            """.trimIndent(),
        )
        val func = components(markdown).single()
        assertEquals("cos(x)", func.expression)
        assertEquals(1, func.parameters.size)
        assertEquals("b", func.parameters.single().name)
    }

    @Test
    fun `old full protocol names and documents remain unchanged`() {
        val markdown = fenceDocument(
            """
            {"type":"science_calc","expression":"I = U/R","variables":[
              {"name":"U","label":"电压","min":1.0,"max":24.0,"default":12.0,"step":1.0},
              {"name":"R","label":"电阻","min":1.0,"max":20.0,"default":4.0,"step":1.0}
            ],"outputs":[{"name":"I","expression":"U/R","unit":"A","digits":2}]}
            """.trimIndent(),
        )
        val calc = components(markdown).single()
        assertEquals("science_calc", calc.normalizedType)
        assertEquals("I = U/R", calc.expression)
        assertEquals(2, calc.variables.size)
        assertEquals(1, calc.outputs.size)
        assertFalse(Rm4NativeRichMedia.prepare(markdown).pending)
    }

    @Test
    fun `invalid alias payload still falls back to readable text without leaking raw json`() {
        val markdown = """
            前面是正文。
            ```rm4-ui
            {"type":"calc","expr":"","vars":[{"name":"U","min":2,"max":1}],"outs":[]}
            ```
            后面继续阅读。
        """.trimIndent()
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        val visible = prepared.result.segments.joinToString("\n") { segment ->
            when (segment) {
                is Rm4RichSegment.Markdown -> segment.text
                is Rm4RichSegment.Component -> segment.document.blocks.joinToString { it.title + it.text }
                is Rm4RichSegment.Invalid -> segment.raw
            }
        }
        assertTrue(visible.contains("前面是正文"))
        assertTrue(visible.contains("后面继续阅读"))
        assertFalse(visible.contains("\"vars\""))
        assertFalse(visible.contains("\"outs\""))
        assertTrue(prepared.result.segments.none { it is Rm4RichSegment.Invalid })
    }
}
