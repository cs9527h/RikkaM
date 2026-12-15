package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference
import kotlin.uuid.Uuid

/**
 * RM3-087：运行中取消的收尾契约。
 *
 * 真实长轮次里 stopGeneration 会 join ChatService 的生成 job。这里覆盖：协程已被取消仍要
 * 完成收尾、停止抛错、停止一直不返回（有界等待超时）、没有会话四类边界。
 */
class AutomationCancellationTest {
    @Test
    fun `cancel still stops the chat round and marks the task interrupted`() = runBlocking {
        val conversationId = Uuid.random()
        val stopped = AtomicReference<Uuid?>()
        var interrupted = false

        // UNDISPATCHED：先真正进入协程体并挂起，再取消；默认调度会在首次执行前就被取消。
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                AutomationCancellation.handle(
                    conversationId = conversationId,
                    stopGeneration = { stopped.set(it) },
                    markInterrupted = { interrupted = true },
                )
                throw cancelled
            }
        }
        job.cancelAndJoin()

        assertEquals(conversationId, stopped.get())
        assertTrue(interrupted)
    }

    @Test
    fun `stop failure never skips the interrupted state`() = runBlocking {
        var interrupted = false
        // UNDISPATCHED：先真正进入协程体并挂起，再取消；默认调度会在首次执行前就被取消。
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                val confirmed = AutomationCancellation.handle(
                    conversationId = Uuid.random(),
                    stopGeneration = { error("engine already gone") },
                    markInterrupted = { interrupted = true },
                )
                assertFalse("停止抛错不能报告为已停住", confirmed)
                throw cancelled
            }
        }
        job.cancelAndJoin()
        assertTrue(interrupted)
    }

    @Test
    fun `hung stop times out and still marks the task interrupted`() = runTest {
        var interrupted = false

        val confirmed = AutomationCancellation.handle(
            conversationId = Uuid.random(),
            stopGeneration = { delay(60_000) },
            markInterrupted = { interrupted = true },
            stopTimeoutMillis = 1_000,
        )

        assertFalse("超时不能被当成已确认停住", confirmed)
        assertTrue(interrupted)
    }

    @Test
    fun `no conversation still records interruption`() = runBlocking {
        var interrupted = false
        val confirmed = AutomationCancellation.handle(
            conversationId = null,
            stopGeneration = { error("must not be called") },
            markInterrupted = { interrupted = true },
        )
        assertFalse(confirmed)
        assertTrue(interrupted)
    }
}