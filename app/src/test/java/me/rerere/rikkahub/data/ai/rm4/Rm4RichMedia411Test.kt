package me.rerere.rikkahub.data.ai.rm4

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4RichMedia411Test {
    @Test
    fun `display format keeps counts plain and separates precision from calculation`() {
        assertEquals("1195", Rm4DisplayFormat.number(1195.0, 4))
        assertEquals("12", Rm4DisplayFormat.number(12.0000, 6))
        assertEquals("0", Rm4DisplayFormat.number(0.0000, 4))
        assertEquals("48.9", Rm4DisplayFormat.number(48.855274, 3))
        assertEquals("48.9%", Rm4DisplayFormat.percent(48.855274, 1))
        assertEquals("75%", Rm4DisplayFormat.percent(75.0, 1))
        assertEquals("12 V", Rm4DisplayFormat.quantity(12.0000, "V", 4))
        assertEquals("1.235e-5", Rm4DisplayFormat.number(0.000012345, 4))
        assertEquals("1251", Rm4DisplayFormat.number(2446.0 - 1195.0, 4))
        assertTrue(Rm4DisplayFormat.scientific(0.000012345, 4).contains("e-5"))
        assertEquals("12 kV", Rm4DisplayFormat.si(12_000.0, "V", 3))
        assertEquals("1,195", Rm4DisplayFormat.localized(1195.0, Locale.US, 0))
        // 精度格式化只影响展示，不改变内部 Double 运算。
        assertEquals(3.0, 12.0 / 4.0, 1e-12)
        assertEquals(48.855274 / 100.0, 1195.0 / 2446.0, 1e-4)
    }

    @Test
    fun `chart semantics label physical quantities with units and assign right axis`() {
        val block = Rm4RichBlock(
            type = "chart",
            kind = "line",
            labels = listOf("1", "2", "3"),
            yLabel = "电流",
            yUnit = "A",
            y2Label = "功率",
            y2Unit = "W",
            series = listOf(
                Rm4Series(name = "I", unit = "A", values = listOf(1.0, 2.0, 3.0)),
                Rm4Series(name = "P", unit = "W", axis = "right", values = listOf(4.0, 8.0, 12.0)),
            ),
        )
        val assignment = Rm4ChartSemantics.axisAssignment(block)
        assertTrue(assignment.hasRightAxis)
        assertEquals(listOf(0), assignment.leftIndices)
        assertEquals(listOf(1), assignment.rightIndices)
        assertEquals("功率", assignment.rightAxisLabel)
        assertEquals("W", assignment.rightAxisUnit)

        val legends = Rm4ChartSemantics.legendItems(block, block.series)
        assertEquals("电流（A）", legends[0].label)
        assertEquals("功率（W）", legends[1].label)
        assertEquals("right", legends[1].axis)
        assertEquals("solid", Rm4ChartSemantics.lineStyleFor(block.series[0], 0))
        assertEquals("dashed", Rm4ChartSemantics.lineStyleFor(block.series[1], 1))

        val auto = block.copy(
            series = listOf(
                Rm4Series(name = "R", unit = "Ω", values = listOf(1.0)),
                Rm4Series(name = "T", unit = "℃", axis = "auto", values = listOf(20.0)),
            ),
            yUnit = "Ω",
            y2Unit = "℃",
        )
        val autoAssignment = Rm4ChartSemantics.axisAssignment(auto)
        assertEquals(listOf(1), autoAssignment.rightIndices)
        assertEquals("电阻（Ω）", Rm4ChartSemantics.legendItems(auto, auto.series)[0].label)
    }

    @Test
    fun `protocol accepts generic stages and rejects bad stage or axis input`() {
        val valid = Rm4RichProtocol.parse(
            """```rm4-ui
            {"version":1,"blocks":[
              {"type":"stages","title":"通用阶段","items":[
                {"type":"stage","title":"阶段一","text":"初始状态","items":[
                  {"type":"math","text":"a^2+b^2=c^2"},
                  {"type":"svg","svg":"<svg viewBox='0 0 10 10'><circle cx='5' cy='5' r='3'/></svg>"}
                ]},
                {"type":"stage","title":"阶段二","text":"完成状态","items":[{"type":"chart","kind":"bar","values":[1,2]}]}
              ]}
            ]}
            ```""".trimIndent(),
        )
        assertTrue(valid.errors.toString(), valid.errors.isEmpty())
        assertTrue(valid.containsRichProtocol)
        val stages = valid.segments.filterIsInstance<Rm4RichSegment.Component>().single().document.blockOrThrow()
        assertEquals("stages", stages.normalizedType)
        assertEquals(2, stages.items.size)
        assertEquals("stage", stages.items[0].normalizedType)

        val tooFew = Rm4RichProtocol.parse(
            """```rm4-ui
            {"version":1,"blocks":[{"type":"stages","items":[{"type":"stage","title":"唯一","text":"x"}]}]}
            ```""".trimIndent(),
        )
        assertTrue(tooFew.segments.any { it is Rm4RichSegment.Invalid })

        val badAxis = Rm4RichProtocol.parse(
            """```rm4-ui
            {"version":1,"blocks":[{"type":"chart","kind":"line","series":[
              {"name":"A","values":[1,2],"axis":"right"},
              {"name":"B","values":[2,3],"axis":"diagonal"}
            ]}]}
            ```""".trimIndent(),
        )
        assertTrue(badAxis.segments.any { it is Rm4RichSegment.Invalid })
    }

    private fun Rm4RichDocument.blockOrThrow(): Rm4RichBlock = blocks.first()

    @Test
    fun `ordinary markdown with table and json preserves code block and avoids rich protocol flag`() {
        val markdown = """
            普通说明：

            | 名称 | 数量 |
            | --- | --- |
            | 铅笔 | 4 |

            示例 JSON 配置：

            ```json
            {"blocks":[{"name":"demo","enabled":true}]}
            ```

            结尾说明。
        """.trimIndent()
        val prepared = Rm4NativeRichMedia.prepare(markdown)
        assertFalse(prepared.result.containsRichProtocol)
        assertFalse(prepared.pending)
        assertTrue(prepared.result.segments.any { it is Rm4RichSegment.Component })
        val markdownText = prepared.result.segments.filterIsInstance<Rm4RichSegment.Markdown>().joinToString("\n") { it.text }
        assertTrue("普通 JSON 示例不能被当作技术日志折叠", markdownText.contains("\"blocks\":[{\"name\":\"demo\""))
        assertTrue(markdownText.contains("结尾说明"))
    }

    @Test
    fun `reading progress scenario computes locally without science_compute`() {
        val content = """
            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"science_calc","id":"reading-calc","group":"reading","title":"阅读进度本地计算","expression":"进度","variables":[
                {"name":"total","label":"总章数","default":2446,"min":1,"max":10000,"step":1},
                {"name":"read","label":"已读章数","default":1195,"min":0,"max":10000,"step":1},
                {"name":"perDay","label":"每天章数","default":30,"min":1,"max":500,"step":1}
              ],"dependencies":{"remaining":"total - read","percent":"read / total * 100","days":"ceil(remaining / perDay)"},"outputs":[
                {"name":"剩余章数","expression":"remaining","digits":0},
                {"name":"完成比例","expression":"percent","unit":"%","digits":1},
                {"name":"预计天数","expression":"days","digits":0}
              ]},
              {"type":"chart","id":"reading-progress","kind":"ring_progress","title":"全书进度","completed":1195,"total":2446,"unit":"章"}
            ]}
            ```
        """.trimIndent()
        val prepared = Rm4NativeRichMedia.prepare(content)
        val blocks = prepared.result.segments.filterIsInstance<Rm4RichSegment.Component>().flatMap { it.document.blocks }
        val calc = blocks.first { it.normalizedType == "science_calc" }
        assertTrue(calc.outputs.isNotEmpty())
        val env = calc.variables.associate { it.name to it.default }
        val resolved = Rm4ScienceEngine.resolveVariablesDetailed(env, calc.dependencies)
        assertEquals(1251.0, resolved["remaining"] ?: 0.0, 1e-9)
        assertEquals(42.0, resolved["days"] ?: 0.0, 1e-9)
        val progress = Rm4ChartData.resolveProgress(blocks.first { it.kind == "ring_progress" })
        assertTrue("progress error=${progress.error}", progress.error.isBlank())
        assertEquals(1195.0, progress.completed, 1e-9)
        assertEquals(1251.0, progress.remaining, 1e-9)
        assertEquals("48.9%", Rm4DisplayFormat.percent(progress.percent, 1))
        assertEquals("1251", Rm4DisplayFormat.number(progress.remaining, 4))
        assertEquals("42", Rm4DisplayFormat.number(resolved["days"] ?: 0.0, 4))
    }
}