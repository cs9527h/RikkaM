package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * RM3-077 真实调用链：门禁 → 运行令牌 → 派发到（假的）渲染进程 → 结果回填 → 轨迹。
 *
 * 边界说明：WebView 无法强制终止已经进入渲染进程的 JS。这里的 `runner` 就是
 * `webView.evaluateJavascript` 的替身，测试能证明的是「脚本被令牌包装过、令牌失效时脚本自己
 * 提前返回、旧 epoch 的结果被丢弃」，不能证明「已经跑起来的脚本被杀死」——那件事在 Android 上
 * 做不到，仪器化用例 [BrowserTakeoverInstrumentedTest] 里也只验证到协作式中断为止。
 */
class BrowserAutomationRuntimeTest {
    private class Harness {
        val control = BrowserTakeoverController()
        val trace = BrowserExecutionTrace()
        var tokenSeq = 0
        var clock = 1_000L
        var traceWrites = 0
        val scripts = mutableListOf<String>()
        lateinit var pending: (String?) -> Unit

        val runtime = BrowserAutomationRuntime(
            controller = control,
            trace = trace,
            clock = { clock },
            tokenFactory = { "tok-${++tokenSeq}" },
            onTraceChanged = { traceWrites++ },
        )

        /** 假装是 WebView：记下脚本，把回调交回测试，由测试决定什么时候、返回什么。 */
        val webView = BrowserScriptRunner { script, callback ->
            scripts += script
            pending = callback
        }

        fun liveRunner(): BrowserScriptRunner = BrowserScriptRunner { script, callback ->
            scripts += script
            pending = callback
        }
    }

    /** WebView 的返回值是 JSON 字符串字面量，这里照着它的形状造。 */
    private fun okResult(): String = "\"{\\\"ok\\\":true}\""

    private fun errorResult(error: String): String = "\"{\\\"ok\\\":false,\\\"error\\\":\\\"$error\\\"}\""

    @Test
    fun automationStepPassesGateAndRunsTokenGuardedScript() {
        val h = Harness()
        assertTrue(h.runtime.startRun(source = "test"))
        var finished: BrowserExecutionOutcome? = null
        val dispatched = h.runtime.execute(
            kind = BrowserActionKind.CLICK,
            target = "登录按钮",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "document.querySelector('button').click();",
            onFinished = { finished = it },
        )
        assertFalse(dispatched.executed)
        assertEquals(BrowserActionOutcome.OK, dispatched.outcome)
        assertEquals(1, h.scripts.size)
        val script = h.scripts.single()
        assertTrue(script.contains("window.${BrowserRunToken.VARIABLE}"))
        assertTrue(script.contains("tok-1"))
        assertTrue(script.contains("document.querySelector('button').click()"))

        h.pending(okResult())
        val result = requireNotNull(finished)
        assertEquals(BrowserActionOutcome.OK, result.outcome)
        assertTrue(result.executed)
        assertEquals(okResult(), result.raw)
        assertEquals(1, h.runtime.stepCount)
    }

    @Test
    fun takeOverBlocksAutomationBeforeScriptReachesRenderProcess() {
        val h = Harness()
        h.runtime.startRun()
        h.runtime.takeOver()
        var finished: BrowserExecutionOutcome? = null
        val outcome = h.runtime.execute(
            kind = BrowserActionKind.CLICK,
            target = "登录按钮",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "document.querySelector('button').click();",
            onFinished = { finished = it },
        )
        assertEquals(BrowserActionOutcome.BLOCKED, outcome.outcome)
        // 返回值给用户看的是可执行提示，稳定错误码留在轨迹里。
        assertTrue(outcome.detail.contains("接管"))
        assertEquals(BrowserActionGuard.TAKEOVER_ACTIVE, requireNotNull(h.trace.latest()).detail)
        assertTrue(h.scripts.isEmpty())
        assertEquals(BrowserActionOutcome.BLOCKED, requireNotNull(finished).outcome)
        assertTrue(h.runtime.mode == BrowserControlMode.USER)
    }

    @Test
    fun userOriginatedActionIsNotGatedButIsStillTraced() {
        val h = Harness()
        // 没有任何 run，用户自己点导航也要能走，并且留痕。
        val outcome = h.runtime.execute(
            kind = BrowserActionKind.NAVIGATE,
            target = "https://example.com/",
            origin = BrowserActionOrigin.USER,
            runner = BrowserScriptRunner { _, callback -> callback(null) },
        )
        assertEquals(BrowserActionOutcome.OK, outcome.outcome)
        assertEquals(BrowserControlMode.IDLE, h.control.mode)
        assertEquals(BrowserActionKind.NAVIGATE.code, h.trace.latest()?.kind)
    }

    @Test
    fun staleEpochResultIsDroppedAfterTakeOver() {
        val h = Harness()
        h.runtime.startRun()
        var finished: BrowserExecutionOutcome? = null
        h.runtime.execute(
            kind = BrowserActionKind.TYPE,
            target = "搜索框",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "node.value='x';",
            onFinished = { finished = it },
        )
        // 脚本已经发出去，用户在中途接管。
        assertTrue(h.runtime.takeOver())
        h.pending(okResult())

        val result = requireNotNull(finished)
        assertEquals(BrowserActionOutcome.CANCELLED, result.outcome)
        assertTrue(result.detail.contains("旧结果"))
        val last = requireNotNull(h.trace.latest())
        assertEquals(BrowserActionOutcome.CANCELLED.code, last.outcome)
        assertEquals("STALE_EPOCH", last.detail)
    }

    @Test
    fun cancelledRunTokenIsReportedAsCancelledNotFailure() {
        val h = Harness()
        h.runtime.startRun()
        var finished: BrowserExecutionOutcome? = null
        h.runtime.execute(
            kind = BrowserActionKind.SCROLL,
            target = "向下滚动",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "window.scrollBy(0,100);",
            onFinished = { finished = it },
        )
        h.pending(errorResult(BrowserRunToken.CANCELLED_ERROR))
        val result = requireNotNull(finished)
        assertEquals(BrowserActionOutcome.CANCELLED, result.outcome)
        assertTrue(result.detail.contains("令牌"))
        assertEquals(0, h.runtime.failureCount)
    }

    @Test
    fun failedStepIncrementsFailureCounter() {
        val h = Harness()
        h.runtime.startRun()
        var finished: BrowserExecutionOutcome? = null
        h.runtime.execute(
            kind = BrowserActionKind.CLICK,
            target = "按钮",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "node.click();",
            onFinished = { finished = it },
        )
        h.pending(errorResult("STALE_ELEMENT"))
        assertEquals(BrowserActionOutcome.FAILED, requireNotNull(finished).outcome)
        assertEquals(1, h.runtime.failureCount)
    }

    @Test
    fun stoppedRunDoesNotRestartItself() {
        val h = Harness()
        h.runtime.startRun()
        assertTrue(h.runtime.stop())
        val outcome = h.runtime.execute(
            kind = BrowserActionKind.CLICK,
            target = "按钮",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "node.click();",
        )
        assertEquals(BrowserActionOutcome.BLOCKED, outcome.outcome)
        assertTrue(outcome.detail.contains("停止"))
        assertEquals(BrowserActionGuard.AUTOMATION_STOPPED, requireNotNull(h.trace.latest()).detail)
        assertEquals(BrowserControlMode.STOPPED, h.control.mode)
        assertEquals("", h.runtime.runToken)
        assertTrue(h.scripts.isEmpty())
    }

    @Test
    fun explicitRestartAfterStopUsesFreshRunAndToken() {
        val h = Harness()
        h.runtime.startRun()
        val firstRun = h.runtime.runId
        assertTrue(h.runtime.stop())
        assertTrue(h.runtime.startRun(source = "用户重新开始"))
        assertNotEquals(firstRun, h.runtime.runId)
        assertEquals(BrowserControlMode.AUTOMATION, h.control.mode)
        assertTrue(h.runtime.runToken.startsWith("tok-"))

        val outcome = h.runtime.execute(
            kind = BrowserActionKind.SCROLL,
            target = "向下滚动",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "window.scrollBy(0,100);",
        )
        assertEquals(BrowserActionOutcome.OK, outcome.outcome)
        assertEquals(1, h.scripts.size)
    }

    @Test
    fun fileCallbackEventsGoThroughTheSameGate() {
        val h = Harness()
        h.runtime.startRun()
        assertEquals(BrowserActionOrigin.AUTOMATION, h.runtime.pageEventOrigin())
        val allowed = h.runtime.execute(
            kind = BrowserActionKind.UPLOAD,
            target = "请求选择文件",
            origin = h.runtime.pageEventOrigin(),
            runner = h.webView,
            detail = "多选 · accept=任意",
        )
        assertEquals(BrowserActionOutcome.OK, allowed.outcome)
        assertTrue(h.scripts.isEmpty())

        // 接管 = 控制权在用户手里，这时网页触发的选择器/下载算用户动作，不该被挡；
        // 但自动化来源的事件混进来时仍然被门禁拦下。
        h.runtime.takeOver()
        assertEquals(BrowserActionOrigin.USER, h.runtime.pageEventOrigin())
        val userEvent = h.runtime.execute(
            kind = BrowserActionKind.DOWNLOAD,
            target = "report.pdf",
            origin = h.runtime.pageEventOrigin(),
            runner = h.webView,
            detail = "网页请求下载",
        )
        assertEquals(BrowserActionOutcome.OK, userEvent.outcome)
        val blocked = h.runtime.execute(
            kind = BrowserActionKind.DOWNLOAD,
            target = "report.pdf",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            detail = "自动化来源的下载",
        )
        assertEquals(BrowserActionOutcome.BLOCKED, blocked.outcome)
    }

    @Test
    fun inputTextNeverEntersTheTrace() {
        val h = Harness()
        h.runtime.startRun()
        h.runtime.execute(
            kind = BrowserActionKind.TYPE,
            target = "密码",
            origin = BrowserActionOrigin.AUTOMATION,
            runner = h.webView,
            script = "node.value='secret';",
            sensitiveText = "hunter2-超长密码",
        )
        h.pending(okResult())
        val detail = requireNotNull(h.trace.latest()).detail
        assertTrue(detail.contains("已脱敏"))
        assertFalse(detail.contains("hunter2"))
    }

    @Test
    fun concurrentStopOnlySucceedsOnce() {
        val h = Harness()
        h.runtime.startRun()
        val threads = 8
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        val successes = AtomicInteger()
        val workers = (1..threads).map {
            Thread {
                ready.countDown()
                go.await()
                if (h.runtime.stop()) successes.incrementAndGet()
            }
        }
        workers.forEach { it.start() }
        ready.await()
        go.countDown()
        workers.forEach { it.join() }
        assertEquals(1, successes.get())
        assertEquals(BrowserControlMode.STOPPED, h.control.mode)
        // 只有一次真正停止，所以 STOP 轨迹只有一条。
        assertEquals(1, h.trace.snapshot().count { it.kind == BrowserActionKind.STOP.code })
    }

    @Test
    fun replayPlanKeepsIrreversibleActionsOutOfReplay() {
        val plan = BrowserActionCatalog.planReplay(
            listOf(
                BrowserActionKind.EXTRACT,
                BrowserActionKind.CLICK,
                BrowserActionKind.SCROLL,
                BrowserActionKind.UPLOAD,
                BrowserActionKind.NAVIGATE,
                BrowserActionKind.TYPE,
            ),
        )
        assertEquals(
            listOf(BrowserActionKind.EXTRACT, BrowserActionKind.SCROLL, BrowserActionKind.TYPE),
            plan.replay,
        )
        assertEquals(
            listOf(BrowserActionKind.CLICK, BrowserActionKind.UPLOAD, BrowserActionKind.NAVIGATE),
            plan.irreversibleDropped,
        )
        assertTrue(BrowserActionCatalog.requiresGate(BrowserActionOrigin.AUTOMATION))
        assertFalse(BrowserActionCatalog.requiresGate(BrowserActionOrigin.USER))
    }
}