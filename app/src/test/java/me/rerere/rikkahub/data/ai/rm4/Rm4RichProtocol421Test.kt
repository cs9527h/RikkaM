package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4RichProtocol421Test {
    @Test
    fun `primary semantic field parses and defaults to false`() {
        val markdown = """
            ```rm4-ui
            {"version":1,"blocks":[{"type":"science_calc","expression":"U*I","variables":[{"name":"U","default":12,"min":0,"max":24},{"name":"I","default":1.2,"min":0,"max":5}],"outputs":[{"name":"P","expression":"U*I","unit":"W","digits":2,"primary":true},{"name":"U2","expression":"U*2","unit":"V"}]}]}
            ```
        """.trimIndent()
        val parsed = Rm4RichProtocol.parse(markdown)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        val block = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document.blocks.single()
        assertTrue(block.outputs[0].primary)
        assertEquals(false, block.outputs[1].primary)
        val bare = Rm4RichProtocol.parse("""```rm4-ui
            {"version":1,"blocks":[{"type":"science_calc","outputs":[{"name":"P","expression":"1+1"}]}]}
        ```""".trimIndent())
        val bareOutput = bare.segments.filterIsInstance<Rm4RichSegment.Component>().single().document.blocks.single().outputs.single()
        assertEquals(false, bareOutput.primary)
    }
}
