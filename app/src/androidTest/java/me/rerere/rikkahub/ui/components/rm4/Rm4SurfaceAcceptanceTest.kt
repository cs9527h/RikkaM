package me.rerere.rikkahub.ui.components.rm4

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM4 组件真实渲染验收：浅/深色 × 100%/200% 字号矩阵、长公式全屏、画布语义与协议组件共存。
 * 注意：此测试验证模拟器上的真实 Compose 渲染与语义，不等同于真机人工截图审批。
 */
@RunWith(AndroidJUnit4::class)
class Rm4SurfaceAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private val richJson = """
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"heading","kind":"h2","text":"RM4 科学工作台验收"},
          {"type":"math","id":"eq-1","title":"长公式横向滚动与全屏","text":"\\int_{-\\infty}^{\\infty} e^{-x^{2}} dx = \\sqrt{\\pi} + a+b+c+d+e+f+g+h+i+j+k+l+m+n+o+p+q+r+s+t+u+v+w+x+y+z"},
          {"type":"science_calc","id":"calc-1","text":"联动计算","variables":[{"name":"a","default":2,"min":0,"max":10,"step":1,"label":"系数 a"},{"name":"b","default":3,"min":0,"max":10,"step":1,"label":"系数 b"}],"outputs":[{"name":"P","expression":"a*b+2^2","unit":"W","digits":4}]},
          {"type":"science_plot","id":"plot-1","kind":"function","expression":"sin(x)","xMin":-6.28,"xMax":6.28},
          {"type":"science_plot","id":"anim-1","kind":"function","expression":"sin(x - t)","xMin":-6.28,"xMax":6.28,"parameters":[{"name":"t","min":0,"max":3.14,"default":0,"step":0.1}],"animation":{"variable":"t","min":0,"max":3.14,"speed":0.5,"loop":true}},
          {"type":"science_plot","id":"geom-1","kind":"geometry","series":[{"name":"三角形","x":[0,1,0],"values":[0,0,1]}]},
          {"type":"science_plot","id":"phasor-1","kind":"phasor","series":[{"name":"U","values":[3,4]}]},
          {"type":"science_plot","id":"matrix-1","kind":"matrix_transform","matrix":[[0,-1],[1,0]],"series":[{"name":"方形","x":[1,1,-1,-1],"values":[1,-1,-1,1]}]},
          {"type":"science_plot","id":"dist-1","kind":"distribution","expression":"normal","parameters":[{"name":"mu","min":-5,"max":5,"default":0,"step":0.1},{"name":"sigma","min":0.2,"max":3,"default":1,"step":0.1}]},
          {"type":"circuit","id":"power-1","kind":"half_bridge","title":"半桥"},
          {"type":"circuit","id":"power-2","kind":"full_bridge","title":"全桥"},
          {"type":"table","id":"table-1","columns":["量","值"],"rows":[["a","2"],["b","3"]]}
        ]}
        ```
    """.trimIndent()

    @Test
    fun rendersAcrossLightDarkAndFontScaleWithSemanticsAndFullscreenFormula() {
        val parsed = Rm4RichProtocol.parse(richJson)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        val doc = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document
        val darkState = mutableStateOf(false)
        val fontScaleState = mutableFloatStateOf(1f)
        val settings = Settings()
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale = fontScaleState.floatValue),
                LocalSettings provides settings,
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme(
                    colorScheme = if (darkState.value) darkColorScheme() else lightColorScheme(),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .testTag("rm4-surface-root")
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Rm4DocumentView(doc)
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            listOf("科学绘图 function", "科学绘图 geometry", "科学绘图 phasor", "科学绘图 matrix_transform", "科学绘图 distribution", "科学绘图动画 t").all { label ->
                compose.onAllNodes(hasContentDescription(label, substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
        }
        listOf(false to 1f, true to 1f, false to 2f, true to 2f).forEach { (dark, scale) ->
            compose.runOnIdle {
                darkState.value = dark
                fontScaleState.floatValue = scale
            }
            compose.waitForIdle()
            // 四张截图固定回顶部同一视图，保证深浅色/字号之间的视觉审查可比；
            // 下方仍有逐组件滚动与语义断言，不能只看截图存在。
            compose.onNodeWithText("RM4 科学工作台验收").performScrollTo()
            compose.waitForIdle()
            val rootImage = compose.onNodeWithTag("rm4-surface-root").captureToImage()
            val titleBounds = compose.onNodeWithText("RM4 科学工作台验收").fetchSemanticsNode().boundsInRoot
            val bitmap = rootImage.asAndroidBitmap()
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val dir = File(context.filesDir, "rm4-screens").also { it.mkdirs() }
            val file = File(dir, "rm4-surface-${if (dark) "dark" else "light"}-font${scale.toInt()}x.png")
            FileOutputStream(file).use { output -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, output) }
            assertTrue("screenshot not saved: ${file.absolutePath}", file.isFile && file.length() > 0L)
            // 仪器化测试结束 AGP 会卸载应用并清空私有 filesDir；同时发布到公共 Pictures，
            // 让 CI 在 connected 测试结束后仍能通过 adb 拉取真实 PNG 截图。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RikkaM-RM4")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                assertTrue("MediaStore screenshot insert failed: ${file.name}", uri != null)
                context.contentResolver.openOutputStream(uri!!)?.use { output ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
            val pixels = rootImage.toPixelMap()
            val distinct = mutableSetOf<Int>()
            var nonBackground = 0
            for (y in 0 until pixels.height step 8) {
                for (x in 0 until pixels.width step 8) {
                    val color = pixels[x, y]
                    distinct += color.hashCode()
                    if (distinct.size > 4) nonBackground++
                }
            }
            assertTrue("dark=$dark scale=$scale rendered blank", nonBackground > 20 && distinct.size > 2)
            // 视觉审查发现深色主题曾出现黑字落在深色背景上（测试宿主缺少 Surface/LocalContentColor）。
            // 直接检查标题区域真实像素的亮度跨度，浅/深色和 200% 字号都必须保持可读对比度。
            val x0 = titleBounds.left.toInt().coerceIn(0, pixels.width - 1)
            val y0 = titleBounds.top.toInt().coerceIn(0, pixels.height - 1)
            val x1 = titleBounds.right.toInt().coerceIn(x0 + 1, pixels.width)
            val y1 = titleBounds.bottom.toInt().coerceIn(y0 + 1, pixels.height)
            var minLum = 1f
            var maxLum = 0f
            for (y in y0 until y1 step 2) {
                for (x in x0 until x1 step 2) {
                    val c = pixels[x, y]
                    val lum = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
                    if (lum < minLum) minLum = lum
                    if (lum > maxLum) maxLum = lum
                }
            }
            assertTrue(
                "dark=$dark scale=$scale title contrast too low: min=$minLum max=$maxLum",
                maxLum - minLum > 0.35f,
            )
            compose.onNodeWithContentDescription("科学绘图 geometry：三角形", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("几何测量：三角形 面积", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("科学绘图 phasor：U", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("科学绘图 matrix_transform：方形", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("科学绘图 distribution：PDF；CDF", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("科学绘图动画 t：已暂停", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("均值 μ（mu）：", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("标准差 σ（sigma）：", substring = true).performScrollTo().assertExists()
            compose.onNodeWithText("表图联动 · 值").performScrollTo().assertExists()
            compose.onNodeWithContentDescription("表格联动柱状图 值", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("电力电子拓扑原理图：half_bridge", substring = true).performScrollTo().assertExists()
            compose.onNodeWithContentDescription("电力电子拓扑原理图：full_bridge", substring = true).performScrollTo().assertExists()
            compose.onNodeWithText("P = 10 W", substring = true).performScrollTo().assertExists()
        }
        compose.onNodeWithText("播放动画").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodes(hasContentDescription("科学绘图动画 t：播放中", substring = false)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("暂停动画").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitUntil(timeoutMillis = 3_000) {
            compose.onAllNodes(hasContentDescription("科学绘图动画 t：已暂停", substring = false)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("全屏").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("公式查看").assertExists()
        compose.onNodeWithText("关闭").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("公式查看").assertDoesNotExist()
    }

    private fun saveRm421Screenshot(name: String): android.graphics.Bitmap {
        val image = compose.onNodeWithTag("rm421-shot-target").captureToImage().asAndroidBitmap()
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
            assertTrue("MediaStore screenshot insert failed: $name", uri != null)
            context.contentResolver.openOutputStream(uri!!)?.use { output ->
                image.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
        }
        return image
    }

    private val rich421Json = """
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"heading","kind":"h2","text":"4.2.1 富媒体精修验收"},
          {"type":"science_calc","id":"calc421","text":"结果主次与精度","variables":[
            {"name":"U","label":"电压 U","default":12,"min":1,"max":24,"step":1,"unit":"V"},
            {"name":"I","label":"电流 I","default":1.2,"min":0.5,"max":5,"step":0.1,"unit":"A"},
            {"name":"mode","label":"显示模式","default":0,"min":0,"max":2,"step":1,"control":"select","options":["浅色","深色","自动"]},
            {"name":"precision","label":"精确输入","default":24,"min":0,"max":24,"step":1,"unit":"V","control":"input"}
          ],"outputs":[
            {"name":"P","expression":"U*I","unit":"W","digits":2,"primary":true},
            {"name":"Q","expression":"U*I*2","unit":"var","digits":2},
            {"name":"P_repeat","expression":"U * I","unit":"W","digits":2}
          ]},
          {"type":"chart","id":"bar421","kind":"bar","title":"对照图表","labels":["甲","乙","丙"],"series":[{"name":"数值","values":[3,5,4],"unit":"kW"}]},
          {"type":"chart","id":"line421","kind":"line","title":"双轴与折线","labels":["1","2","3","4"],"series":[{"name":"左轴","values":[1,2,1.5,3]},{"name":"右轴","values":[100,120,90,140],"axis":"right","y2Label":"温度","y2Unit":"°C"}]},
          {"type":"function_plot","id":"fn421","expression":"sin(2*x)","xMin":-3.14,"xMax":3.14,"parameters":[{"name":"k","min":0.5,"max":3,"default":2,"step":0.1}]},
          {"type":"science_plot","id":"sci421","kind":"function","expression":"cos(x)","xMin":-6.28,"xMax":6.28},
          {"type":"table","id":"tab421","columns":["类别","数值"],"rows":[["A","1.5"],["B","2.5"],["C","-0.5"]]},
          {"type":"math","id":"eq421","title":"长公式","text":"\\frac{a}{b}+\\sqrt{x^{2}+y^{2}}+\\int_{0}^{1} f(t)\\,dt + \\sum_{k=1}^{n} k^{2} = \\lim_{x\\to 0} \\frac{\\sin x}{x} + \\alpha+\\beta+\\gamma+\\delta"},
          {"type":"svg","id":"svg421","title":"示意图","svg":"<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 100 60\"><rect x=\"10\" y=\"10\" width=\"80\" height=\"40\" fill=\"#90caf9\"/><circle cx=\"50\" cy=\"30\" r=\"10\" fill=\"#1e88e5\"/></svg>","caption":"示例 SVG 示意图"},
          {"type":"stages","id":"st421","title":"阶段教学","items":[
            {"type":"stage","title":"确定已知量","text":"U = 12 V，I = 3 A。","expression":"U=12V"},
            {"type":"stage","title":"代入公式","text":"P = U I。","expression":"P=UI"},
            {"type":"stage","title":"校核单位","text":"结果为 W。","expression":"1W=1V\\cdot A"}
          ]},
          {"type":"heading","kind":"h2","text":"阅读进度与统计"},
          {"type":"chart","id":"reading421","kind":"progress","title":"阅读进度","completed":1195,"total":2446,"unit":"章","statusLabel":"已读 1195 章"},
          {"type":"science_plot","id":"stats421","kind":"statistics","title":"每周阅读时长","values":[18,22,25,31,28,35,40,36,29,33,27,24],"xLabel":"分钟","yLabel":"频数"},
          {"type":"science_plot","id":"dist421","kind":"distribution","expression":"normal","title":"正态分布","parameters":[{"name":"mu","min":-5,"max":5,"default":0,"step":0.1},{"name":"sigma","min":0.2,"max":3,"default":1,"step":0.1}]},
          {"type":"science_plot","id":"step421","kind":"function","expression":"floor(x)","xMin":-3,"xMax":3,"title":"阶跃函数"},
          {"type":"science_plot","id":"ts421","kind":"time_series","title":"时间序列","xLabel":"t","xUnit":"s","yLabel":"幅值","yUnit":"V","series":[{"name":"采样","x":[0,1,2,3,4],"values":[2,3,2.5,4,3.5]}]},
          {"type":"heading","kind":"h2","text":"普通长回答、代码与写作"},
          {"type":"text","text":"结论：先写清假设，再给出推导与可复核的示例，复杂问题拆成可验证的小步骤。\n\n~~~python\ndef power(voltage, current):\n    # 计算直流功率\n    return voltage * current\n~~~\n\n写作建议：先给结论，再补证据与限制；长回答保持段落短、标题清晰，避免把关键数字埋在长段落里。"},
          {"type":"writing","id":"wr421","title":"写作草稿：实验摘要","text":"本实验在相同条件下比较两组参数，记录电压、电流与功率，并保留误差来源与改进方向。","caption":"草稿仅本地编辑，不会自动发送。"}
        ]}
        ```
    """.trimIndent()

    private val secondTurnJson = """
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"heading","kind":"h2","text":"第二轮：参数联动复核"},
          {"type":"science_calc","id":"calcTurn2","text":"独立参数组","variables":[
            {"name":"U2","label":"电压 U2","default":6,"min":1,"max":24,"step":1,"unit":"V"},
            {"name":"I2","label":"电流 I2","default":1.2,"min":0.5,"max":5,"step":0.1,"unit":"A"}
          ],"outputs":[{"name":"P2","expression":"U2*I2","unit":"W","digits":2,"primary":true}]}
        ]}
        ```
    """.trimIndent()

    @Test
    fun richMedia421ScenariosRenderAndCaptureTenEvidenceScreenshots() {
        val parsed = Rm4RichProtocol.parse(rich421Json)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        val doc = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document
        val secondParsed = Rm4RichProtocol.parse(secondTurnJson)
        assertTrue(secondParsed.errors.joinToString("; "), secondParsed.errors.isEmpty())
        val secondDoc = secondParsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document
        val turnState = mutableStateOf(1)
        val darkState = mutableStateOf(false)
        val fontScaleState = mutableFloatStateOf(1f)
        val densityScaleState = mutableFloatStateOf(1f)
        val landscapeState = mutableStateOf(false)
        val languageState = mutableStateOf(Rm4UiLanguage.ZH)
        val settings = Settings()
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density * densityScaleState.floatValue, fontScale = fontScaleState.floatValue),
                LocalDarkMode provides darkState.value,
                LocalSettings provides settings,
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalToaster provides rememberToasterState(),
                LocalRm4UiLanguage provides languageState.value,
            ) {
                MaterialExpressiveTheme(
                    colorScheme = if (darkState.value) darkColorScheme() else lightColorScheme(),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.TopStart) {
                            Box(
                                modifier = (if (landscapeState.value) {
                                    Modifier.width(360.dp).height(200.dp)
                                } else {
                                    Modifier.fillMaxSize()
                                }).testTag("rm421-shot-target"),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    if (turnState.value == 2) {
                                        Rm4DocumentView(secondDoc)
                                    } else {
                                        Rm4DocumentView(doc)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 20_000) {
            compose.onAllNodesWithTag("rm42-result-primary", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("4.2.1 富媒体精修验收", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        fun resetView(dark: Boolean = false, fontScale: Float = 1f, densityScale: Float = 1f, landscape: Boolean = false, language: Rm4UiLanguage = Rm4UiLanguage.ZH) {
            compose.runOnIdle {
                darkState.value = dark
                fontScaleState.floatValue = fontScale
                densityScaleState.floatValue = densityScale
                landscapeState.value = landscape
                languageState.value = language
            }
            compose.waitForIdle()
        }
        fun waitPlotReady() {
            compose.waitUntil(timeoutMillis = 8_000) {
                compose.onAllNodesWithText("采样计算中…", substring = true).fetchSemanticsNodes().isEmpty()
            }
            compose.waitForIdle()
        }

        // 01 计算结果主次与精度：14.4 不再被截成 14，重复输出不显示，主结果大数字清晰。
        compose.onNodeWithText("结果主次与精度").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("P = 14.4 W", substring = true).assertExists()
        compose.onNodeWithText("Q = 28.8 var", substring = true).assertExists()
        assertTrue("14.4 W 不得被截成 14 W", compose.onAllNodesWithText("P = 14 W", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue("重复表达式输出不应出现", compose.onAllNodesWithText("P_repeat", substring = true).fetchSemanticsNodes().isEmpty())
        saveRm421Screenshot("rm421-01-result-controls-light.png")

        // 02 控件与 200% 字号：滑块触控目标 >=48dp，数值与单位不被省略号截断。
        resetView(fontScale = 2f)
        compose.onNodeWithText("电压 U = 12 V", substring = true).performScrollTo()
        compose.waitForIdle()
        val sliderNodes = compose.onAllNodesWithContentDescription("电压 U：", substring = true, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("滑块语义节点必须存在", sliderNodes.isNotEmpty())
        assertEquals("滑块只允许一个可聚焦语义节点，避免 TalkBack 重复停顿", 1, sliderNodes.size)
        val sliderNode = compose.onAllNodesWithContentDescription("电压 U：", substring = true, useUnmergedTree = true)[0]
        val sliderBounds = sliderNode.getUnclippedBoundsInRoot()
        assertTrue("滑块无障碍触控高度 ${sliderBounds.bottom - sliderBounds.top} 应 >= 48dp", (sliderBounds.bottom - sliderBounds.top).value >= 48f * 0.99f)
        // 真实边缘触控：点在 48dp 容器顶部 2px（远离 20dp 视觉 thumb 中心），仍必须改变参数。
        sliderNode.performTouchInput { click(Offset(width * 0.82f, 2f)) }
        compose.waitForIdle()
        assertTrue(
            "48dp 容器顶部边缘触控必须命中滑块",
            compose.onAllNodesWithText("电压 U = 12 V", substring = true).fetchSemanticsNodes().isEmpty(),
        )
        // 无障碍 SetProgress 必须能回到声明值并联动结果。
        compose.onNodeWithContentDescription("电压 U：", substring = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(12f) }
        compose.waitForIdle()
        compose.onNodeWithText("电压 U = 12 V", substring = true).assertExists()
        saveRm421Screenshot("rm421-02-controls-font200.png")

        // 03 深色图表 + 全屏入口 + 按钮放大。
        resetView(dark = true)
        compose.onNodeWithText("双轴与折线").performScrollTo()
        compose.waitForIdle()
        saveRm421Screenshot("rm421-03-chart-dark.png")
        compose.onAllNodesWithTag("rm4-chart-fullscreen-button")[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue("图表全屏画布必须存在", compose.onAllNodesWithTag("rm4-chart-fullscreen", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("关闭").performClick()
        compose.waitForIdle()

        // 04 平板宽度下函数绘图真实渲染。
        resetView(densityScale = 0.62f)
        compose.onNodeWithContentDescription("函数图像 sin(2*x)", substring = true).performScrollTo()
        waitPlotReady()
        saveRm421Screenshot("rm421-04-function-plot-tablet.png")

        // 05 窄屏科学绘图。
        resetView(densityScale = 1.35f)
        compose.onAllNodesWithContentDescription("科学绘图 function", substring = true)[0].performScrollTo()
        waitPlotReady()
        saveRm421Screenshot("rm421-05-science-plot-narrow.png")

        // 06 表格 200% 字号与表图联动。
        resetView(fontScale = 2f)
        compose.onNodeWithText("表图联动", substring = true).performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("表格联动柱状图", substring = true).assertExists()
        saveRm421Screenshot("rm421-06-table-font200.png")

        // 07 公式普通渲染 + 全屏查看器。
        resetView()
        compose.onNodeWithText("长公式").performScrollTo()
        compose.waitForIdle()
        saveRm421Screenshot("rm421-07-formula.png")
        compose.onNodeWithText("全屏").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("公式查看").assertExists()
        compose.onNodeWithText("关闭").performClick()
        compose.waitForIdle()

        // 08 英文界面下 SVG 示意图。
        resetView(language = Rm4UiLanguage.EN)
        compose.onNodeWithText("示例 SVG 示意图").performScrollTo()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Full screen view", substring = true).fetchSemanticsNodes().isNotEmpty())
        saveRm421Screenshot("rm421-08-schematic-en.png")

        // 09 阶段式教学：横屏预览、进度条、上一阶段/下一阶段。
        resetView(landscape = true)
        compose.onNodeWithText("确定已知量", substring = true).performScrollTo()
        compose.waitForIdle()
        saveRm421Screenshot("rm421-09-stages-landscape.png")
        compose.onNodeWithText("下一阶段").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("P = U I", substring = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("上一阶段").performClick()
        compose.waitForIdle()

        // 10 完整阅读表面与进度图。
        resetView()
        compose.onNodeWithText("4.2.1 富媒体精修验收").performScrollTo()
        compose.waitForIdle()
        saveRm421Screenshot("rm421-10-reading-surface.png")

        // 11 阅读进度与数据统计：整数章数不使用科学计数法，百分数按有效数字显示。
        compose.onNodeWithText("阅读进度与统计").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("48.9%").performScrollTo().assertExists()
        compose.onNodeWithText("已读 1195 章").assertExists()
        saveRm421Screenshot("rm421-11-progress-stats.png")

        // 12 正态分布：概率密度/累积分布与均值、标准差滑块。
        compose.onNodeWithText("正态分布").performScrollTo()
        waitPlotReady()
        assertTrue(compose.onAllNodesWithContentDescription("科学绘图 distribution：PDF；CDF", substring = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithContentDescription("均值 μ（mu）：", substring = true).assertExists()
        saveRm421Screenshot("rm421-12-normal-distribution.png")

        // 13 阶跃/不连续函数与时间序列。
        compose.onNodeWithText("阶跃函数").performScrollTo()
        waitPlotReady()
        saveRm421Screenshot("rm421-13-step-function.png")
        compose.onNodeWithText("时间序列").performScrollTo()
        waitPlotReady()
        assertTrue(compose.onAllNodesWithContentDescription("科学绘图 time_series", substring = true).fetchSemanticsNodes().isNotEmpty())
        saveRm421Screenshot("rm421-14-time-series.png")

        // 15 普通长回答、代码与写作草稿。
        compose.onNodeWithText("普通长回答、代码与写作").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("草稿仅本地编辑，不会自动发送。").performScrollTo().assertExists()
        saveRm421Screenshot("rm421-15-long-answer-code.png")

        // 16 第二轮对话：切换富媒体消息后独立初始化参数，不继承上一轮组件的临时状态。
        compose.runOnIdle { turnState.value = 2 }
        compose.waitForIdle()
        compose.onNodeWithText("第二轮：参数联动复核").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithText("P2 = 7.2 W", substring = true).assertExists()
        compose.onNodeWithContentDescription("电压 U2：", substring = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(12f) }
        compose.waitForIdle()
        compose.onNodeWithText("P2 = 14.4 W", substring = true).assertExists()
        saveRm421Screenshot("rm421-16-multiturn-rich.png")
    }
}
