package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.uuid.Uuid

/**
 * 运行中取消的收尾：WorkManager 取消只停 Worker 协程，聊天轮次还在 ChatService 自己的 job 里。
 * 这里在 NonCancellable 中显式停掉这一轮并把任务改回可重试状态，保证“取消”不会留下继续产生
 * 副作用的生成。
 *
 * 停止生成本身是「等 ChatService 的 job join」的挂起调用。真实长轮次里如果某个工具或网络
 * 流不响应取消，无限等待会让 WorkManager 的取消也永远收不了尾。这里给停止动作一个有界等待：
 * 超时后仍然 [markInterrupted]，让任务回到可重试状态，并在返回值里告诉调用方“这一轮是否
 * 确认停住”。超时不是成功，自动化中心据此把卡片标成“已中断，需手动重试”，不会自动重放。
 */
object AutomationCancellation {
    /** 单轮停止动作的最长等待时间；超过后按“已中断但未确认停住”处理。 */
    const val DEFAULT_STOP_TIMEOUT_MILLIS: Long = 15_000L

    /**
     * @return true 表示 [stopGeneration] 在超时内正常返回；false 表示没有会话、停止抛错或超时。
     * 无论返回值如何，[markInterrupted] 都会被执行。
     */
    suspend fun handle(
        conversationId: Uuid?,
        stopGeneration: suspend (Uuid) -> Unit,
        markInterrupted: suspend () -> Unit,
    ): Boolean = handle(
        conversationId = conversationId,
        stopGeneration = stopGeneration,
        markInterrupted = markInterrupted,
        stopTimeoutMillis = DEFAULT_STOP_TIMEOUT_MILLIS,
    )

    suspend fun handle(
        conversationId: Uuid?,
        stopGeneration: suspend (Uuid) -> Unit,
        markInterrupted: suspend () -> Unit,
        stopTimeoutMillis: Long,
    ): Boolean = withContext(NonCancellable) {
        val stopped = conversationId?.let { id ->
            withTimeoutOrNull(stopTimeoutMillis.coerceAtLeast(1L)) {
                try {
                    stopGeneration(id)
                    true
                } catch (cancelled: CancellationException) {
                    // 保留结构化并发的取消语义；这里已经在 NonCancellable 里，正常不会发生。
                    throw cancelled
                } catch (_: Throwable) {
                    false
                }
            }
        } ?: false
        markInterrupted()
        stopped
    }
}