package me.rerere.rikkahub.ui.components.rm4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.data.ai.rm4.Rm4NativeRichMedia
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 原生智能富媒体验收（无工具纯文本模型链路）：
 * 输入模拟一个 `abilities = emptyList()`、无 Function Calling 的普通文本模型回复：
 * - 标准 ```rm4-ui 中 science_calc 省略 outputs，由本地求值器自动补全并计算；
 * - 普通 Markdown 表格含行内公式、Mermaid 流程图、展示公式与键值数据卡片自动原生渲染；
 * - 协议错误或 JSON 不会暴露给用户，普通文本仍可连续阅读。
 */
@RunWith(AndroidJUnit4::class)
class Rm4NativeRichMediaAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private val toolDisabledModelPromise = """
        纯文本模型输出（工具调用已关闭，abilities 为空）：
        由欧姆定律可知，12 V 电压加在 4 Ω 电阻两端时电流为 3 A。

        | 物理量 | 公式 |
        | --- | --- |
        | 电流 | ${'$'}I = U/R${'$'} |
        | 电压 | ${'$'}U = IR${'$'} |

        ```rm4-ui
        {"version":1,"title":"欧姆定律","blocks":[
          {"type":"science_calc","id":"ohm","group":"ohm","title":"本地自动计算","expression":"I = \\frac{U}{R}","variables":[
            {"name":"U","label":"电压","unit":"V","min":1,"max":24,"default":12,"step":1},
            {"name":"R","label":"电阻","unit":"Ω","min":1,"max":20,"default":4,"step":1}
          ]},
          {"type":"science_plot","id":"ohm-plot","group":"ohm","title":"电流随电压变化","kind":"function","expression":"x/R","parameters":[
            {"name":"R","min":1,"max":20,"default":4,"step":1}
          ],"xMin":0,"xMax":24,"xLabel":"电压","xUnit":"V","yLabel":"电流","yUnit":"A"}
        ]}
        ```

        ```mermaid
        flowchart TD
            A[输入 12 V] --> B[电阻 4 Ω]
            B --> C[输出 3 A]
        ```

        - 输入电压：12 V
        - 电阻：4 Ω
        - 结果：3 A
    """.trimIndent()

    @Test
    fun toolDisabledPlainTextModelRendersNativeRichMediaAndLocalCalculation() {
        val assistant = Assistant(name = "纯文本模型", systemPrompt = "普通助手")
        val plainTextModel = Model(
            modelId = "plain-text-model",
            displayName = "纯文本模型",
            type = ModelType.CHAT,
            abilities = emptyList(),
        )
        assertTrue("验收模型必须完全关闭工具能力", plainTextModel.abilities.isEmpty())
        assertTrue(assistant.systemPrompt.isNotBlank())
        val prepared = Rm4NativeRichMedia.prepare(toolDisabledModelPromise)
        assertTrue(prepared.result.segments.any { it is Rm4RichSegment.Component })
        assertFalse(prepared.pending)
        val blocks = prepared.result.segments.filterIsInstance<Rm4RichSegment.Component>().flatMap { it.document.blocks }
        assertTrue(blocks.any { it.normalizedType == "science_calc" && it.outputs.isNotEmpty() })
        assertTrue(blocks.any { it.normalizedType == "table" })
        assertTrue(blocks.any { it.normalizedType == "flow" })
        assertTrue(blocks.any { it.normalizedType == "data_card" })

        val settings = Settings(displaySetting = DisplaySetting(enableRichUi = true))
        compose.setContent {
            CompositionLocalProvider(LocalSettings provides settings) {
                MaterialExpressiveTheme(colorScheme = lightColorScheme()) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .testTag("rm4-native-root")
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Rm4MessageContent(
                                content = toolDisabledModelPromise,
                                displayMode = me.rerere.rikkahub.data.ai.rm4.Rm4DisplayMode.COMFORTABLE,
                            )
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("本地自动计算").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("本地自动计算").assertExists()
        // `3` 必须来自本地 science_calc 求值，且不是用户/模型工具调用结果。
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("I = 3", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("I = 3", substring = true).assertExists()
        compose.onNodeWithText("输入 12 V", substring = true).assertExists()
        compose.onNodeWithText("输入电压", substring = true).assertExists()
        compose.onNodeWithContentDescription("电阻：4 Ω", substring = true).assertExists()
        // 模拟真机滚动，确保表格/流程图/卡片在同一富媒体文档内连续滚动不崩溃。
        compose.onNodeWithText("本地自动计算").performTouchInput { swipeUp() }
        compose.waitForIdle()
    }
}
