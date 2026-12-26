package me.rerere.rikkahub.ui.components.rm4

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.richtext.MathBlock
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.RmSpace
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 公式布局专项回归：短公式、超长公式、多行推导、矩阵、嵌套富媒体、全屏窗口与 200% 字号。
 * 重点防止 LatexBlock 自带横向滚动与外层滚动嵌套导致无限宽度测量崩溃。
 */
@RunWith(AndroidJUnit4::class)
class Rm4MathLayoutRegressionTest {
    @get:Rule val compose = createComposeRule()

    private fun assertRootHasPixels(label: String) {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val colors = mutableSetOf<Int>()
        var sampled = 0
        for (y in 0 until pixels.height step 10) {
            for (x in 0 until pixels.width step 10) {
                colors += pixels[x, y].hashCode()
                sampled++
            }
        }
        assertTrue("$label rendered blank (samples=$sampled)", sampled > 0 && colors.size > 2)
    }

    @Test
    fun shortFormulaKeepsInlineLayoutWithoutFullscreenButton() {
        compose.setContent {
            MaterialExpressiveTheme {
                CompositionLocalProvider(LocalSettings provides Settings(), LocalRm4UiLanguage provides Rm4UiLanguage.ZH) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(RmSpace.Lg.value),
                    ) {
                        MathBlock(latex = "a^2+b^2=c^2", modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("全屏").assertDoesNotExist()
        assertRootHasPixels("short formula")
    }

    @Test
    fun longMultilineMatrixAndNestedRichMediaRenderAtNormalAnd200Percent() {
        val docJson = """
            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"math","id":"eq-short","text":"E=mc^2"},
              {"type":"math","id":"eq-long","text":"\\int_{-\\infty}^{\\infty} e^{-x^{2}} dx = \\sqrt{\\pi} + a+b+c+d+e+f+g+h+i+j+k+l+m+n+o+p+q+r+s+t+u+v+w+x+y+z"},
              {"type":"math","id":"eq-multi","text":"\\begin{aligned} f(x) &= (x+1)^2 \\\\ &= x^2+2x+1 \\\\ &= (x+1)(x+1) \\end{aligned}"},
              {"type":"math","id":"eq-matrix","text":"\\begin{pmatrix} 1 & 2 & 3 \\\\ 4 & 5 & 6 \\\\ 7 & 8 & 9 \\end{pmatrix}"},
              {"type":"details","id":"nested","title":"展开推导","items":[
                {"type":"math","id":"eq-nested","text":"\\sum_{k=1}^{n} k^2 = \\frac{n(n+1)(2n+1)}{6}"},
                {"type":"table","columns":["项","值"],"rows":[["a","1"],["b","2"]]}
              ]},
              {"type":"table","columns":["量","值"],"rows":[["n","3"]]}
            ]}
            ```
        """.trimIndent()
        val parsed = Rm4RichProtocol.parse(docJson)
        assertTrue(parsed.errors.joinToString("; "), parsed.errors.isEmpty())
        val doc = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document
        var fontScale by mutableFloatStateOf(1f)
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale = fontScale),
                LocalSettings provides Settings(),
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(RmSpace.Md.value),
                        ) {
                            Rm4DocumentView(doc)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertRootHasPixels("normal scale nested rich media")
        compose.runOnIdle { fontScale = 2f }
        compose.waitForIdle()
        compose.onNodeWithText("▸ 展开推导").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("▾ 展开推导").assertExists()
        compose.onAllNodesWithText("全屏").onFirst().performScrollTo().assertExists()
        assertRootHasPixels("200% nested rich media")
    }

    @Test
    fun longFormulaFullscreenAndCopyWorkAt200Percent() {
        val longLatex = "\\begin{aligned} S &= \\int_{-\\infty}^{\\infty} e^{-x^{2}} dx + \\sum_{k=0}^{n} a_k x^k + \\frac{A+B+C+D+E+F}{G+H+I+J+K} \\\\ &= \\sqrt{\\pi} + P(x) + Q(x) \\end{aligned}"
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale = 2f),
                LocalSettings provides Settings(),
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(RmSpace.Lg.value),
                    ) {
                        MathBlock(latex = longLatex, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        compose.waitForIdle()
        assertRootHasPixels("200% long formula")
        compose.onNodeWithText("全屏").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("公式查看").assertExists()
        compose.onNodeWithTag("rm42-formula-source").assertDoesNotExist()
        compose.onNodeWithText("显示 LaTeX 源码").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("rm42-formula-source").performScrollTo().assertExists()
        compose.onNodeWithText("隐藏 LaTeX 源码").performScrollTo().performClick()
        compose.onNodeWithTag("rm42-formula-source").assertDoesNotExist()
        compose.onNodeWithText("复制 LaTeX").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("关闭").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        compose.onNodeWithText("公式查看").assertDoesNotExist()
    }
}
