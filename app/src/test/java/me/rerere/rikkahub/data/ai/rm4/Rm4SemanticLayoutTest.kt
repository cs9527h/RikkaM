package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4SemanticLayoutTest {
    private fun variable(name: String, label: String, unit: String = "") = Rm4ScienceVariable(
        name = name, label = label, unit = unit, min = 0.0, max = 10.0, default = 2.0, step = 0.5,
    )

    private fun parameter(name: String, default: Double = 1.0) = Rm4Parameter(
        name = name, default = default, min = -5.0, max = 5.0, step = 0.1,
    )

    @Test
    fun displayModesScaleDensityAndDefaultIsComfortable() {
        val concise = Rm4DisplayMode.CONCISE.metrics
        val comfortable = Rm4DisplayMode.COMFORTABLE.metrics
        val professional = Rm4DisplayMode.PROFESSIONAL.metrics
        assertTrue(concise.chartHeightDp < comfortable.chartHeightDp)
        assertTrue(comfortable.chartHeightDp < professional.chartHeightDp)
        assertTrue(concise.visiblePrimaryParameters <= comfortable.visiblePrimaryParameters)
        assertTrue(comfortable.visiblePrimaryParameters < professional.visiblePrimaryParameters)
        assertFalse(comfortable.showInlineStatus)
        assertTrue(professional.showInlineStatus)
        assertTrue(professional.showBlockMeta)
        // 三种模式在图表网格、结果层级/列数和描述上必须有真实差异，而不是仅换高度。
        assertTrue(concise.chartGridAlpha < comfortable.chartGridAlpha)
        assertTrue(comfortable.chartGridAlpha < professional.chartGridAlpha)
        assertTrue(concise.resultPrimarySizeSp < comfortable.resultPrimarySizeSp)
        assertTrue(professional.maxResultColumns > comfortable.maxResultColumns)
        assertTrue(professional.showResultDescriptions)
        assertFalse(comfortable.showResultDescriptions)
        assertEquals(Rm4DisplayMode.COMFORTABLE, Rm4DisplayMode.entries.first { it.name == "COMFORTABLE" })
    }

    @Test
    fun explicitGroupMergesSharedParametersAndRemovesDuplicateBlocks() {
        val calc = Rm4RichBlock(
            type = "science_calc",
            title = "欧姆定律联动",
            group = "ohms-law",
            variables = listOf(variable("R", "电阻", "Ω"), variable("I", "电流", "A")),
        )
        val plot = Rm4RichBlock(
            type = "science_plot",
            title = "欧姆定律联动",
            group = "ohms-law",
            parameters = listOf(parameter("R", 2.0), parameter("I", 1.0)),
            plotExpressions = listOf("R * I"),
        )
        val duplicate = calc.copy(title = "欧姆定律联动")
        val result = Rm4SemanticLayout.organizeBlocks(listOf(calc, plot, duplicate))
        assertEquals(1, result.groups.size)
        val group = result.groups.single()
        assertFalse(group.inferred)
        assertEquals("欧姆定律联动", group.title)
        assertEquals(2, group.blocks.size)
        assertEquals(2, group.controls.size)
        assertTrue(group.shared)
        assertEquals(1, group.removedDuplicates)
        assertEquals(1, result.removedDuplicates)
        assertTrue(result.mergedParameters >= 2)
        assertEquals(setOf("R", "I"), group.controls.map { it.name }.toSet())
    }

    @Test
    fun adjacentInteractiveBlocksWithSharedParametersAreAutoGrouped() {
        val calc = Rm4RichBlock(
            type = "science_calc",
            title = "能量转换",
            variables = listOf(variable("m", "质量", "kg"), variable("v", "速度", "m/s")),
        )
        val plot = Rm4RichBlock(
            type = "science_plot",
            title = "能量转换",
            parameters = listOf(parameter("m", 2.0), parameter("v", 3.0)),
            plotExpressions = listOf("0.5 * m * v * v"),
        )
        val unrelated = Rm4RichBlock(
            type = "science_plot",
            title = "不同知识点",
            parameters = listOf(parameter("pH", 7.0)),
            plotExpressions = listOf("pH"),
        )
        val result = Rm4SemanticLayout.organizeBlocks(listOf(calc, plot, unrelated))
        assertEquals(2, result.groups.size)
        assertTrue(result.groups[0].inferred)
        assertTrue(result.groups[0].shared)
        assertEquals(2, result.groups[0].blocks.size)
        assertEquals(2, result.groups[0].controls.size)
        assertEquals("不同知识点", result.groups[1].title)
    }

    @Test
    fun technicalBlocksAreMovedOutOfNormalGroups() {
        val status = Rm4RichBlock(type = "tool_status", title = "计算日志", text = "后台采样 200 点")
        val debug = Rm4RichBlock(type = "chart", kind = "json", role = "debug", text = "{\"a\":1}")
        val normal = Rm4RichBlock(type = "science_plot", title = "分布", expression = "normal_cdf(x, 0, 1)")
        val result = Rm4SemanticLayout.organizeBlocks(listOf(status, debug, normal))
        assertEquals(listOf("分布"), result.groups.map { it.title })
        assertEquals(2, result.technicalBlocks.size)
    }

    @Test
    fun technicalMarkdownIsMovedToDetailsWithoutDroppingProse() {
        val markdown = """
            当电阻增大时，电流减小。

            ```json
            {"blocks":[{"type":"science_plot"}]}
            ```

            计算状态：已完成 200 点采样。
            后台本地确定性采样 200 点。
            这一句是正常结论，必须保留。
        """.trimIndent()
        val split = Rm4SemanticLayout.splitTechnicalMarkdown(markdown)
        assertTrue(split.cleanMarkdown.contains("当电阻增大时，电流减小。"))
        assertTrue(split.cleanMarkdown.contains("这一句是正常结论，必须保留。"))
        assertFalse(split.cleanMarkdown.contains("\"blocks\""))
        assertFalse(split.cleanMarkdown.contains("后台本地确定性采样"))
        assertFalse(split.cleanMarkdown.contains("计算状态："))
        assertTrue(split.hiddenSections.any { it.contains("计算状态") })
        assertTrue(split.hiddenSections.any { it.contains("后台本地确定性采样") })
    }

    @Test
    fun nonTechnicalCodeFenceIsPreservedForProgrammingQuestions() {
        val markdown = "示例代码：\n```kotlin\nval x = 1\n```\n解释：输出为 1。"
        val split = Rm4SemanticLayout.splitTechnicalMarkdown(markdown)
        assertTrue(split.cleanMarkdown.contains("val x = 1"))
        assertTrue(split.cleanMarkdown.contains("解释：输出为 1。"))
        assertTrue(split.hiddenSections.isEmpty())
    }

    @Test
    fun rawProtocolJsonLineIsHidden() {
        val markdown = "结论：随温度升高电阻增大。\n{\"version\":1,\"type\":\"science_plot\",\"blocks\":[]}"
        val split = Rm4SemanticLayout.splitTechnicalMarkdown(markdown)
        assertEquals("结论：随温度升高电阻增大。", split.cleanMarkdown)
        assertTrue(split.hiddenSections.single().contains("\"blocks\""))
    }
    @Test
    fun nestedCalcPlotMatchingStandalonePlotIsDeduplicated() {
        val calc = Rm4RichBlock(
            type = "science_calc",
            title = "欧姆定律联动",
            group = "ohms",
            variables = listOf(variable("I", "电流", "A")),
            plotExpressions = listOf("I * x"),
            xMin = 0.0,
            xMax = 5.0,
        )
        val plot = Rm4RichBlock(
            type = "science_plot",
            title = "欧姆定律联动",
            group = "ohms",
            kind = "function",
            expression = "I * x",
            parameters = listOf(parameter("I", 2.0)),
            xMin = 0.0,
            xMax = 5.0,
        )
        val group = Rm4SemanticLayout.organizeBlocks(listOf(calc, plot)).groups.single()
        assertTrue(group.blocks.first { it.type == "science_calc" }.plotExpressions.isEmpty())
        assertEquals(1, group.removedDuplicates)
        assertEquals("I * x", group.blocks.first { it.type == "science_plot" }.expression)
    }
}
