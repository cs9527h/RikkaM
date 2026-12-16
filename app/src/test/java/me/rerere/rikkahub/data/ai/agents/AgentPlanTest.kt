package me.rerere.rikkahub.data.ai.agents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentPlanTest {
    private fun step(id: String, deps: List<String> = emptyList(), status: AgentStepStatus = AgentStepStatus.PENDING) =
        AgentPlanStep(id = id, title = "Task $id", dependsOn = deps, status = status)

    @Test
    fun `validation rejects cycles unknown dependencies and duplicate ids`() {
        assertTrue(AgentPlanner.validate(listOf(step("a", listOf("b")), step("b", listOf("a"))))
            .any { it.contains("环") })
        assertTrue(AgentPlanner.validate(listOf(step("a", listOf("missing"))))
            .any { it.contains("不存在") })
        assertTrue(AgentPlanner.validate(listOf(step("a"), step("a", status = AgentStepStatus.DONE)))
            .any { it.contains("重复") })
        assertTrue(AgentPlanner.validate(listOf(step("a", status = AgentStepStatus.FAILED), step("b", listOf("a"), AgentStepStatus.DONE)))
            .any { it.contains("已失败") })
        assertTrue(AgentPlanner.validate(List(AgentPlanner.MAX_STEPS + 1) { step("s$it") })
            .any { it.contains("最多") })
    }

    @Test
    fun `ready and blocked steps follow dependency state`() {
        val plan = AgentPlan(steps = listOf(
            step("root", status = AgentStepStatus.DONE),
            step("ready", listOf("root")),
            step("failed", listOf("root"), AgentStepStatus.FAILED),
            step("blocked", listOf("failed")),
            step("downstream", listOf("blocked")),
        ))
        assertEquals(listOf("ready"), plan.readyStepIds)
        assertEquals(listOf("blocked", "downstream"), plan.blockedStepIds)
    }

    @Test
    fun `replan records failure and user change revisions with diffs`() {
        val initial = AgentPlanner.propose(null, listOf(step("a"), step("b", listOf("a"))), AgentPlanTrigger.MANUAL, "初始计划", now = 1).getOrThrow()
        assertEquals(1, initial.revision)
        val same = AgentPlanner.propose(initial, initial.steps, AgentPlanTrigger.MANUAL, "", now = 2).getOrThrow()
        assertEquals(1, same.revision)

        val failed = AgentPlanner.propose(
            initial,
            listOf(step("a", status = AgentStepStatus.FAILED), step("b", listOf("a")), step("c", listOf("b"))),
            AgentPlanTrigger.FAILURE,
            "a 执行失败，追加替代步骤",
            now = 3,
        ).getOrThrow()
        assertEquals(2, failed.revision)
        assertEquals(listOf("b", "c"), failed.blockedStepIds)
        assertEquals(emptyList<String>(), failed.readyStepIds)
        assertEquals(AgentPlanTrigger.FAILURE, failed.events.last().trigger)
        assertTrue(failed.events.last().summary.contains("新增=c"))

        val userChanged = AgentPlanner.propose(
            failed,
            listOf(step("a", status = AgentStepStatus.SKIPPED), step("alt")),
            AgentPlanTrigger.USER_CHANGE,
            "用户取消 a",
            now = 4,
        ).getOrThrow()
        assertEquals(3, userChanged.revision)
        assertEquals(AgentPlanTrigger.USER_CHANGE, userChanged.events.last().trigger)
        assertTrue(userChanged.events.last().summary.contains("移除=b,c"))
        assertTrue(AgentPlanner.propose(failed, failed.steps, AgentPlanTrigger.FAILURE, " ").isFailure)
    }

    @Test
    fun `store round trips bounds size and recovers from corrupt files`() {
        val dir = Files.createTempDirectory("agent-plan-test").toFile()
        try {
            val store = AgentPlanStore(dir)
            val plan = AgentPlanPlannerFactory.plan()
            assertTrue(store.save("00000000-0000-0000-0000-000000000001", plan))
            assertEquals(plan, store.load("00000000-0000-0000-0000-000000000001"))
            assertFalse(store.save("../escape", plan))
            assertNull(store.load("missing"))

            val corrupt = File(dir, "bad.json")
            corrupt.writeText("{not-json")
            assertNull(store.load("bad"))
            assertTrue(!corrupt.exists())

            val huge = plan.copy(steps = List(4000) { AgentPlanStep("id$it", "title " + "x".repeat(80)) })
            assertFalse(store.save("huge", huge))
            assertTrue(store.load("huge") == null)
        } finally {
            dir.deleteRecursively()
        }
    }
}

private object AgentPlanPlannerFactory {
    fun plan(): AgentPlan = AgentPlanner.propose(
        null,
        listOf(AgentPlanStep("a", "A"), AgentPlanStep("b", "B", listOf("a"))),
        AgentPlanTrigger.MANUAL,
        "test",
        now = 10,
    ).getOrThrow()
}
