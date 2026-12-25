package me.rerere.rikkahub.ui.components.rm4

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.data.ai.rm4.Rm4DisplayMode
import me.rerere.rikkahub.data.ai.rm4.Rm4NativeRichMedia
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 原生智能富媒体验收（无工具纯文本模型链路）：
 * 输入模拟一个 `abilities = emptyList()`、无 Function Calling 的普通文本模型回复：
 * - 标准 ```rm4-ui 中 science_calc 省略 outputs，由本地求值器自动补全并计算；
 * - 普通 Markdown 表格含行内公式、Mermaid 流程图、展示公式与键值数据卡片自动原生渲染；
 * - 协议错误或 JSON 不会暴露给用户，普通文本仍可连续阅读。
 */
/**
 * 与真实 RouteActivity 对齐的富媒体测试宿主：统一提供设置、导航与 Toast 上下文，
 * 避免普通 Markdown 代码块/公式等组件因缺少 CompositionLocal 在仪器化测试中失败。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RichMediaTestHost(
    settings: Settings,
    colorScheme: androidx.compose.material3.ColorScheme = lightColorScheme(),
    dark: Boolean = false,
    language: Rm4UiLanguage = Rm4UiLanguage.ZH,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalSettings provides settings,
        LocalNavController provides remember { Navigator(mutableListOf()) },
        LocalToaster provides rememberToasterState(),
        LocalDarkMode provides dark,
        LocalRm4UiLanguage provides language,
    ) {
        MaterialExpressiveTheme(colorScheme = colorScheme) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                content = content,
            )
        }
    }
}

@RunWith(AndroidJUnit4::class)
class Rm4NativeRichMediaAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private fun saveScreenshot(name: String, tag: String = "rm4-native-root") {
        compose.waitForIdle()
        val image = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "rm4-screens").also { it.mkdirs() }
        val file = File(dir, name)
        FileOutputStream(file).use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output) }
        assertTrue("screenshot not saved: ${file.absolutePath}", file.isFile && file.length() > 0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RikkaM-RM4")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    image.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
        }
    }

    private fun assertChartHasColor(tag: String, hex: String, minPixels: Int = 40) {
        compose.waitForIdle()
        val digits = hex.removePrefix("#")
        val tr = digits.substring(0, 2).toInt(16)
        val tg = digits.substring(2, 4).toInt(16)
        val tb = digits.substring(4, 6).toInt(16)
        val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        var matched = 0
        for (y in 0 until pixels.height step 2) {
            for (x in 0 until pixels.width step 2) {
                val c = pixels[x, y]
                val r = (c.red * 255f).toInt()
                val g = (c.green * 255f).toInt()
                val b = (c.blue * 255f).toInt()
                if (kotlin.math.abs(r - tr) <= 12 && kotlin.math.abs(g - tg) <= 12 && kotlin.math.abs(b - tb) <= 12) {
                    matched++
                }
            }
        }
        assertTrue("chart $tag missing color $hex, matched=$matched", matched >= minPixels)
    }

    /**
     * 将目标节点滚动到测试视口中心再做像素采样/截图。
     * performScrollTo 只保证节点进入视口，可能把绘制区域留在底部系统导航栏 scrim 下，
     * 导致真实颜色被合成遮罩洗淡；居中后采样的是未被系统栏覆盖的真实绘制像素。
     */
    private fun scrollNodeIntoCenter(tag: String) {
        val rootSelector = compose.onNodeWithTag("rm4-native-root")
        repeat(2) {
            compose.waitForIdle()
            val root = rootSelector.fetchSemanticsNode().boundsInRoot
            val target = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val delta = (target.top + target.bottom) / 2f - (root.top + root.bottom) / 2f
            if (kotlin.math.abs(delta) >= 2f) {
                rootSelector.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(0f, delta) }
                compose.waitForIdle()
            }
        }
        val root = rootSelector.fetchSemanticsNode().boundsInRoot
        val target = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val center = (target.top + target.bottom) / 2f
        val height = root.bottom - root.top
        assertTrue(
            "chart $tag center $center not in safe capture band ${root.top + height * 0.15f}..${root.bottom - height * 0.2f}",
            center >= root.top + height * 0.15f && center <= root.bottom - height * 0.2f,
        )
    }

    private fun waitForSciencePlot() {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasContentDescription("科学绘图 function：", substring = true)).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("采样计算中", substring = true).fetchSemanticsNodes().isEmpty()
        }
        assertTrue(
            compose.onAllNodesWithText("left the composition", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty(),
        )
    }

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
    fun platformXmlParserAcceptsStaticSvgAndRejectsExternalEntities() {
        val sanitizer = me.rerere.rikkahub.data.ai.rm4.Rm4SvgSanitizer
        assertTrue(sanitizer.sanitize("<svg><circle r='2'/></svg>")?.contains("circle") == true)
        assertTrue(sanitizer.sanitize("""<!DOCTYPE svg SYSTEM "https://example.invalid"><svg/>""") == null)
        assertTrue(sanitizer.sanitize("<svg>" + "<g>".repeat(200) + "</g>".repeat(200) + "</svg>") == null)
    }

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
            RichMediaTestHost(settings = settings) {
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
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("本地自动计算").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("本地自动计算").assertExists()
        // `3` 必须来自本地 science_calc 求值，且不是用户/模型工具调用结果。
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("I = 3", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("I = 3", substring = true).assertExists()
        waitForSciencePlot()
        compose.onNodeWithText("输入 12 V", substring = true).assertExists()
        compose.onNodeWithText("输入电压", substring = true).assertExists()
        compose.onNodeWithContentDescription("电阻：4 Ω", substring = true).assertExists()
        // 同组计算和绘图共享同一份参数，不允许重复滑块；协议 JSON 不暴露给用户。
        assertEquals(
            1,
            compose.onAllNodes(hasContentDescription("电阻：", substring = true)).fetchSemanticsNodes().size,
        )
        assertTrue(compose.onAllNodesWithText("\"blocks\"", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("\"version\"", substring = true).fetchSemanticsNodes().isEmpty())
        saveScreenshot("rm4-native-410-plain-model-top.png")

        // 修改共享参数后，本地计算结果立即联动更新，且仍只有一个电阻滑块。
        compose.onNodeWithContentDescription("电阻：4 Ω", substring = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("I = 1.5", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("电阻：8 Ω", substring = true).assertExists()
        assertEquals(
            1,
            compose.onAllNodes(hasContentDescription("电阻：", substring = true)).fetchSemanticsNodes().size,
        )
        waitForSciencePlot()
        compose.onNodeWithText("I = 1.5", substring = true).performScrollTo()
        saveScreenshot("rm4-native-410-parameter-linked.png")
        compose.onNodeWithText("恢复默认").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("I = 3", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // 流程图/表格/数据卡片来自同一份普通 Markdown 回复，滚动到对应位置留截图证据。
        waitForSciencePlot()
        // Markdown 数学表格：滚到表头确认表头/数据行/公式单元格都在实际视口内，并单独留证。
        compose.onNodeWithText("物理量").performScrollTo().assertExists()
        compose.onNodeWithText("电流").assertExists()
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-table-formula.png")
        compose.onNodeWithText("结果").performScrollTo().assertExists()
        compose.onNodeWithText("输入 12 V", substring = true).assertExists()
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-flow-table.png")
        // 模拟真机滚动，确保表格/流程图/卡片在同一富媒体文档内连续滚动不崩溃。
        compose.onNodeWithText("本地自动计算").performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    @Test
    fun mixedSubjectsEnglishStreamingWeakModelAndMarkdownFallbackRenderInChat() {
        val partial = """
            Reading notes / 阅读示例

            A 12 V supply across a 4 Ω resistor gives 3 A.

            ```rm4-ui
            {"version":1,"title":"Circuit","blocks":[{"type":"science_calc","id":"calc-en","group":"circuit","expression":"I = \\frac{U}{R}","variables":[
        """.trimIndent()
        val finalContent = """
            Reading notes / 阅读示例

            A 12 V supply across a 4 Ω resistor gives 3 A.

            $$
            E = mc^2 \label{eq-energy}
            $$

            ```rm4-ui
            {"title":"Mixed subjects","blocks":[
              {"type":"science_calc","id":"calc-en","group":"circuit","expression":"I = \\frac{U}{R}","variables":[
                {"name":"U","label":"Voltage","unit":"V","min":1,"max":24,"default":12,"step":1},
                {"name":"R","label":"Resistance","unit":"Ω","min":1,"max":20,"default":4,"step":1}
              ],},
              {"type":"science_plot","id":"plot-en","group":"circuit","kind":"function","expression":"x/R","parameters":[
                {"name":"R","label":"Resistance","unit":"Ω","min":1,"max":20,"default":4,"step":1}
              ],"xMin":0,"xMax":24,"xLabel":"Voltage","xUnit":"V","yLabel":"Current","yUnit":"A"},
              {"type":"chemistry","id":"chem","text":"2H2 + O2 -> 2H2O"},
              {"type":"chart","id":"lab-chart","kind":"bar","title":"Lab results","labels":["A","B"],"values":[1.2,3.4],
               "xLabel":"Group","yLabel":"Score","yUnit":"pts"},
              {"type":"table","id":"budget","title":"Monthly budget","columns":["Item","Cost"],"rows":[["Books","20"],["Lab","30"]]},
            ],}
            ```

            ```python
            def power(voltage, current):
                return voltage * current
            ```

            - Voltage: 12 V
            - Current: 3 A
            - Efficiency: 92 %
        """.trimIndent()
        val contentState = mutableStateOf(partial)
        val streamingState = mutableStateOf(true)
        val settings = Settings(displaySetting = DisplaySetting(enableRichUi = true))
        compose.setContent {
            RichMediaTestHost(settings = settings, language = Rm4UiLanguage.EN) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .testTag("rm4-native-root")
                        .verticalScroll(rememberScrollState()),
                ) {
                    Rm4MessageContent(
                        content = contentState.value,
                        streaming = streamingState.value,
                        displayMode = Rm4DisplayMode.COMFORTABLE,
                    )
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText("Reading notes / 阅读示例", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Generating interactive content", substring = true).performScrollTo().assertExists()
        assertTrue(compose.onAllNodesWithText("正在生成", substring = true).fetchSemanticsNodes().isEmpty())
        // 英文界面不得再混入中文操作标签。
        listOf("恢复默认", "复制结果", "技术详情", "局部放大").forEach { chineseLabel ->
            assertTrue(
                "English UI leaked Chinese label: $chineseLabel",
                compose.onAllNodesWithText(chineseLabel, substring = true).fetchSemanticsNodes().isEmpty(),
            )
        }
        assertTrue(compose.onAllNodesWithText("\"blocks\"", substring = true).fetchSemanticsNodes().isEmpty())
        saveScreenshot("rm4-native-410-streaming-pending.png")

        compose.runOnIdle {
            contentState.value = finalContent
            streamingState.value = false
        }
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("I = 3", substring = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasContentDescription("通用图表 bar", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        waitForSciencePlot()
        // 纯文本模型 + 弱模型缺 version/尾逗号仍可渲染；英文与多学科内容共用同一管线。
        compose.onNodeWithText("I = 3", substring = true).performScrollTo().assertExists()
        compose.onNodeWithContentDescription("化学式：", substring = true).performScrollTo().assertExists()
        compose.onNodeWithContentDescription("通用图表 bar", substring = true).performScrollTo().assertExists()
        compose.onNodeWithContentDescription("纵轴 Score（pts）", substring = true).assertExists()
        assertEquals(
            1,
            compose.onAllNodes(hasContentDescription("Resistance：", substring = true)).fetchSemanticsNodes().size,
        )
        assertTrue(compose.onAllNodesWithText("\"blocks\"", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("\"parameters\"", substring = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Reset defaults", substring = true).performScrollTo().assertExists()
        val zoomButtons = compose.onAllNodesWithText("Zoom in", substring = true).fetchSemanticsNodes()
        assertTrue("expected localized Zoom in control in English message", zoomButtons.isNotEmpty())
        compose.onAllNodesWithText("Zoom in", substring = true)[0].performScrollTo().assertExists()
        compose.onNodeWithText("Reading notes / 阅读示例", substring = true).performScrollTo()
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-english-subjects-top.png")
        compose.onNodeWithContentDescription("通用图表 bar", substring = true).performScrollTo()
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-english-chart.png")
        compose.onNodeWithText("Books").performScrollTo().assertExists()
        compose.waitForIdle()
    }

    @Test
    fun nativeRichMediaAdaptsToFoldableTabletLandscapeAndDoubleFontScale() {
        val layoutContent = """
            由欧姆定律可知，12 V 电压加在 4 Ω 电阻两端时电流为 3 A。

            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"science_calc","id":"layout-calc","group":"layout","title":"欧姆定律联动","expression":"I = \\frac{U}{R}","variables":[
                {"name":"U","label":"电压","unit":"V","min":1,"max":24,"default":12,"step":1},
                {"name":"R","label":"电阻","unit":"Ω","min":1,"max":20,"default":4,"step":1}
              ]},
              {"type":"science_plot","id":"layout-plot","group":"layout","kind":"function","expression":"x/R","parameters":[
                {"name":"R","min":1,"max":20,"default":4,"step":1}
              ],"xMin":0,"xMax":24,"xLabel":"电压","xUnit":"V","yLabel":"电流","yUnit":"A"}
            ]}
            ```
        """.trimIndent()
        val densityState = mutableFloatStateOf(0.72f)
        val fontScaleState = mutableFloatStateOf(1f)
        val darkState = mutableStateOf(true)
        val heightState = mutableFloatStateOf(520f)
        val scrollState = ScrollState(0)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(density = densityState.floatValue, fontScale = fontScaleState.floatValue),
            ) {
                RichMediaTestHost(
                    settings = Settings(displaySetting = DisplaySetting()),
                    colorScheme = if (darkState.value) darkColorScheme() else lightColorScheme(),
                    dark = darkState.value,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(heightState.floatValue.dp)
                                .testTag("rm4-native-layout-root")
                                .verticalScroll(scrollState),
                        ) {
                            Rm4MessageContent(content = layoutContent, displayMode = Rm4DisplayMode.COMFORTABLE)
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("I = 3", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        // 先等函数图真实采样完成，再开始各形态截图，避免折叠屏截图停留在“采样计算中”占位。
        waitForSciencePlot()
        // 折叠屏外屏宽度约 444dp，深色主题。
        val foldableWidth = compose.onNodeWithTag("rm4-native-layout-root").fetchSemanticsNode().size.width / densityState.floatValue
        assertTrue("expected foldable width 400..520dp, got $foldableWidth", foldableWidth in 400f..520f)
        compose.onNodeWithContentDescription("电阻：4 Ω", substring = true).performScrollTo().assertExists()
        compose.runOnIdle { scrollState.dispatchRawDelta(-scrollState.value.toFloat()) }
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-foldable-dark.png", "rm4-native-layout-root")

        // 平板宽度约 640dp，浅色主题。
        compose.runOnIdle {
            darkState.value = false
            densityState.floatValue = 0.5f
            heightState.floatValue = 480f
            scrollState.dispatchRawDelta(-scrollState.value.toFloat())
        }
        compose.waitForIdle()
        waitForSciencePlot()
        val tabletWidth = compose.onNodeWithTag("rm4-native-layout-root").fetchSemanticsNode().size.width / densityState.floatValue
        assertTrue("expected tablet width >= 600dp, got $tabletWidth", tabletWidth >= 600f)
        compose.onNodeWithText("I = 3", substring = true).performScrollTo().assertExists()
        compose.runOnIdle { scrollState.dispatchRawDelta(-scrollState.value.toFloat()) }
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-tablet-light.png", "rm4-native-layout-root")

        // 横屏：640dp × 320dp 宽屏约束（同一像素窗口用密度 0.5 与 320dp 容器高度构造）。
        compose.runOnIdle {
            heightState.floatValue = 320f
            scrollState.dispatchRawDelta(-scrollState.value.toFloat())
        }
        compose.waitForIdle()
        waitForSciencePlot()
        val landscapeWidth = compose.onNodeWithTag("rm4-native-layout-root").fetchSemanticsNode().size.width / densityState.floatValue
        val landscapeHeight = compose.onNodeWithTag("rm4-native-layout-root").fetchSemanticsNode().size.height / densityState.floatValue
        assertTrue("expected landscape 640x320dp, got ${landscapeWidth}x$landscapeHeight", landscapeWidth >= 600f && landscapeHeight in 300f..340f)
        compose.onNodeWithText("I = 3", substring = true).performScrollTo().assertExists()
        compose.runOnIdle { scrollState.dispatchRawDelta(-scrollState.value.toFloat()) }
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-landscape-light.png", "rm4-native-layout-root")

        // 200% 字号 + 普通手机宽度 + 深色。
        compose.runOnIdle {
            darkState.value = true
            densityState.floatValue = 1f
            fontScaleState.floatValue = 2f
            heightState.floatValue = 640f
            scrollState.dispatchRawDelta(-scrollState.value.toFloat())
        }
        compose.waitForIdle()
        waitForSciencePlot()
        compose.onNodeWithText("I = 3", substring = true).performScrollTo().assertExists()
        compose.onNodeWithContentDescription("电阻：", substring = true).assertExists()
        compose.runOnIdle { scrollState.dispatchRawDelta(-scrollState.value.toFloat()) }
        compose.waitForIdle()
        saveScreenshot("rm4-native-410-200font-dark.png", "rm4-native-layout-root")
        compose.onNodeWithContentDescription("科学绘图 function：x/R", substring = true).performScrollTo().assertExists()
    }
    @Test
    fun chartPaletteCustomColorsProgressAndCategoryAxisRenderNatively() {
        val content = """
            图表配色、进度与分类轴验收：

            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"chart","id":"pie-custom","kind":"pie","title":"预算构成","labels":["研发","市场","运营"],"values":[50,30,20],"colors":["#1D4ED8","#B91C1C","#047857"]},
              {"type":"chart","id":"donut-series","kind":"donut","title":"时间分配","series":[
                {"name":"阅读","values":[40],"color":"#1D4ED8"},
                {"name":"运动","values":[35],"color":"#B91C1C"},
                {"name":"睡眠","values":[25],"color":"#047857"}
              ]},
              {"type":"chart","id":"ring-progress","kind":"ring_progress","title":"项目完成度","completed":3,"total":4,"statusLabel":"进行中","unit":"项","colors":["#1D4ED8"]},
              {"type":"chart","id":"linear-progress","kind":"progress","title":"课程学习","completed":18,"total":24,"statusLabel":"接近完成","unit":"课时","colors":["#B45309"]},
              {"type":"chart","id":"cat-bar","kind":"bar","title":"月度销量","labels":["一月","二月","三月"],"values":[12,18,15],"yLabel":"销量","yUnit":"件","colors":["#6D28D9"]},
              {"type":"chart","id":"cat-line","kind":"line","title":"季度趋势","labels":["Q1","Q2","Q3"],"values":[2,4,3],"yLabel":"指数","colors":["#0E7490"]}
            ]}
            ```
        """.trimIndent()
        val settings = Settings(displaySetting = DisplaySetting(enableRichUi = true))
        compose.setContent {
            RichMediaTestHost(settings = settings) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .testTag("rm4-native-root")
                        .verticalScroll(rememberScrollState()),
                ) {
                    Rm4MessageContent(content = content, displayMode = Rm4DisplayMode.COMFORTABLE)
                    // 留出底部滚动余量，让最后一张图也能被居中对齐到安全采样区，而不是压在系统导航栏 scrim 下。
                    Spacer(Modifier.height(160.dp))
                }
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("项目完成度").fetchSemanticsNodes().isNotEmpty()
        }
        // 饼图/环形图多系列与模型颜色：实际像素中必须出现三种指定颜色，不能退化为单色圆。
        compose.onNodeWithTag("rm4-chart-pie-custom").performScrollTo().assertExists()
        scrollNodeIntoCenter("rm4-chart-pie-custom")
        assertChartHasColor("rm4-chart-pie-custom", "#1D4ED8")
        assertChartHasColor("rm4-chart-pie-custom", "#B91C1C")
        assertChartHasColor("rm4-chart-pie-custom", "#047857")
        saveScreenshot("rm4-native-410-chart-pie-colors.png")

        compose.onNodeWithTag("rm4-chart-donut-series").performScrollTo().assertExists()
        scrollNodeIntoCenter("rm4-chart-donut-series")
        assertChartHasColor("rm4-chart-donut-series", "#1D4ED8")
        assertChartHasColor("rm4-chart-donut-series", "#B91C1C")
        assertChartHasColor("rm4-chart-donut-series", "#047857")
        saveScreenshot("rm4-native-410-chart-donut-multiseries.png")

        // 环形/线性进度：本地计算中心百分比、已完成/剩余/总量/状态，不显示 COMPUTED 等内部状态。
        compose.onNodeWithContentDescription("环形进度 75%：已完成 3 项，剩余 1 项，总量 4 项，状态 进行中").performScrollTo().assertExists()
        compose.waitForIdle()
        scrollNodeIntoCenter("rm4-chart-ring-progress")
        assertChartHasColor("rm4-chart-ring-progress", "#1D4ED8", minPixels = 20)
        compose.onNodeWithContentDescription("进度条 75%：已完成 18 课时，剩余 6 课时，总量 24 课时，状态 接近完成").performScrollTo().assertExists()
        compose.waitForIdle()
        compose.onNodeWithTag("rm4-chart-linear-progress").performScrollTo().assertExists()
        compose.waitForIdle()
        scrollNodeIntoCenter("rm4-chart-linear-progress-bar")
        saveScreenshot("rm4-native-410-chart-progress.png")
        assertChartHasColor("rm4-chart-linear-progress-bar", "#B45309", minPixels = 20)
        assertTrue(compose.onAllNodesWithText("COMPUTED", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("采样计算中", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("\"blocks\"", substring = true).fetchSemanticsNodes().isEmpty())

        // 分类柱状图/折线图：显示真实分类标签，语义中不出现无意义数字横轴 x；支持模型指定颜色。
        compose.onNodeWithContentDescription("通用图表 bar", substring = true).performScrollTo()
        compose.waitForIdle()
        val barDesc = compose.onNodeWithContentDescription("通用图表 bar", substring = true)
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
        assertTrue(barDesc.contains("分类轴 类别"))
        assertTrue(barDesc.contains("一月"))
        assertFalse(barDesc.contains("横轴 x"))
        scrollNodeIntoCenter("rm4-chart-cat-bar")
        assertChartHasColor("rm4-chart-cat-bar", "#6D28D9")
        compose.onNodeWithTag("rm4-chart-cat-line").performScrollTo().assertExists()
        scrollNodeIntoCenter("rm4-chart-cat-line")
        assertChartHasColor("rm4-chart-cat-line", "#0E7490", minPixels = 20)
        saveScreenshot("rm4-native-410-chart-categorical.png")
    }

    @Test
    fun readingProgressDualAxisChartsAndFullscreenRenderInChat() {
        val content = """
            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"science_calc","id":"reading-calc-411","group":"reading-411","title":"阅读进度本地计算","variables":[
                {"name":"total","label":"总章数","default":2446,"min":1,"max":10000,"step":1},
                {"name":"read","label":"已读章数","default":1195,"min":0,"max":10000,"step":1},
                {"name":"perDay","label":"每天阅读","default":30,"min":1,"max":500,"step":1}
              ],"dependencies":{"remaining":"total - read","percent":"read / total * 100","days":"ceil(remaining / perDay)"},"outputs":[
                {"name":"剩余章数","expression":"remaining","unit":"章","digits":0},
                {"name":"完成比例","expression":"percent","unit":"%","digits":1},
                {"name":"预计天数","expression":"days","digits":0}
              ]},
              {"type":"chart","id":"reading-progress-411","kind":"ring_progress","title":"全书阅读进度","completed":1195,"total":2446,"unit":"章"},
              {"type":"chart","id":"ohm-dual-411","kind":"line","title":"电路响应双轴","labels":["1","2","3","4"],"yLabel":"电流","yUnit":"A","y2Label":"功率","y2Unit":"W","series":[
                {"name":"I","unit":"A","values":[1,2,3,4]},
                {"name":"P","unit":"W","axis":"right","values":[12,24,36,48],"style":"dashed"}
              ]}
            ]}
            ```
        """.trimIndent()
        compose.setContent {
            RichMediaTestHost(settings = Settings(displaySetting = DisplaySetting(enableRichUi = true))) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .testTag("rm4-native-root")
                        .verticalScroll(rememberScrollState()),
                ) {
                    Rm4MessageContent(content = content, displayMode = Rm4DisplayMode.COMFORTABLE)
                    Spacer(Modifier.height(180.dp))
                }
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithText("剩余章数 = 1251 章").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("完成比例 = 48.9%").assertExists()
        compose.onNodeWithText("预计天数 = 42").assertExists()
        assertTrue(compose.onAllNodesWithText("1.195E3", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("1.251E3", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("环形进度 48.9%", substring = true).assertExists()
        val ringDescription = compose.onNodeWithContentDescription("环形进度 48.9%", substring = true)
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
        assertTrue(ringDescription, ringDescription.contains("其余 1251 章") || ringDescription.contains("剩余 1251 章"))
        compose.waitForIdle()
        saveScreenshot("rm4-native-411-reading-progress.png")

        compose.onNodeWithText("电路响应双轴").performScrollTo().assertExists()
        val dualNode = compose.onNodeWithContentDescription("通用图表 line：电路响应双轴", substring = true)
        dualNode.assertExists()
        val dualDesc = dualNode.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")
        assertTrue(dualDesc, dualDesc.contains("右轴 功率（W）"))
        val leftLegend = compose.onNodeWithContentDescription("隐藏图例 电流（A）", substring = true)
        leftLegend.assertExists()
        leftLegend.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("显示图例 电流（A）", substring = true).assertExists()
        compose.onNodeWithContentDescription("显示图例 电流（A）", substring = true)
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("隐藏图例 电流（A）", substring = true).assertExists()
        compose.onAllNodesWithText("局部放大").onFirst().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("1.3×").assertExists()
        compose.onAllNodesWithText("重置视图").onFirst().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("1.3×").fetchSemanticsNodes().isEmpty())
        scrollNodeIntoCenter("rm4-chart-ohm-dual-411")
        saveScreenshot("rm4-native-411-dual-axis-chart.png")
        compose.onAllNodesWithText("全屏查看").onFirst().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("关闭").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithText("关闭").onFirst().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("\"blocks\"", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun genericStagesRenderNarrowScreenDarkThemeAndTwoHundredPercentFont() {
        val content = """
            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"stages","id":"stages-411","title":"阶段式学习：任意学科","items":[
                {"type":"stage","title":"概念阶段","text":"初始状态说明：先观察整体结构。","items":[
                  {"type":"math","id":"stage-eq","text":"y = f(x)"}
                ]},
                {"type":"stage","title":"应用阶段","text":"完成后状态：参数与图形同步变化。","items":[
                  {"type":"svg","svg":"<svg viewBox='0 0 120 60'><rect x='10' y='15' width='100' height='30' rx='6'/><circle cx='30' cy='30' r='8'/></svg>"},
                  {"type":"chart","id":"stage-chart-411","kind":"bar","title":"阶段结果","labels":["甲","乙","丙"],"values":[3,6,4],"yLabel":"数量","yUnit":"项"}
                ]}
              ]}
            ]}
            ```
        """.trimIndent()
        val fontScale = mutableFloatStateOf(1f)
        val scrollState = ScrollState(0)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale.floatValue)) {
                RichMediaTestHost(
                    settings = Settings(displaySetting = DisplaySetting(enableRichUi = true)),
                    colorScheme = darkColorScheme(),
                    dark = true,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Column(
                            Modifier
                                .width(320.dp)
                                .height(620.dp)
                                .testTag("rm4-native-411-root")
                                .verticalScroll(scrollState),
                        ) {
                            Rm4MessageContent(content = content, displayMode = Rm4DisplayMode.COMFORTABLE)
                            Spacer(Modifier.height(120.dp))
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("阶段式学习：任意学科").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("初始状态说明", substring = true).assertExists()
        compose.onNodeWithContentDescription("阶段 1：概念阶段", substring = true).assertExists()
        saveScreenshot("rm4-native-411-stages-320dp-dark.png", "rm4-native-411-root")
        compose.onNodeWithContentDescription("阶段 2：应用阶段", substring = true)
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("完成后状态", substring = true).assertExists()
        compose.onNodeWithContentDescription("通用图表 bar：阶段结果", substring = true).assertExists()
        saveScreenshot("rm4-native-411-stages-stage2-320dp.png", "rm4-native-411-root")
        compose.runOnIdle {
            fontScale.floatValue = 2f
            scrollState.dispatchRawDelta(-scrollState.value.toFloat())
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("阶段 1：概念阶段", substring = true).assertExists()
        compose.onNodeWithContentDescription("阶段 2：应用阶段", substring = true).assertExists()
        val widthDp = compose.onNodeWithTag("rm4-native-411-root").fetchSemanticsNode().size.width
        assertTrue("narrow viewport should remain 320px at density 1, got $widthDp", widthDp == 320)
        saveScreenshot("rm4-native-411-narrow-200font-dark.png", "rm4-native-411-root")
    }

}
