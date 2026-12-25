package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4RichUiPromptTest {
    @Test
    fun `prompt teaches versioned protocol components and restraint rules`() {
        val prompt = Rm4RichUiPrompt.build()
        assertTrue(prompt.contains("```rm4-ui"))
        assertTrue(prompt.contains("\"version\":1"))
        for (component in listOf(
            "function_plot", "circuit", "waveform", "simulator", "quiz",
            "chart", "sources", "svg", "writing", "details",
        )) {
            assertTrue("missing component $component", prompt.contains(component))
        }
        assertTrue(prompt.contains("简单问答"))
        assertTrue(prompt.contains("不要用付费生图模型猜测"))
        assertTrue(prompt.contains("一次回复最多 3 个交互组件"))
        assertTrue(prompt.contains("\\begin{aligned}"))
        assertTrue(prompt.contains("\\begin{cases}"))
        // 4.0.2：按知识点分组共享参数、图表轴标题/单位、技术信息折叠与全学科适用。
        assertTrue(prompt.contains("group"))
        assertTrue(prompt.contains("xLabel"))
        assertTrue(prompt.contains("yUnit"))
        assertTrue(prompt.contains("技术详情"))
        assertTrue(prompt.contains("数学、物理、化学、电气、计算机、经济"))
    }

    @Test
    fun `prompt is stable for prefix caching`() {
        assertTrue(Rm4RichUiPrompt.build() == Rm4RichUiPrompt.build())
        assertFalse(Rm4RichUiPrompt.build().isBlank())
    }
}