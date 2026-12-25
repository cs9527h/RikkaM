package me.rerere.rikkahub.ui.components.rm4

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.ui.context.LocalSettings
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
}
