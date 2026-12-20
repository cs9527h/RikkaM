package me.rerere.rikkahub.ui.a11y

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.ui.theme.RmSpace
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM3-001：关键页面视觉验收（浅色 / 深色 / 100% 与 200% 字号）。
 *
 * 不保存 PNG 截图，而是对真实渲染结果取像素：截图证据会随主题微调过期，
 * 而「深色确实比浅色暗」「文字与背景有足够反差」「放大字号后不空白」是稳定的回归断言。
 * 页面级的大字号覆盖由 [LargeFontPageCoverageTest] 负责，本类锁定配色与层次。
 */
@RunWith(AndroidJUnit4::class)
class VisualThemeAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    private data class Sample(
        val meanLuminance: Double,
        val minLuminance: Double,
        val maxLuminance: Double,
        val distinctLuminance: Int,
    ) {
        val contrast: Double get() = maxLuminance - minLuminance
    }

    private fun sampleScreen(darkState: androidx.compose.runtime.MutableState<Boolean>, fontScale: Float) {
        compose.setContent {
            val base = LocalDensity.current
            val density = Density(base.density, fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                MaterialExpressiveTheme(
                    colorScheme = if (darkState.value) darkColorScheme() else lightColorScheme(),
                ) {
                    Surface(Modifier.size(320.dp, 260.dp).testTag("visual-sample")) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(RmSpace.Lg.value),
                            verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
                        ) {
                            Text("标题 Title", style = MaterialTheme.typography.titleMedium)
                            Text("正文 body text", style = MaterialTheme.typography.bodyMedium)
                            Card(Modifier.fillMaxWidth()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(RmSpace.Md.value),
                                    verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
                                ) {
                                    Text("卡片标题", style = MaterialTheme.typography.titleSmall)
                                    Text("卡片说明", style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                                        Button(onClick = {}) { Text("主操作") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun measure(tag: String = "visual-sample"): Sample {
        val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
        var sum = 0.0
        var min = 1.0
        var max = 0.0
        val buckets = HashSet<Int>()
        var count = 0
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                val color = pixels[x, y]
                val luminance = 0.2126 * color.red + 0.7152 * color.green + 0.0722 * color.blue
                sum += luminance
                if (luminance < min) min = luminance
                if (luminance > max) max = luminance
                buckets.add((luminance * 64).toInt())
                count++
            }
        }
        // captureToImage 在软件渲染下可能取到 0 尺寸，明确失败而不是让断言在空数据上通过。
        assertTrue("截图尺寸应大于 0", count > 0)
        return Sample(sum / count, min, max, buckets.size)
    }

    @Test
    fun lightAndDarkSamplesBothRenderWithVisibleHierarchy() {
        val dark = mutableStateOf(false)
        sampleScreen(dark, fontScale = 1f)
        compose.waitForIdle()
        val light = measure()

        dark.value = true
        compose.waitForIdle()
        val darkSample = measure()

        assertTrue("浅色底应偏亮，实际均值 ${light.meanLuminance}", light.meanLuminance > 0.6)
        assertTrue("深色底应偏暗，实际均值 ${darkSample.meanLuminance}", darkSample.meanLuminance < 0.4)
        assertTrue("浅色下文字与背景应可分辨，实际差值 ${light.contrast}", light.contrast > 0.25)
        assertTrue(
            "深色下文字与背景应可分辨，实际差值 ${darkSample.contrast}",
            darkSample.contrast > 0.25,
        )
        assertTrue(
            "浅色渲染不应是纯色块，实际层次数 ${light.distinctLuminance}",
            light.distinctLuminance >= 4,
        )
        assertTrue(
            "深色渲染不应是纯色块，实际层次数 ${darkSample.distinctLuminance}",
            darkSample.distinctLuminance >= 4,
        )
    }

    @Test
    fun largeFontKeepsSampleFilledAndReadable() {
        sampleScreen(mutableStateOf(false), fontScale = 2f)
        compose.waitForIdle()
        val large = measure()

        assertTrue(
            "200% 字号下不应整屏空白，实际层次数 ${large.distinctLuminance}",
            large.distinctLuminance >= 4,
        )
        assertTrue("200% 字号下仍要有文字反差，实际差值 ${large.contrast}", large.contrast > 0.25)
        assertTrue("200% 字号下底色应仍偏亮，实际均值 ${large.meanLuminance}", large.meanLuminance > 0.5)
    }
}
