package me.rerere.rikkahub.ui.components.file

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 预览加载的超时语义：超时只停止等待，不能等不可中断的阻塞解析返回，
 * 并且取消要能真正传到解析里，让 DOCX/PDF 之类的大文件解析停下来。
 */
class ManagedPreviewLoadTest {

    @Test
    fun `fast load returns the loaded value`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val result = loadWithPreviewTimeout(scope, 5_000) { "ready" }
            assertFalse(result.timedOut)
            assertEquals("ready", result.valueOrNull)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `blocking load times out without waiting for the parse to return`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val startedAt = System.nanoTime()
            val result = loadWithPreviewTimeout(scope, 200) {
                started.countDown()
                // 模拟不可中断的阻塞解析：协程取消不会打断这里的等待。
                release.await(10, TimeUnit.SECONDS)
                "late"
            }
            val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
            assertTrue("超时应立即返回，实际 ${elapsedMillis}ms", result.timedOut)
            assertNull(result.valueOrNull)
            assertTrue("超时不能等阻塞解析返回，实际 ${elapsedMillis}ms", elapsedMillis < 3_000)
            assertTrue("解析应已启动", started.await(2, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            scope.cancel()
        }
    }

    @Test
    fun `timeout cancels a cancellation aware parse`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val observedCancellation = CountDownLatch(1)
        try {
            val result = loadWithPreviewTimeout(scope, 100) {
                try {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        Thread.sleep(5)
                    }
                } catch (cancelled: CancellationException) {
                    observedCancellation.countDown()
                    throw cancelled
                }
            }
            assertTrue(result.timedOut)
            assertTrue(
                "超时后解析必须观察到取消并停止",
                observedCancellation.await(5, TimeUnit.SECONDS),
            )
        } finally {
            scope.cancel()
        }
    }
}
