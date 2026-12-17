package me.rerere.rikkahub.data.ai.agents

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AgentOrchestrationTest {
    private fun policy() = AgentRolePolicy(
        defaultModelId = "default-model",
        roles = listOf(
            AgentRoleProfile(
                roleId = "researcher",
                modelId = "fast-model",
                allowedTools = setOf("search_web", "read_file"),
                maxConcurrentTasks = 2,
                maxOutputTokens = 2048,
            ),
            AgentRoleProfile(roleId = "reader", allowedTools = setOf("read_file")),
        ),
    )

    private fun task(
        role: String = "researcher",
        tools: List<String> = listOf("search_web"),
        timeoutMs: Long = 2000,
        input: String = "{\"query\":\"x\"}",
        id: String = "t1",
    ) = DelegatedTask(
        taskId = id,
        parentAgentId = "parent",
        childRoleId = role,
        objective = "研究主题",
        inputJson = input,
        allowedTools = tools,
        timeoutMs = timeoutMs,
    )

    @Test
    fun `concurrency gate bounds active tasks and releases on failure`() = runBlocking {
        val gate = AgentConcurrencyGate(2)
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val jobs = (1..6).map { index ->
            async(Dispatchers.Default) {
                runCatching {
                    gate.withPermit {
                        val now = active.incrementAndGet()
                        peak.updateAndGet { maxOf(it, now) }
                        delay(40)
                        active.decrementAndGet()
                        if (index == 3) error("boom") else index
                    }
                }
            }
        }
        val results = jobs.awaitAll()
        assertEquals(1, results.count { it.isFailure })
        assertTrue(peak.get() <= 2)
        assertEquals(0, gate.activeCount)
    }

    @Test
    fun `shared resource locks serialize multi-resource acquisition without deadlock`() = runBlocking {
        val locks = AgentResourceLocks()
        val inside = AtomicInteger(0)
        val maxInside = AtomicInteger(0)
        val jobs = (1..8).map { index ->
            async(Dispatchers.Default) {
                val resources = if (index % 2 == 0) listOf("db", "file") else listOf("file", "db")
                locks.withLocks(resources) {
                    maxInside.updateAndGet { maxOf(it, inside.incrementAndGet()) }
                    delay(20)
                    inside.decrementAndGet()
                }
            }
        }
        jobs.awaitAll()
        assertEquals(1, maxInside.get())
        // Independent resource can run concurrently with a different lock.
        val other = AtomicInteger(0)
        locks.withLock("cache") { other.set(1) }
        assertEquals(1, other.get())
    }

    @Test
    fun `role policy enforces explicit minimal permissions and model fallback`() {
        val p = policy()
        assertTrue(p.authorizeTool("researcher", "search_web"))
        assertFalse(p.authorizeTool("researcher", "delete_file"))
        assertFalse(p.authorizeTool("researcher", "*"))
        assertFalse(p.authorizeTool("unknown", "search_web"))
        assertEquals(listOf("read_file"), p.filterTools("reader", listOf("read_file", "write_file", "read_file")))
        assertEquals("fast-model", p.modelFor("researcher"))
        assertEquals("default-model", p.modelFor("reader"))
        assertEquals("custom", p.modelFor("reader", "custom"))
        assertEquals(2, p.concurrencyLimit("researcher", 8))
        assertEquals(1, p.concurrencyLimit("reader", 8))
        assertEquals(2, p.concurrencyLimit("researcher", 2))
    }

    @Test
    fun `delegation validates permissions returns structured result and consumes once`() = runBlocking {
        val registry = DelegationRegistry()
        val delegator = SubAgentDelegator(policy(), AgentConcurrencyGate(4), registry) { "\n{\"answer\":\"ok\"}\n" }
        val result = delegator.delegate(task())
        assertEquals(DelegationStatus.COMPLETED, result.status)
        assertEquals("{\"answer\":\"ok\"}", result.outputJson)
        assertEquals(result, registry.await("t1", 100))
        assertNotNull(registry.consume("t1"))
        assertNull(registry.consume("t1"))

        val rejected = delegator.delegate(task(tools = listOf("delete_file"), id = "bad-tool"))
        assertEquals(DelegationStatus.REJECTED, rejected.status)
        assertTrue(rejected.error!!.contains("delete_file"))
        assertEquals(DelegationStatus.REJECTED, delegator.delegate(task(input = "[1,2]", id = "bad-input")).status)
        assertEquals(DelegationStatus.REJECTED, delegator.delegate(task(timeoutMs = 0, id = "bad-time")).status)
        assertEquals(DelegationStatus.REJECTED, delegator.delegate(task(tools = listOf("*"), id = "wild")).status)
    }

    @Test
    fun `delegation enforces timeout output bounds and failures`() = runBlocking {
        val registry = DelegationRegistry()
        var delayMs = 300L
        var output = "{\"ok\":true}"
        val delegator = SubAgentDelegator(policy(), AgentConcurrencyGate(4), registry) {
            delay(delayMs)
            output
        }
        val timeout = delegator.delegate(task(timeoutMs = 30, id = "timeout"))
        assertEquals(DelegationStatus.TIMEOUT, timeout.status)
        assertNotNull(registry.consume("timeout"))

        delayMs = 0
        output = "not json"
        assertEquals(DelegationStatus.FAILED, delegator.delegate(task(id = "not-json")).status)
        output = "x".repeat(SubAgentDelegator.MAX_OUTPUT_BYTES + 1)
        assertEquals(DelegationStatus.FAILED, delegator.delegate(task(id = "too-big")).status)

        val throwing = SubAgentDelegator(policy(), AgentConcurrencyGate(4), registry) { error("child crashed") }
        val failed = throwing.delegate(task(id = "throwing"))
        assertEquals(DelegationStatus.FAILED, failed.status)
        assertTrue(failed.error!!.contains("child crashed"))
    }

    @Test
    fun `stress two hundred concurrent delegations stay within gate and all complete`() = runBlocking {
        val gate = AgentConcurrencyGate(8)
        val registry = DelegationRegistry()
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val delegator = SubAgentDelegator(policy(), gate, registry) { delegated ->
            val now = active.incrementAndGet()
            peak.updateAndGet { maxOf(it, now) }
            try {
                delay(2)
                "{\"taskId\":\"${delegated.taskId}\",\"ok\":true}"
            } finally {
                active.decrementAndGet()
            }
        }
        val results = (1..200).map { index ->
            async(Dispatchers.Default) {
                delegator.delegate(task(id = "stress-$index", timeoutMs = 5_000))
            }
        }.awaitAll()
        assertEquals(200, results.count { it.status == DelegationStatus.COMPLETED })
        assertTrue(peak.get() <= 8)
        assertEquals(0, gate.activeCount)
        assertEquals(200, results.map { it.taskId }.distinct().size)
    }
}
