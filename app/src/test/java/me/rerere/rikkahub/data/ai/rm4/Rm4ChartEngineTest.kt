package me.rerere.rikkahub.data.ai.rm4

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4ChartEngineTest {
    @Test
    fun `fixed light and dark palettes have contrast and perceptual separation`() {
        val lightBg = Color(0xFFFDF8FF)
        val darkBg = Color(0xFF141218)
        listOf(false to lightBg, true to darkBg).forEach { (dark, bg) ->
            val palette = Rm4ChartPalette.palette(dark)
            assertTrue(palette.size >= 8)
            palette.forEach { color ->
                val contrast = Rm4ChartPalette.contrastRatio(color, bg)
                assertTrue("contrast=$contrast dark=$dark", contrast >= Rm4ChartPalette.MIN_CONTRAST)
            }
            for (i in palette.indices) {
                for (j in i + 1 until palette.size) {
                    assertTrue(
                        "colors $i/$j too close in dark=$dark: ${Rm4ChartPalette.deltaE(palette[i], palette[j])}",
                        Rm4ChartPalette.deltaE(palette[i], palette[j]) >= 20.0,
                    )
                }
            }
        }
    }

    @Test
    fun `model colors validate format contrast duplicate and fallback with distinct output`() {
        val bg = Color(0xFFFDF8FF)
        val resolved = Rm4ChartPalette.resolve(
            listOf("#1D4ED8", "not-a-color", "#EEEEEE", "#1D4ED9", "rgb(4, 120, 87)", "blue"),
            5,
            dark = false,
            background = bg,
        )
        assertEquals(5, resolved.colors.size)
        assertEquals(5, Rm4ChartPalette.distinctCount(resolved.colors))
        assertTrue(resolved.usedFallback)
        assertTrue(resolved.issues.any { it.raw == "not-a-color" && it.reason.contains("格式") })
        assertTrue(resolved.issues.any { it.raw == "#EEEEEE" && it.reason.contains("对比度") })
        assertTrue(resolved.issues.any { it.raw == "#1D4ED9" && it.reason.contains("接近") })
        assertEquals(Rm4ChartPalette.parse("#1D4ED8"), resolved.colors[0])
        assertEquals(Rm4ChartPalette.parse("rgb(4, 120, 87)"), resolved.colors[4])
        assertNotNull(Rm4ChartPalette.parse("blue"))
    }

    @Test
    fun `pie and donut flatten multi-series slices and preserve custom colors`() {
        val multiSeries = Rm4RichBlock(
            type = "chart",
            kind = "donut",
            series = listOf(
                Rm4Series(name = "阅读", values = listOf(40.0), color = "#1D4ED8"),
                Rm4Series(name = "运动", values = listOf(35.0), color = "#B91C1C"),
                Rm4Series(name = "睡眠", values = listOf(25.0), color = "#047857"),
            ),
        )
        val slices = Rm4ChartData.pieSlices(multiSeries)
        assertEquals(3, slices.size)
        assertEquals(listOf("阅读", "运动", "睡眠"), slices.map { it.label })
        assertEquals(listOf(40.0, 35.0, 25.0), slices.map { it.value })
        assertEquals(listOf("#1D4ED8", "#B91C1C", "#047857"), slices.map { it.requestedColor })
        val resolved = Rm4ChartPalette.resolve(slices.map { it.requestedColor }, slices.size, false, Color(0xFFFDF8FF))
        assertEquals(3, Rm4ChartPalette.distinctCount(resolved.colors))
        assertTrue(resolved.issues.isEmpty())

        val valuesBlock = Rm4RichBlock(
            type = "chart",
            kind = "pie",
            labels = listOf("A", "B", "C"),
            values = listOf(50.0, 30.0, 20.0),
            colors = listOf("#1D4ED8", "#B91C1C", "#047857"),
        )
        val valueSlices = Rm4ChartData.pieSlices(valuesBlock)
        assertEquals(listOf("A", "B", "C"), valueSlices.map { it.label })
        assertEquals(listOf("#1D4ED8", "#B91C1C", "#047857"), valueSlices.map { it.requestedColor })
    }

    @Test
    fun `progress resolves completed total remaining percent expression and local arithmetic`() {
        val explicit = Rm4ChartData.resolveProgress(
            Rm4RichBlock(type = "chart", kind = "ring_progress", completed = 3.0, total = 4.0, statusLabel = "进行中", unit = "项"),
        )
        assertEquals(3.0, explicit.completed, 1e-9)
        assertEquals(4.0, explicit.total, 1e-9)
        assertEquals(1.0, explicit.remaining, 1e-9)
        assertEquals(0.75, explicit.fraction, 1e-9)
        assertEquals(75.0, explicit.percent, 1e-9)
        assertEquals("进行中", explicit.statusLabel)
        assertEquals("项", explicit.unit)

        val values = Rm4ChartData.resolveProgress(
            Rm4RichBlock(type = "chart", kind = "progress", values = listOf(1.0, 8.0)),
        )
        assertEquals(12.5, values.percent, 1e-9)
        assertEquals(7.0, values.remaining, 1e-9)
        assertEquals("进行中", values.statusLabel)

        val expression = Rm4ChartData.resolveProgress(
            Rm4RichBlock(type = "chart", kind = "ring_progress", expression = "3/4*100", statusLabel = "本周"),
        )
        assertEquals(75.0, expression.percent, 1e-9)
        assertEquals(100.0, expression.total, 1e-9)
        assertEquals(25.0, expression.remaining, 1e-9)

        val fraction = Rm4ChartData.resolveProgress(
            Rm4RichBlock(type = "chart", kind = "ring_progress", progress = 0.72),
        )
        assertEquals(72.0, fraction.percent, 1e-9)
        assertEquals(72.0, fraction.completed, 1e-9)
        assertEquals(28.0, fraction.remaining, 1e-9)
    }

    @Test
    fun `prompt selects chart by intent and hides technical status by default`() {
        val prompt = Rm4RichUiPrompt.build()
        assertTrue(prompt.contains("ring_progress"))
        assertTrue(prompt.contains("progress"))
        assertTrue(prompt.contains("不要堆砌"))
        assertTrue(prompt.contains("COMPUTED"))
        assertTrue(prompt.contains("分类轴"))
    }

    @Test
    fun `protocol validates chart kinds and progress totals and native pipeline normalizes aliases`() {
        val valid = Rm4RichProtocol.parse(
            """```rm4-ui
            {"version":1,"blocks":[
              {"type":"chart","kind":"ring_progress","completed":3,"total":4,"colors":["#1D4ED8"]},
              {"type":"chart","kind":"progress","progress":0.5,"unit":"任务"},
              {"type":"chart","kind":"donut","series":[{"name":"A","values":[1],"color":"#047857"}]}
            ]}
            ```""".trimIndent(),
        )
        assertTrue(valid.errors.isEmpty())
        assertEquals(1, valid.segments.filterIsInstance<Rm4RichSegment.Component>().size)

        val invalidTotal = Rm4RichProtocol.parse(
            """```rm4-ui
            {"version":1,"blocks":[{"type":"chart","kind":"ring_progress","total":0}]}
            ```""".trimIndent(),
        )
        assertTrue(invalidTotal.segments.any { it is Rm4RichSegment.Invalid })

        val markdown = """```rm4-ui
        {"version":1,"blocks":[{"type":"ring_progress","title":"进度","value":3,"max":4,"color":"#1D4ED8","label":"进行中"}]}
        ```"""
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        val block = prepared.result.segments.filterIsInstance<Rm4RichSegment.Component>()
            .flatMap { it.document.blocks }.single()
        assertEquals("chart", block.type)
        assertEquals("ring_progress", block.kind)
        assertEquals(3.0, block.completed ?: 0.0, 1e-9)
        assertEquals(4.0, block.total ?: 0.0, 1e-9)
        assertEquals(listOf("#1D4ED8"), block.colors)
        assertEquals("进行中", block.statusLabel)
        assertFalse(prepared.result.segments.any { it is Rm4RichSegment.Invalid })
    }

    @Test
    fun invalidProgressDoesNotLookLikeZeroOrCompletion() {
        val base = Rm4RichBlock(type = "chart", kind = "progress")
        listOf(
            base, base.copy(expression = "1/0"), base.copy(values = listOf(2.0, 0.0)),
            base.copy(completed = -1.0), base.copy(progress = Double.NaN),
            base.copy(completed = 4.0, total = 3.0),
            base.copy(completed = 3.0, total = 4.0, remaining = 2.0),
        ).forEach { assertTrue(Rm4ChartData.resolveProgress(it).error.isNotBlank()) }
        val series = base.copy(series = listOf(Rm4Series(values = listOf(1.0, 4.0))))
        assertEquals(25.0, Rm4ChartData.resolveProgress(series).percent, 0.0)
        assertEquals(0.0, Rm4ChartData.resolveProgress(base.copy(completed = 0.0)).percent, 0.0)
    }

    @Test
    fun pieRejectsNegativeEmptyAndOverflowingTotals() {
        for (values in listOf("2,-1", "0,0", "1e308,1e308")) {
            val json = """{"version":1,"blocks":[{"type":"chart","kind":"pie","values":[$values]}]}"""
            val parsed = Rm4RichProtocol.parse("```rm4-ui\n$json\n```")
            assertTrue(parsed.segments.any { it is Rm4RichSegment.Invalid })
        }
    }
}
