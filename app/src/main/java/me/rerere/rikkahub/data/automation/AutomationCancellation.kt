package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.uuid.Uuid

/**
 * 运行中取消的收尾：WorkManager 取消只停 Worker 协程，聊天轮次还在 ChatService 自己的 job 里。
 * 这里在 NonCancellable 中显式停掉这一轮并把任务改回可重试状态，保证“取消”不会留下继续产生
 * 副作用的生成。
 */
object AutomationCancellation {
    suspend fun handle(
        conversationId: Uuid?,
        stopGeneration: suspend (Uuid) -> Unit,
        markInterrupted: suspend () -> Unit,
    ) = withContext(NonCancellable) {
        conversationId?.let { id -> runCatching { stopGeneration(id) } }
        markInterrupted()
    }
}
