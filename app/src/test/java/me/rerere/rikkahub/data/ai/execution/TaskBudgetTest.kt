package me.rerere.rikkahub.data.ai.execution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskBudgetTest {
    @Test
    fun `stops when token cost time call or step budget is reached`() {
        var now = 1_000L
        val tracker = TaskBudgetTracker(
            TaskBudgetLimits(maxTokens = 100, maxCostMicros = 500, maxWallClockMs = 10_000, maxToolCalls = 2, maxSteps = 2),
            clockMs = { now },
        )
        assertTrue(tracker.check() is TaskBudgetDecision.Allowed)
        assertEquals(TaskBudgetDimension.TOKENS, (tracker.recordTokens(100) as TaskBudgetDecision.Exceeded).dimension)
        tracker.reset()
        assertEquals(TaskBudgetDimension.COST, (tracker.recordCost(501) as TaskBudgetDecision.Exceeded).dimension)
        tracker.reset()
        now = 12_000L
        assertEquals(TaskBudgetDimension.WALL_CLOCK, (tracker.check() as TaskBudgetDecision.Exceeded).dimension)
        tracker.reset()
        assertTrue(tracker.recordToolCall() is TaskBudgetDecision.Allowed)
        assertEquals(TaskBudgetDimension.TOOL_CALLS, (tracker.recordToolCall() as TaskBudgetDecision.Exceeded).dimension)
        tracker.reset()
        assertTrue(tracker.recordStep() is TaskBudgetDecision.Allowed)
        assertEquals(TaskBudgetDimension.STEPS, (tracker.recordStep() as TaskBudgetDecision.Exceeded).dimension)
    }

    @Test
    fun `enforces concurrency slots and releases them`() {
        val tracker = TaskBudgetTracker(TaskBudgetLimits(maxConcurrent = 2))
        assertTrue(tracker.acquireConcurrency() is TaskBudgetDecision.Allowed)
        assertTrue(tracker.acquireConcurrency() is TaskBudgetDecision.Allowed)
        val full = tracker.acquireConcurrency() as TaskBudgetDecision.Exceeded
        assertEquals(TaskBudgetDimension.CONCURRENCY, full.dimension)
        assertEquals(2, full.snapshot.activeConcurrency)
        tracker.releaseConcurrency()
        assertTrue(tracker.acquireConcurrency() is TaskBudgetDecision.Allowed)
        tracker.releaseConcurrency(); tracker.releaseConcurrency(); tracker.releaseConcurrency()
        assertEquals(0, tracker.snapshot().activeConcurrency)
        assertTrue(runCatching { TaskBudgetLimits(maxTokens = 0) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { TaskBudgetLimits(maxConcurrent = 0) }.exceptionOrNull() is IllegalArgumentException)
    }
}
