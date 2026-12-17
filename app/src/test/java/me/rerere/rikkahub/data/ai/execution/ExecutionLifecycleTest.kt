package me.rerere.rikkahub.data.ai.execution

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionLifecycleTest {
    @Test
    fun `enforces concurrency duplicates space and timeout`() {
        var now = 100L
        var bytes = 10L
        val manager = ExecutionLifecycleManager(
            ExecutionResourceLimits(maxConcurrency = 2, maxOutputChars = 5, timeoutMs = 100, maxWorkspaceBytes = 100),
            clockMs = { now },
            workspaceBytes = { bytes },
        )
        val first = manager.acquire("r1", "shell") as LeaseAcquireResult.Acquired
        assertEquals(ExecutionLeaseState.ACTIVE, first.lease.state)
        assertTrue((manager.acquire("r1", "shell") as LeaseAcquireResult.Rejected).error.code == ExecutionErrorCode.INVALID_ARGUMENT)
        manager.acquire("r2", "web")
        val full = manager.acquire("r3", "web") as LeaseAcquireResult.Rejected
        assertEquals(ExecutionErrorCode.TOO_LARGE, full.error.code)
        assertTrue(full.error.retryable)
        manager.finish("r2")
        bytes = 101
        assertEquals(ExecutionErrorCode.TOO_LARGE, (manager.acquire("r3", "web") as LeaseAcquireResult.Rejected).error.code)
        bytes = 10
        now = 250
        assertTrue(manager.expireIfTimedOut("r1"))
        assertEquals(ExecutionLeaseState.CANCELLED, manager.stateOf("r1"))
        assertFalse(manager.expireIfTimedOut("r1"))
        val bounded = manager.boundOutput("abcdefgh")
        assertEquals("abcde", bounded.output)
        assertTrue(bounded.truncated)
        assertEquals(2, manager.pruneTerminal())
    }

    @Test
    fun `reconnect only revives disconnected leases and cancel is final`() {
        val manager = ExecutionLifecycleManager(ExecutionResourceLimits(2, 100, 10_000, 1000))
        manager.acquire("a", "t")
        assertFalse(manager.markReconnected("a"))
        assertTrue(manager.markDisconnected("a"))
        assertEquals(ExecutionLeaseState.DISCONNECTED, manager.stateOf("a"))
        assertTrue(manager.markReconnected("a"))
        assertEquals(ExecutionLeaseState.ACTIVE, manager.stateOf("a"))
        assertTrue(manager.cancel("a"))
        assertFalse(manager.cancel("a"))
        assertFalse(manager.markReconnected("a"))
        assertFalse(manager.finish("a"))
        assertEquals(0, manager.activeCount())
    }
}
