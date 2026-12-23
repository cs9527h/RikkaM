package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4PlotAnimationTest {
    private fun parse(block: String) = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[$block]}\n```")

    @Test
    fun validAnimatedFunctionPlotParsesWithParameterSlider() {
        val parsed = parse(
            """{"type":"science_plot","kind":"function","expression":"sin(x - t)","xMin":-6.28,"xMax":6.28,"parameters":[{"name":"t","min":0,"max":3.14,"default":0,"step":0.1}],"animation":{"variable":"t","min":0,"max":3.14,"speed":0.5,"loop":true}}"""
        )
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        val block = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document.blocks.single()
        assertTrue(block.parameters.any { it.name == "t" })
        assertTrue(block.animation?.variable == "t")
    }

    @Test
    fun invalidAnimationDeclarationsAreRejected() {
        val invalid = listOf(
            """{"type":"science_plot","kind":"function","expression":"sin(x - t)","animation":{"variable":"t","min":0,"max":3.14}}""",
            """{"type":"science_plot","kind":"function","expression":"sin(x - t)","parameters":[{"name":"t","min":0,"max":3.14,"default":0,"step":0.1}],"animation":{"variable":"t","min":0,"max":4}}""",
            """{"type":"science_plot","kind":"function","expression":"sin(x - t)","parameters":[{"name":"t","min":0,"max":3.14,"default":0,"step":0.1}],"animation":{"variable":"t","min":1,"max":1}}""",
            """{"type":"science_plot","kind":"function","expression":"sin(x - t)","parameters":[{"name":"t","min":0,"max":3.14,"default":0,"step":0.1}],"animation":{"variable":"t","min":0,"max":3.14,"speed":0}}""",
            """{"type":"science_plot","kind":"function","expression":"sin(x - t)","parameters":[{"name":"t","min":0,"max":3.14,"default":0,"step":0.1}],"animation":{"variable":"u","min":0,"max":3.14}}""",
            """{"type":"science_plot","kind":"distribution","expression":"normal","parameters":[{"name":"mu","min":-5,"max":5,"default":0,"step":0.1}],"animation":{"variable":"mu","min":-1,"max":1}}""",
            """{"type":"science_plot","kind":"function","expression":"sin(x)","parameters":[{"name":"a","min":0,"max":1,"default":0,"step":0}]}"""
        )
        invalid.forEach { block ->
            val parsed = parse(block)
            assertTrue("expected rejection for $block", parsed.errors.isNotEmpty())
            assertTrue(parsed.segments.filterIsInstance<Rm4RichSegment.Component>().isEmpty())
        }
    }
}
