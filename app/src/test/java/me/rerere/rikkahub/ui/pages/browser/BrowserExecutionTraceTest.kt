package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** RM3-077：实时轨迹（环形缓冲、摘要、导出）与手动接管状态机。 */
class BrowserExecutionTraceTest {
    @Test
    fun recordsMonotonicSequenceAndFlattensText() {
        val trace = BrowserExecutionTrace()
        val first = trace.record(
            BrowserActionKind.CLICK,
            target = "button 提交\n<script>",
            outcome = BrowserActionOutcome.OK,
            atMillis = 1_000L,
        )
        val second = trace.record(BrowserActionKind.TYPE, target = "输入框", detail = "写入\u0000失败", atMillis = 1_100L)
        assertEquals(1, first.seq)
        assertEquals(2, second.seq)
        assertFalse(first.target.contains('\n'))
        assertFalse(second.detail.contains('\u0000'))
        assertEquals(2, trace.snapshot().size)
        assertEquals(second, trace.latest())
    }

    @Test
    fun dropsOldestEntriesBeyondCapacity() {
        val trace = BrowserExecutionTrace(capacity = 3)
        repeat(5) { index ->
            trace.record(BrowserActionKind.SCROLL, target = "step-$index")
        }
        assertEquals(listOf(3, 4, 5), trace.snapshot().map { it.seq })
        assertEquals(2, trace.droppedCount)
        trace.clear()
        assertEquals(0, trace.snapshot().size)
        assertEquals(0, trace.droppedCount)
    }

    @Test
    fun summarizesOutcomesAndExportsJsonLines() {
        val trace = BrowserExecutionTrace()
        trace.record(BrowserActionKind.CLICK, target = "确认", outcome = BrowserActionOutcome.OK)
        trace.record(BrowserActionKind.CLICK, target = "提交", outcome = BrowserActionOutcome.OK)
        trace.record(BrowserActionKind.UPLOAD, target = "报告.pdf", outcome = BrowserActionOutcome.BLOCKED, detail = "EXECUTABLE_BLOCKED")
        assertEquals(mapOf("OK" to 2, "BLOCKED" to 1), trace.outcomeCounts())

        val lines = trace.toJsonLines().split('\n')
        assertEquals(3, lines.size)
        assertTrue(lines[2].contains("\"kind\":\"UPLOAD\""))
        assertTrue(lines[2].contains("\"outcome\":\"BLOCKED\""))
    }

    @Test
    fun automationStartsAndTakeOverBlocksSteps() {
        val control = BrowserTakeoverController()
        assertTrue(control.startRun("run-1"))
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)

        val guard = control.guardAutomationStep()
        assertTrue(guard.allowed)
        assertTrue(control.isCurrent(guard.epoch))

        assertTrue(control.takeOver())
        assertEquals(BrowserControlMode.USER, control.mode)
        assertEquals(1, control.takeoverCount)
        val blocked = control.guardAutomationStep()
        assertFalse(blocked.allowed)
        assertEquals(BrowserActionGuard.TAKEOVER_ACTIVE, blocked.reason)
        // 接管后发起时的纪元失效：在途结果必须丢弃
        assertFalse(control.isCurrent(guard.epoch))

        assertTrue(control.release())
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)
        val resumed = control.guardAutomationStep()
        assertTrue(resumed.allowed)
        assertTrue(control.isCurrent(resumed.epoch))
        assertFalse(control.isCurrent(guard.epoch))
    }

    @Test
    fun stopIsIdempotentAndNeverSelfResumes() {
        val control = BrowserTakeoverController()
        assertTrue(control.startRun())
        assertTrue(control.stop())
        assertEquals(BrowserControlMode.STOPPED, control.mode)
        assertFalse(control.stop())
        assertEquals(BrowserActionGuard.AUTOMATION_STOPPED, control.guardAutomationStep().reason)
        // 停止后不能靠 release 自行恢复
        assertFalse(control.release())
        assertEquals(BrowserControlMode.STOPPED, control.mode)
        // 必须显式重新开始一轮
        assertTrue(control.startRun("run-2"))
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)
        assertTrue(control.guardAutomationStep().allowed)
    }

    @Test
    fun userHoldingControlCannotBeOverriddenByNewRun() {
        val control = BrowserTakeoverController()
        assertTrue(control.startRun("run-1"))
        assertTrue(control.takeOver())
        assertFalse(control.startRun("run-2"))
        assertEquals(BrowserControlMode.USER, control.mode)
        assertEquals("run-1", control.runId)
    }

    @Test
    fun idleAndRepeatedTransitionsDoNotChangeState() {
        val control = BrowserTakeoverController()
        assertEquals(BrowserControlMode.IDLE, control.mode)
        assertFalse(control.stop())
        assertFalse(control.takeOver())
        assertFalse(control.release())
        assertEquals(BrowserActionGuard.NO_RUN, control.guardAutomationStep().reason)

        assertTrue(control.startRun("run-1"))
        assertTrue(control.takeOver())
        assertFalse(control.takeOver())
        assertEquals(1, control.takeoverCount)
    }

    @Test
    fun blockMessagesAndStatusLinesCoverEveryMode() {
        val control = BrowserTakeoverController()
        assertTrue(control.blockMessage(BrowserActionGuard.TAKEOVER_ACTIVE).contains("交还"))
        assertTrue(control.blockMessage(BrowserActionGuard.AUTOMATION_STOPPED).isNotBlank())
        assertTrue(control.blockMessage(BrowserActionGuard.NO_RUN).isNotBlank())
        assertTrue(control.blockMessage("UNKNOWN").isNotBlank())

        assertNotNull(control.statusLine())
        assertTrue(control.statusLine().contains("空闲"))
        control.startRun("run-1")
        assertTrue(control.statusLine().contains("自动执行"))
        control.takeOver()
        assertTrue(control.statusLine().contains("已接管"))
        control.stop()
        assertTrue(control.statusLine().contains("已停止"))
    }
}