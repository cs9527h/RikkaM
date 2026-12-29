package me.rerere.rikkahub.data.ai.rm4

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm422LatencyTraceTest {

    @After
    fun tearDown() {
        Rm422LatencyTrace.clear()
        Rm422LatencyTrace.setEnabled(false)
    }

    @Test
    fun `stage elapsed and deltas are computed safely`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        trace.begin("turn-1")
        trace.mark("turn-1", Rm422LatencyTrace.Stage.SEND_TAP)
        trace.mark("turn-1", Rm422LatencyTrace.Stage.CONTEXT_ASSEMBLY)
        trace.mark("turn-1", Rm422LatencyTrace.Stage.REQUEST_SENT)
        trace.finish("turn-1")

        val snapshot = trace.snapshot().single()
        assertEquals(4, snapshot.stages.size) // 含 COMPLETED
        assertTrue(snapshot.completed)
        assertTrue(snapshot.totalElapsedMs >= 0)

        var previousElapsed = -1L
        for (mark in snapshot.stages) {
            assertTrue("elapsed non-negative", mark.elapsedMs >= 0)
            assertTrue("delta non-negative", mark.deltaMs >= 0)
            assertTrue("elapsed monotonic", mark.elapsedMs >= previousElapsed)
            previousElapsed = mark.elapsedMs
        }
        // 第一条 delta 等于距 begin 的 elapsed
        assertEquals(snapshot.stages.first().elapsedMs, snapshot.stages.first().deltaMs)
        assertTrue(snapshot.totalElapsedMs >= snapshot.stages.last().elapsedMs)
    }

    @Test
    fun `mark and finish without begin are ignored safely`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        // 未 begin：不抛异常，也不落记录。
        trace.mark("ghost", Rm422LatencyTrace.Stage.REQUEST_SENT)
        trace.finish("ghost")
        assertTrue(trace.snapshot().isEmpty())
    }

    @Test
    fun `duplicate stage keeps first occurrence`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        trace.begin("turn-dup")
        trace.mark("turn-dup", Rm422LatencyTrace.Stage.REQUEST_SENT)
        trace.mark("turn-dup", Rm422LatencyTrace.Stage.REQUEST_SENT)
        trace.mark("turn-dup", Rm422LatencyTrace.Stage.REQUEST_SENT)

        val snapshot = trace.snapshot().single()
        assertEquals(1, snapshot.stages.count { it.stage == Rm422LatencyTrace.Stage.REQUEST_SENT })
    }

    @Test
    fun `out of order marks do not throw and stay non-negative`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        trace.begin("turn-ooo")
        trace.mark("turn-ooo", Rm422LatencyTrace.Stage.COMPLETED)
        trace.mark("turn-ooo", Rm422LatencyTrace.Stage.FIRST_CONTENT_TOKEN)
        trace.mark("turn-ooo", Rm422LatencyTrace.Stage.SEND_TAP)

        val snapshot = trace.snapshot().single()
        assertEquals(3, snapshot.stages.size)
        snapshot.stages.forEach {
            assertTrue(it.elapsedMs >= 0)
            assertTrue(it.deltaMs >= 0)
        }
    }

    @Test
    fun `buffer evicts oldest turn at capacity`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        repeat(Rm422LatencyTrace.MAX_TURNS) { index ->
            trace.begin("turn-$index")
            trace.finish("turn-$index")
        }
        // 再多一轮：最旧的 turn-0 应被淘汰。
        trace.begin("turn-overflow")
        trace.finish("turn-overflow")

        val snapshots = trace.snapshot()
        assertEquals(Rm422LatencyTrace.MAX_TURNS, snapshots.size)
        val hashes = snapshots.map { it.turnIdHash }.toSet()
        // 每轮哈希互不相同；原始 turnId 文本不进入快照。
        assertEquals(Rm422LatencyTrace.MAX_TURNS, hashes.size)
        assertFalse(hashes.any { it.contains("turn-") })
    }

    @Test
    fun `clear removes all records`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        trace.begin("turn-clear")
        trace.mark("turn-clear", Rm422LatencyTrace.Stage.REQUEST_SENT)
        trace.clear()
        assertTrue(trace.snapshot().isEmpty())
    }

    @Test
    fun `disabled trace records nothing and returns empty snapshot`() {
        val trace = Rm422LatencyTrace
        assertFalse(trace.isEnabled())
        trace.begin("turn-disabled")
        trace.mark("turn-disabled", Rm422LatencyTrace.Stage.REQUEST_SENT)
        trace.finish("turn-disabled")
        assertTrue(trace.snapshot().isEmpty())

        // 开启后同一轮可重新开始记录。
        trace.setEnabled(true)
        trace.begin("turn-enabled")
        trace.mark("turn-enabled", Rm422LatencyTrace.Stage.FIRST_CONTENT_TOKEN)
        assertEquals(1, trace.snapshot().size)
    }

    @Test
    fun `snapshot never retains raw turnId or message content`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        val secret = "conversation-secret-email@example.com"
        trace.begin(secret)
        trace.finish(secret)

        val snapshot = trace.snapshot().single()
        // 只存截断哈希：长度固定、不等于原始 turnId。
        assertEquals(12, snapshot.turnIdHash.length)
        assertNotEquals(secret, snapshot.turnIdHash)
        assertFalse(snapshot.turnIdHash.contains("example.com"))

        // 不同 id 得到不同哈希（哈希碰撞在 12 位截断下概率可忽略）。
        trace.begin("another-id")
        trace.finish("another-id")
        val hashes = trace.snapshot().map { it.turnIdHash }.toSet()
        assertEquals(2, hashes.size)
    }

    @Test
    fun `turnId combines conversation and discriminator without exposing raw parts`() {
        val first = Rm422LatencyTrace.turnId("conv-1", "msg-1")
        val second = Rm422LatencyTrace.turnId("conv-1", "msg-2")
        val same = Rm422LatencyTrace.turnId("conv-1", "msg-1")
        assertEquals(first, same)
        assertNotEquals(first, second)
        // 缺失区分符退回稳定占位，不抛异常。
        assertEquals("rm422:conv-2:-", Rm422LatencyTrace.turnId("conv-2", null))
    }

    @Test
    fun `ensureBegin keeps existing record and early marks`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        trace.begin("turn-ensure")
        trace.mark("turn-ensure", Rm422LatencyTrace.Stage.SEND_TAP)
        // 链路补打点：已存在记录时不覆盖起点与早期阶段。
        trace.ensureBegin("turn-ensure")
        trace.mark("turn-ensure", Rm422LatencyTrace.Stage.REQUEST_SENT)

        val snapshot = trace.snapshot().single()
        val stages = snapshot.stages.map { it.stage }
        assertTrue(stages.contains(Rm422LatencyTrace.Stage.SEND_TAP))
        assertTrue(stages.contains(Rm422LatencyTrace.Stage.REQUEST_SENT))
    }

    @Test
    fun `ensureBegin starts a missing record safely`() {
        Rm422LatencyTrace.setEnabled(true)
        val trace = Rm422LatencyTrace
        trace.ensureBegin("turn-missing")
        trace.mark("turn-missing", Rm422LatencyTrace.Stage.CONTEXT_ASSEMBLY)
        assertEquals(1, trace.snapshot().size)
    }

    @Test
    fun `disabled ensureBegin and marks record nothing`() {
        val trace = Rm422LatencyTrace
        assertFalse(trace.isEnabled())
        trace.ensureBegin("turn-off")
        trace.mark("turn-off", Rm422LatencyTrace.Stage.CONTEXT_ASSEMBLY)
        trace.finish("turn-off")
        assertTrue(trace.snapshot().isEmpty())
    }
}