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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertTrue
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 4.0.1 用户体验回归：
 * - U/R 等横轴误写不会生成空白函数图；
 * - 6 个参数默认只显示紧凑的前 3 个，其余折叠为“高级参数”；
 * - 电力电子卡片支持导通/关断切换与局部波形放大；
 * - 模型文字与本地计算结果矛盾时显示明确提示条。
 */
@RunWith(AndroidJUnit4::class)
class Rm4UxAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private val content = """
        由欧姆定律，当 R=4Ω、Vin=12V 时，电流 I = 5 A。
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"science_calc","id":"calc-1","title":"伏安特性","expression":"I = \\frac{U}{R}","variables":[
            {"name":"R","label":"电阻","unit":"Ω","min":1,"max":20,"default":4,"step":1},
            {"name":"Vin","label":"电压","unit":"V","min":1,"max":24,"default":12,"step":1},
            {"name":"D","label":"占空比","min":0.1,"max":0.9,"default":0.4,"step":0.05},
            {"name":"L","label":"电感","unit":"mH","min":1,"max":100,"default":10,"step":1},
            {"name":"C","label":"电容","unit":"µF","min":1,"max":500,"default":100,"step":5},
            {"name":"f","label":"频率","unit":"kHz","min":10,"max":200,"default":50,"step":5}
          ],"outputs":[{"name":"I","expression":"Vin/R","unit":"A","digits":4}],"xMin":0,"xMax":24,"plotExpressions":["U/R"]},
          {"type":"science_plot","id":"dist-1","kind":"distribution","expression":"normal","parameters":[
            {"name":"mu","min":-5,"max":5,"default":0,"step":0.1},
            {"name":"sigma","min":0.2,"max":3,"default":1,"step":0.1}
          ]},
          {"type":"circuit","id":"power-1","kind":"buck","title":"Buck 变换器","parameters":[
            {"name":"Vin","min":1,"max":100,"default":12,"step":1},
            {"name":"D","min":0.05,"max":0.95,"default":0.4,"step":0.05},
            {"name":"R","min":1,"max":1000,"default":10,"step":1},
            {"name":"L","min":0.01,"max":100,"default":0.1,"step":0.01}
          ]},
          {"type":"science_plot","id":"surface-1","kind":"surface3d","expression":"sin(x)*cos(y)","xMin":-3,"xMax":3,"yMin":-3,"yMax":3}
        ]}
        ```
    """.trimIndent()

    private fun saveScreenshot(name: String) {
        val image = compose.onNodeWithTag("rm4-ux-root").captureToImage().asAndroidBitmap()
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

    @Test
    fun rendersDiagnosedFunctionPlotCompactSlidersInteractivePowerAndConsistencyBanner() {
        val parsed = Rm4RichProtocol.parse(content)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        assertTrue(parsed.segments.any { it is Rm4RichSegment.Component })
        val settings = Settings()
        compose.setContent {
            CompositionLocalProvider(LocalSettings provides settings, LocalRm4UiLanguage provides Rm4UiLanguage.ZH) {
                MaterialExpressiveTheme(colorScheme = lightColorScheme()) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .testTag("rm4-ux-root")
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Rm4MessageContent(content = content)
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasContentDescription("科学绘图 function：U/R", substring = true)).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasContentDescription("科学绘图 distribution：PDF", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        saveScreenshot("rm4-ux-401-top.png")
        compose.onNodeWithContentDescription("科学绘图 function：U/R", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("横轴变量“U”未声明，已按 x 绘制", substring = true).performScrollTo().assertExists()
        saveScreenshot("rm4-ux-401-function.png")

        // 6 个参数 > 4：默认只展示前 3 个紧凑滑块，其余折叠在高级参数。
        compose.onNodeWithText("高级参数（3）").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("电阻：", substring = true).assertExists()
        compose.onNodeWithContentDescription("电感：", substring = true).assertDoesNotExist()
        compose.onNodeWithText("高级参数（3）").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("收起高级参数（3）").assertExists()
        compose.onNodeWithContentDescription("电感：", substring = true).performScrollTo().assertExists()

        // 电力电子交互：切换导通/关断、放大所选阶段并保留语义。
        compose.onNodeWithContentDescription("电力电子拓扑原理图：buck", substring = true).performScrollTo().assertExists()
        saveScreenshot("rm4-ux-401-circuit.png")
        compose.onNodeWithText("切换到关断").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("当前阶段 开关关断", substring = true).assertExists()
        compose.onNodeWithText("切换到导通").assertExists()
        compose.onNodeWithText("放大所选阶段").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("显示全周期").assertExists()
        compose.onNodeWithText("开关节点电压").performScrollTo().assertExists()
        saveScreenshot("rm4-ux-401-wave.png")

        // 三维曲面：透视、旋转与缩放语义可达并归档截图。
        compose.onNodeWithContentDescription("三维曲面，可拖动旋转", substring = true).performScrollTo().assertExists()
        saveScreenshot("rm4-ux-401-surface3d.png")

        // 模型文字 I = 5 A 与本地结果 3 A 矛盾时必须有明确提示，展开后给出双方数值。
        compose.onNodeWithText("文字解释与本地计算结果可能不一致").performScrollTo().assertExists()
        compose.onNodeWithText("查看").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("正文写 I ≈ 5 A，本地计算结果为 I = 3 A", substring = true).assertExists()
        compose.onNodeWithText("文字解释与本地计算结果可能不一致").performScrollTo().assertExists()
        saveScreenshot("rm4-ux-401-consistency.png")
    }

    @Test
    fun verticalScrollStartingOnPlotStillScrollsChatContainer() {
        val plotOnly = """
            ```rm4-ui
            {"version":1,"blocks":[{"type":"science_plot","id":"gesture-plot","kind":"function","expression":"sin(x)","xMin":-6.28,"xMax":6.28}]}
            ```
        """.trimIndent()
        val scrollState = ScrollState(0)
        val settings = Settings()
        compose.setContent {
            CompositionLocalProvider(LocalSettings provides settings, LocalRm4UiLanguage provides Rm4UiLanguage.ZH) {
                MaterialExpressiveTheme(colorScheme = lightColorScheme()) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                            Column {
                                Rm4MessageContent(content = plotOnly)
                                Spacer(Modifier.height(900.dp))
                            }
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasContentDescription("科学绘图 function：sin(x)", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        val plot = compose.onNodeWithContentDescription("科学绘图 function：sin(x)", substring = true)
        plot.performScrollTo()
        compose.waitForIdle()
        val before = scrollState.value
        plot.performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(
            "vertical swipe starting on plot must scroll parent container ($before -> ${scrollState.value})",
            scrollState.value > before,
        )
    }
}
