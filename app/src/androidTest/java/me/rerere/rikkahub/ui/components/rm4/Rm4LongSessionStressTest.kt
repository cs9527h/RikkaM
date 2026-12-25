package me.rerere.rikkahub.ui.components.rm4

import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import me.rerere.rikkahub.data.ai.rm4.Rm4RichProtocol
import me.rerere.rikkahub.data.ai.rm4.Rm4RichSegment
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalSettings
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 长会话富媒体压力与无障碍回归：40 条包含长公式、交互科学计算（滑杆/开关/选择器/输入框）、
 * 几何绘图、化学式和表格联动的消息，在 100% / 200% 字号下反复跨段滚动，
 * 验证不会因重用或布局无限约束崩溃，并检查交互控件可被无障碍语义定位。
 */
@RunWith(AndroidJUnit4::class)
class Rm4LongSessionStressTest {
    @get:Rule val compose = createComposeRule()

    private fun documentJson(index: Int): String = """
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"heading","kind":"h2","text":"压测消息 ${index + 1}"},
          {"type":"math","id":"eq-$index","text":"\\sum_{k=1}^{n} k^2 = \\frac{n(n+1)(2n+1)}{6} + a+b+c+d+e+f+g+h+i+j+k+l+m+n"},
          {"type":"science_calc","id":"calc-$index","title":"参数计算 ${index + 1}","variables":[
            {"name":"a","min":0,"max":10,"default":2,"step":1,"label":"系数","control":"slider"},
            {"name":"flag","min":0,"max":1,"default":0,"control":"switch","label":"启用"},
            {"name":"pick","min":0,"max":2,"default":1,"control":"select","options":["甲","乙","丙"]},
            {"name":"mass","min":0,"max":10,"default":1,"unit":"kg","label":"质量","control":"input"}
          ],"outputs":[{"name":"P","expression":"a*2+1","digits":4}]},
          {"type":"science_plot","id":"plot-$index","kind":"geometry","series":[{"name":"三角形","x":[0,1,0],"values":[0,0,1]}]},
          {"type":"chemistry","id":"chem-$index","text":"2H2 + O2 -> 2H2O"},
          {"type":"table","id":"table-$index","columns":["量","值"],"rows":[["a","2"],["b","3"]]}
        ]}
        ```
    """.trimIndent()

    @Test
    fun scrollsLongRichSessionAtNormalAndDoubleFontScaleWithSemantics() {
        val documents = (0 until 40).map { index ->
            val parsed = Rm4RichProtocol.parse(documentJson(index))
            assertTrue("document $index parse errors: ${parsed.errors}", parsed.errors.isEmpty())
            parsed.segments.filterIsInstance<Rm4RichSegment.Component>().single().document
        }
        val fontScale = mutableFloatStateOf(1f)
        val settings = Settings()
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(base.density, fontScale = fontScale.floatValue),
                LocalSettings provides settings,
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme {
                    LazyColumn(
                        state = rememberLazyListState(),
                        modifier = Modifier.fillMaxSize().testTag("rm4-stress-list"),
                    ) {
                        items(documents.size) { index ->
                            Rm4DocumentView(documents[index])
                        }
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 12_000) {
            compose.onAllNodesWithText("压测消息 1").fetchSemanticsNodes().isNotEmpty()
        }
        val list = compose.onNodeWithTag("rm4-stress-list")
        val targets = listOf(0, 8, 16, 24, 32, 39, 20, 5, 39)
        listOf(1f, 2f).forEach { scale ->
            compose.runOnIdle { fontScale.floatValue = scale }
            compose.waitForIdle()
            val started = SystemClock.elapsedRealtime()
            targets.forEach { index ->
                list.performScrollToIndex(index)
                compose.waitForIdle()
            }
            val elapsed = SystemClock.elapsedRealtime() - started
            assertTrue("fontScale=$scale scrolling took ${elapsed}ms", elapsed < 25_000)
            list.performScrollToIndex(39)
            compose.waitForIdle()
            compose.onNodeWithText("压测消息 40").assertExists()
            assertTrue(
                "computed result must remain visible at fontScale=$scale",
                compose.onAllNodesWithText("P =", substring = true).fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue(
                "slider semantics must be exposed at fontScale=$scale",
                compose.onAllNodesWithContentDescription("系数：", substring = true).fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue(
                "switch semantics must be exposed at fontScale=$scale",
                compose.onAllNodesWithContentDescription("启用").fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue(
                "select option must remain visible at fontScale=$scale",
                compose.onAllNodesWithText("乙").fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue(
                "text input label must remain visible at fontScale=$scale",
                compose.onAllNodesWithText("质量", substring = true).fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue(
                "table linkage must remain reachable at fontScale=$scale",
                compose.onAllNodes(hasContentDescription("表格联动柱状图 值", substring = true)).fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue(
                "chemistry semantics must remain reachable at fontScale=$scale",
                compose.onAllNodes(hasContentDescription("化学式：", substring = true)).fetchSemanticsNodes().isNotEmpty(),
            )
        }
    }
}
