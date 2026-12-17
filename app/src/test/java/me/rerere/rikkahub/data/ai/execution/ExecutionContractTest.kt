package me.rerere.rikkahub.data.ai.execution

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ExecutionContractTest {
    private class FakeAdapter(
        override val adapterId: String,
        val backend: ExecutionBackend = ExecutionBackend.NATIVE,
        override val capabilities: ExecutionCapabilities = ExecutionCapabilities(backend),
        val behavior: suspend (ExecutionRequest) -> ExecutionOutcome = { ExecutionOutcome.Success("ok") },
    ) : ExecutionAdapter {
        val cancels = AtomicInteger(0)
        override suspend fun execute(request: ExecutionRequest): ExecutionOutcome = behavior(request)
        override suspend fun cancel(requestId: String): Boolean {
            cancels.incrementAndGet()
            return true
        }
    }

    private fun req(tool: String = "a", id: String = "r1", timeout: Long = 1000, max: Int = 100) =
        ExecutionRequest(id, tool, timeoutMs = timeout, maxOutputChars = max)

    @Test
    fun `routes each backend and exposes declared capabilities`() = runBlocking {
        val native = FakeAdapter("native")
        val mcp = FakeAdapter("mcp", ExecutionBackend.REMOTE_MCP,
            ExecutionCapabilities(ExecutionBackend.REMOTE_MCP, supportsCancel = true, requiresNetwork = true, requiresUserApproval = true))
        val local = FakeAdapter("local", ExecutionBackend.LOCAL_ADAPTER)
        val gateway = UnifiedExecutionGateway(listOf(native, mcp, local))
        assertEquals(ExecutionBackend.REMOTE_MCP, gateway.capabilities("mcp")?.backend)
        assertTrue(gateway.capabilities("mcp")!!.requiresUserApproval)
        assertTrue(gateway.capabilities("mcp")!!.requiresNetwork)
        assertNotNull(gateway.capabilities("local"))
        for (name in listOf("native", "mcp", "local")) {
            val result = gateway.execute(name, req(name, id = "id-$name")) as ExecutionOutcome.Success
            assertEquals("ok", result.output)
        }
        val missing = gateway.execute("missing", req("missing")) as ExecutionOutcome.Failure
        assertEquals(ExecutionErrorCode.NOT_AVAILABLE, missing.error.code)
        val mismatch = gateway.execute("native", req("mcp")) as ExecutionOutcome.Failure
        assertEquals(ExecutionErrorCode.INVALID_ARGUMENT, mismatch.error.code)
    }

    @Test
    fun `timeout and cancellation call adapter cancel and map errors`() = runBlocking {
        val slow = FakeAdapter("slow", capabilities = ExecutionCapabilities(ExecutionBackend.NATIVE, supportsCancel = true)) {
            delay(500); ExecutionOutcome.Success("late")
        }
        val gateway = UnifiedExecutionGateway(listOf(slow))
        val timeout = gateway.execute("slow", req("slow", id = "t", timeout = 20)) as ExecutionOutcome.Failure
        assertEquals(ExecutionErrorCode.TIMEOUT, timeout.error.code)
        assertTrue(timeout.error.retryable)
        assertEquals(1, slow.cancels.get())

        val crashing = FakeAdapter("crash", behavior = { error("boom") })
        val failed = UnifiedExecutionGateway(listOf(crashing)).execute("crash", req("crash")) as ExecutionOutcome.Failure
        assertEquals(ExecutionErrorCode.ADAPTER_FAILURE, failed.error.code)
        assertTrue(runCatching { req("slow", timeout = 0) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `enforces output bound and rejects duplicate adapters`() = runBlocking {
        val big = FakeAdapter("big", capabilities = ExecutionCapabilities(ExecutionBackend.LOCAL_ADAPTER, maxOutputChars = 10)) {
            ExecutionOutcome.Success("abcdefghijklmnopqrstuvwxyz")
        }
        val gateway = UnifiedExecutionGateway(listOf(big))
        val result = gateway.execute("big", req("big", max = 50)) as ExecutionOutcome.Success
        assertEquals("abcdefghij", result.output)
        assertTrue(result.truncated)
        val failed = runCatching { UnifiedExecutionGateway(listOf(FakeAdapter("x"), FakeAdapter("x"))) }.exceptionOrNull()
        assertTrue(failed is IllegalArgumentException)
    }

    @Test
    fun `cancel only reports true for an active cancellable request`() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val active = object : ExecutionAdapter {
            override val adapterId = "active"
            override val capabilities = ExecutionCapabilities(ExecutionBackend.LOCAL_ADAPTER, supportsCancel = true)
            override suspend fun execute(request: ExecutionRequest): ExecutionOutcome {
                gate.await(); return ExecutionOutcome.Success("done")
            }
            override suspend fun cancel(requestId: String): Boolean { gate.complete(Unit); return true }
        }
        val uncancellable = FakeAdapter("plain", capabilities = ExecutionCapabilities(ExecutionBackend.NATIVE, supportsCancel = false))
        val gateway = UnifiedExecutionGateway(listOf(active, uncancellable))
        assertFalse(gateway.cancel("missing"))
        val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            gateway.execute("active", req("active", id = "live"))
        }
        delay(30)
        assertTrue(gateway.cancel("live"))
        job.join()
        assertFalse(gateway.cancel("live"))
    }
}
