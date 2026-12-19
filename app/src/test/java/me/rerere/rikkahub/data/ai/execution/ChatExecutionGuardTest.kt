package me.rerere.rikkahub.data.ai.execution

import me.rerere.rikkahub.data.ai.agents.AgentGoalStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExecutionGuardTest {
    private fun admitted(coordinator: ChatExecutionCoordinator, objective: String = "完成任务"): ChatTurnGuard =
        (coordinator.admit(objective) as ChatTurnAdmission.Admitted).guard

    @Test
    fun `admission occupies a slot and release restores it`() {
        val coordinator = ChatExecutionCoordinator(ChatExecutionLimits(maxConcurrentTurns = 1))
        val guard = admitted(coordinator)
        assertEquals(1, coordinator.activeTurns())
        assertTrue(coordinator.admit("第二轮") is ChatTurnAdmission.Rejected)

        assertTrue(guard.complete())
        assertEquals(0, coordinator.activeTurns())
        assertEquals(AgentGoalStatus.COMPLETED, guard.goalStatus)
        assertFalse(guard.complete())
    }

    @Test
    fun `cancel and fail transition goal and are idempotent`() {
        val coordinator = ChatExecutionCoordinator()
        val cancelled = admitted(coordinator)
        assertTrue(cancelled.cancel())
        assertEquals(AgentGoalStatus.CANCELLED, cancelled.goalStatus)
        assertFalse(cancelled.fail())
        assertEquals(AgentGoalStatus.CANCELLED, cancelled.goalStatus)

        val failed = admitted(coordinator)
        assertTrue(failed.fail())
        assertEquals(AgentGoalStatus.FAILED, failed.goalStatus)
        assertEquals(0, coordinator.activeTurns())
    }

    @Test
    fun `steps budget stops the turn before another model request`() {
        val coordinator = ChatExecutionCoordinator(ChatExecutionLimits(maxSteps = 2))
        val guard = admitted(coordinator)
        guard.recordStep()
        guard.recordStep()
        val reason = guard.shouldStop()
        assertNotNull(reason)
        assertEquals(AgentGoalStatus.BUDGET_EXHAUSTED, guard.goalStatus)
        // 同一轮重复检查不会换成别的原因
        assertEquals(reason, guard.shouldStop())
        assertTrue(guard.stopForBudget())
        assertEquals(0, coordinator.activeTurns())
    }

    @Test
    fun `wall clock timeout cancels the lease and becomes sticky`() {
        var now = 1_000L
        val coordinator = ChatExecutionCoordinator(
            limits = ChatExecutionLimits(timeoutMs = 1_000L),
            clockMs = { now },
        )
        val guard = admitted(coordinator)
        assertTrue(guard.shouldStop() == null)
        now += 1_000L
        val reason = guard.shouldStop()
        assertNotNull(reason)
        assertTrue(reason!!.contains("超过"))
        assertEquals(AgentGoalStatus.BUDGET_EXHAUSTED, guard.goalStatus)
        assertTrue(guard.stopForBudget())
        assertEquals(0, coordinator.activeTurns())
        assertFalse(guard.complete())
    }

    @Test
    fun `tool call budget stops after the configured number of calls`() {
        val coordinator = ChatExecutionCoordinator(ChatExecutionLimits(maxToolCalls = 2))
        val guard = admitted(coordinator)
        guard.recordToolResult(true)
        assertTrue(guard.shouldStop() == null)
        guard.recordToolResult(true)
        val reason = guard.shouldStop()
        assertNotNull(reason)
        assertTrue(reason!!.contains("工具调用"))
        assertTrue(guard.stopForBudget())
    }

    @Test
    fun `failure budget uses goal engine termination`() {
        val coordinator = ChatExecutionCoordinator(ChatExecutionLimits(maxFailures = 2))
        val guard = admitted(coordinator)
        guard.recordToolResult(false)
        assertTrue(guard.shouldStop() == null)
        guard.recordToolResult(false)
        val reason = guard.shouldStop()
        assertNotNull(reason)
        assertTrue(reason!!.contains("失败次数"))
        assertEquals(AgentGoalStatus.FAILED, guard.goalStatus)
        assertTrue(guard.stopForBudget())
        assertEquals(AgentGoalStatus.FAILED, guard.goalStatus)
        assertEquals(0, coordinator.activeTurns())
    }

    @Test
    fun `invalid objective falls back safely and limits reject bad values`() {
        val coordinator = ChatExecutionCoordinator()
        val guard = admitted(coordinator, objective = "   ")
        assertTrue(guard.shouldStop() == null)
        guard.complete()

        assertTrue(runCatching { ChatExecutionLimits(maxConcurrentTurns = 0) }.isFailure)
        assertTrue(runCatching { ChatExecutionLimits(timeoutMs = 0) }.isFailure)
        assertTrue(runCatching { ChatExecutionLimits(maxSteps = 0) }.isFailure)
    }
}
