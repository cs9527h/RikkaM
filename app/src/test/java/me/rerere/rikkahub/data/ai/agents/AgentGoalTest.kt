package me.rerere.rikkahub.data.ai.agents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentGoalTest {
    private fun plan(vararg statuses: AgentStepStatus): AgentPlan {
        var plan: AgentPlan? = null
        val steps = statuses.mapIndexed { index, status ->
            AgentPlanStep(id = "s$index", title = "step $index", status = status)
        }
        AgentPlanner.propose(plan, steps, AgentPlanTrigger.MANUAL, "init").getOrThrow().also { plan = it }
        return plan!!
    }

    @Test
    fun `evaluates active completed failed and terminal goals`() {
        val goal = AgentGoalEngine.start("g1", "finish the task", maxSteps = 2, maxFailures = 2).getOrThrow()
        assertEquals(AgentGoalStatus.ACTIVE, AgentGoalEngine.evaluate(goal, null, 0, 0).status)
        assertEquals(AgentGoalStatus.BUDGET_EXHAUSTED, AgentGoalEngine.evaluate(goal, plan(AgentStepStatus.DONE), 2, 0).status)
        assertEquals(AgentGoalStatus.FAILED, AgentGoalEngine.evaluate(goal, plan(AgentStepStatus.PENDING), 0, 2).status)
        assertEquals(AgentGoalStatus.ACTIVE, AgentGoalEngine.evaluate(goal, plan(AgentStepStatus.PENDING), 0, 0).status)
        assertEquals(AgentGoalStatus.COMPLETED, AgentGoalEngine.evaluate(goal, plan(AgentStepStatus.DONE, AgentStepStatus.SKIPPED), 1, 0).status)
        val blockedPlan = AgentPlanner.propose(
            null,
            listOf(
                AgentPlanStep("s0", "first", status = AgentStepStatus.FAILED),
                AgentPlanStep("s1", "second", dependsOn = listOf("s0"), status = AgentStepStatus.PENDING),
            ),
            AgentPlanTrigger.FAILURE, "step failed",
        ).getOrThrow()
        assertEquals(AgentGoalStatus.FAILED, AgentGoalEngine.evaluate(goal, blockedPlan, 1, 1).status)
        val cancelled = AgentGoalEngine.transition(goal, AgentGoalStatus.CANCELLED)!!
        assertEquals("目标已处于终态：CANCELLED", AgentGoalEngine.evaluate(cancelled, plan(AgentStepStatus.DONE), 0, 0).reason)
        assertNull(AgentGoalEngine.transition(cancelled, AgentGoalStatus.COMPLETED))
    }

    @Test
    fun `rejects invalid goals and negative counters`() {
        assertTrue(AgentGoalEngine.start("bad id", "x").isFailure)
        assertTrue(AgentGoalEngine.start("g", " ").isFailure)
        assertTrue(AgentGoalEngine.start("g", "x", maxSteps = 0).isFailure)
        val goal = AgentGoalEngine.start("g", "x").getOrThrow()
        assertTrue(runCatching { AgentGoalEngine.evaluate(goal, null, -1, 0) }.exceptionOrNull() is IllegalArgumentException)
    }
}
