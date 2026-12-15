package me.rerere.rikkahub.ui.pages.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * RM3-077 真机部分：轨迹真的落到 `filesDir/browser_traces/`、冷启动能恢复、
 * 轮转（2 MB / 5 个 run）在真实文件系统上成立、run 生命周期能写进自动化中心的历史结构。
 */
@RunWith(AndroidJUnit4::class)
class BrowserTraceStoreInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File

    @Before
    fun setUp() {
        root = File(context.filesDir, "browser-traces-it-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun entry(
        seq: Int,
        target: String = "https://example.com/page",
        detail: String = "步骤 $seq",
    ) = BrowserTraceEntry(
        seq = seq,
        atMillis = 1_000L + seq,
        kind = BrowserActionKind.CLICK.code,
        outcome = BrowserActionOutcome.OK.code,
        target = target,
        detail = detail,
        host = "example.com",
    )

    @Test
    fun tracesLandOnDiskAndSurviveColdStart() {
        val store = BrowserTraceStore(root)
        (1..5).forEach { store.append("run-it", entry(it)) }
        assertTrue(store.runFile("run-it").isFile)

        val reopened = BrowserTraceStore(root)
        val restored = reopened.loadLatest()
        assertEquals(5, restored.size)
        assertEquals(5, restored.last().seq)
        assertEquals("run-it", reopened.latestRunId())
    }

    @Test
    fun rotationKeepsLatestRunsAndTrimsOversizedFile() {
        val store = BrowserTraceStore(root, maxFileBytes = 8 * 1024L, maxRuns = 3)
        (1..6).forEach { index ->
            val file = store.runFile("$index")
            file.writeText("{\"seq\":$index}\n")
            file.setLastModified(1_000L * index)
        }
        store.prune()
        assertEquals(3, store.runs().size)
        assertFalse(store.runFile("1").exists())

        repeat(400) { index -> store.append("big", entry(index + 1, detail = "填充内容".repeat(6))) }
        val big = store.runFile("big")
        assertTrue("单文件必须被裁剪到上限以内：${big.length()}", big.length() <= 8 * 1024L)
        assertEquals(400, store.load("big").last().seq)
    }

    @Test
    fun runLifecycleIsReportedIntoAutomationRunHistory() = runBlocking {
        val history = me.rerere.rikkahub.data.automation.AutomationRunHistory(
            File(context.filesDir, "automation-runs"),
        )
        val reporter = BrowserRunReporter(history)
        val runId = "it-${System.nanoTime()}"
        reporter.start(runId, "instrumented")
        reporter.stop(runId, steps = 3)
        val records = reporter.records(runId)
        assertTrue("开始/停止都要落到自动化历史里：${records.size}", records.size >= 2)
        val stopped = records.first()
        assertEquals(
            "最新一条必须是停止事件并归类为取消",
            me.rerere.rikkahub.data.automation.AutomationFailureCategory.CANCELLED.name,
            stopped.category,
        )
        assertNotNull(reporter.records(runId).first().summary)
        history.forget(BrowserRunReporter.taskIdFor(runId))
    }
}