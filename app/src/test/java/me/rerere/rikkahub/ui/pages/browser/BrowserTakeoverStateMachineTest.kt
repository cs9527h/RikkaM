package me.rerere.rikkahub.ui.pages.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * RM3-077 接管状态机：停止后不可自恢复、接管后旧 epoch 失效、恢复必须用户显式交还、
 * 并发 stop 幂等。状态机是纯逻辑，所以这些边界都能在 JVM 里断言。
 */
class BrowserTakeoverStateMachineTest {
    @Test
    fun idleStateRejectsAutomation() {
        val control = BrowserTakeoverController()
        assertEquals(BrowserControlMode.IDLE, control.mode)
        val guard = control.guardAutomationStep()
        assertFalse(guard.allowed)
        assertEquals(BrowserActionGuard.NO_RUN, guard.reason)
    }

    @Test
    fun startRunOpensTheGateAndBumpsEpoch() {
        val control = BrowserTakeoverController()
        val before = control.epoch
        assertTrue(control.startRun("run-1"))
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)
        assertEquals("run-1", control.runId)
        assertTrue(control.epoch > before)
        assertTrue(control.guardAutomationStep().allowed)
    }

    @Test
    fun takeOverPausesAutomationUntilUserReleases() {
        val control = BrowserTakeoverController()
        control.startRun()
        val automationEpoch = control.epoch
        assertTrue(control.takeOver())
        assertEquals(BrowserControlMode.USER, control.mode)
        assertEquals(1, control.takeoverCount)
        // 接管本身就推进 epoch：接管前拿到的放行全部作废。
        assertFalse(control.isCurrent(automationEpoch))
        assertEquals(BrowserActionGuard.TAKEOVER_ACTIVE, control.guardAutomationStep().reason)

        // 用户没点交还之前，自动化不能自己把控制权抢回来。
        assertFalse(control.startRun("后台任务"))
        assertEquals(BrowserControlMode.USER, control.mode)

        assertTrue(control.release())
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)
        assertTrue(control.guardAutomationStep().allowed)
    }

    @Test
    fun repeatedTakeOverDoesNotDoubleCount() {
        val control = BrowserTakeoverController()
        control.startRun()
        assertTrue(control.takeOver())
        assertFalse(control.takeOver())
        assertEquals(1, control.takeoverCount)
    }

    @Test
    fun releaseWithoutTakeOverIsRejected() {
        val control = BrowserTakeoverController()
        assertFalse(control.release())
        control.startRun()
        assertFalse(control.release())
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)
    }

    @Test
    fun stopIsTerminalForTheCurrentRun() {
        val control = BrowserTakeoverController()
        control.startRun()
        val epochBeforeStop = control.epoch
        assertTrue(control.stop())
        assertEquals(BrowserControlMode.STOPPED, control.mode)
        assertFalse(control.isCurrent(epochBeforeStop))
        assertEquals(BrowserActionGuard.AUTOMATION_STOPPED, control.guardAutomationStep().reason)
        // 停止后 release 无效：没有「接管」可以交还。
        assertFalse(control.release())
        assertEquals(BrowserControlMode.STOPPED, control.mode)
        // 再停一次不改状态、不推进 epoch（幂等）。
        val epochAfterStop = control.epoch
        assertFalse(control.stop())
        assertEquals(epochAfterStop, control.epoch)
    }

    @Test
    fun stopOnIdleIsNoOp() {
        val control = BrowserTakeoverController()
        assertFalse(control.stop())
        assertEquals(BrowserControlMode.IDLE, control.mode)
        assertEquals(0L, control.epoch)
    }

    @Test
    fun restartAfterStopOnlyHappensOnExplicitCall() {
        val control = BrowserTakeoverController()
        control.startRun("run-a")
        control.stop()
        assertTrue(control.startRun("run-b"))
        assertEquals(BrowserControlMode.AUTOMATION, control.mode)
        assertEquals("run-b", control.runId)
        assertNotEquals(0L, control.epoch)
    }

    @Test
    fun everyTransitionAdvancesEpochSoAsyncResultsCanBeDiscarded() {
        val control = BrowserTakeoverController()
        control.startRun()
        val e1 = control.epoch
        control.takeOver()
        val e2 = control.epoch
        control.release()
        val e3 = control.epoch
        control.stop()
        val e4 = control.epoch
        assertTrue(e1 < e2 && e2 < e3 && e3 < e4)
        assertFalse(control.isCurrent(e1))
        assertFalse(control.isCurrent(e2))
        assertFalse(control.isCurrent(e3))
        assertTrue(control.isCurrent(e4))
    }

    @Test
    fun concurrentStopIsIdempotent() {
        val control = BrowserTakeoverController()
        control.startRun()
        val threads = 12
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        val successes = AtomicInteger()
        val workers = (1..threads).map {
            Thread {
                ready.countDown()
                go.await()
                if (control.stop()) successes.incrementAndGet()
            }
        }
        workers.forEach { it.start() }
        ready.await()
        go.countDown()
        workers.forEach { it.join() }
        assertEquals(1, successes.get())
        assertEquals(BrowserControlMode.STOPPED, control.mode)
    }

    @Test
    fun statusTextIsActionableForEachMode() {
        val control = BrowserTakeoverController()
        assertTrue(control.statusLine().isNotBlank())
        control.startRun()
        assertTrue(control.statusLine().contains("自动执行"))
        control.takeOver()
        assertTrue(control.statusLine().contains("接管"))
        assertTrue(control.blockMessage(BrowserActionGuard.TAKEOVER_ACTIVE).contains("交还"))
        assertTrue(control.blockMessage(BrowserActionGuard.AUTOMATION_STOPPED).contains("停止"))
    }
}