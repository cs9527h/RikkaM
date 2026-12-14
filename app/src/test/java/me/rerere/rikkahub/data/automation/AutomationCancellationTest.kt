package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference
import kotlin.uuid.Uuid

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
                AutomationCancellation.handle(
                    conversationId = Uuid.random(),
                    stopGeneration = { error("engine already gone") },
                    markInterrupted = { interrupted = true },
                )
                throw cancelled
            }
        }
        job.cancelAndJoin()
        assertTrue(interrupted)
    }

    @Test
    fun `no conversation still records interruption`() = runBlocking {
        var interrupted = false
        AutomationCancellation.handle(
            conversationId = null,
            stopGeneration = { error("must not be called") },
            markInterrupted = { interrupted = true },
        )
        assertTrue(interrupted)
    }
}
