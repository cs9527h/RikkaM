package me.rerere.rikkahub.data.automation

import android.content.Context
import kotlinx.coroutines.flow.first

/**
 * 应用启动后重排所有可运行任务。
 *
 * WorkManager 本身会跨重启保留队列，但用户清除后台、系统清数据或升级后 unique work 可能丢失；
 * 数据库里的 nextRunAt 才是任务事实。重排用 REPLACE，不会产生重复实例。
 *
 * 事件任务不参与重排：它们等的是一次真实事件，启动时补跑等于凭空触发。
 * 上次进程在 RUNNING 中死亡的任务（超过 [AutomationReliability.STALE_RUNNING_MS]）
 * 先改回已排程，再按原 nextRunAt 重新入队。
 */
class AutomationBootstrap(
    private val repository: AutomationTaskRepository,
    private val context: Context,
    private val triggerStore: AutomationTriggerStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun rescheduleAll() {
        val tasks = repository.tasks.first()
        recoverStaleRuns(tasks)
        val specs = triggerStore.specs()
        tasks.filter { it.isRunnable }
            .filter { task -> (specs[task.id]?.kind ?: AutomationTriggerKind.TIME) != AutomationTriggerKind.EVENT }
            .forEach { AutomationScheduler.schedule(context, it) }
    }

    /** 处理进程死亡留下的 RUNNING 行；返回被恢复的任务 id。 */
    suspend fun recoverStaleRuns(
        tasks: List<AutomationTask>? = null,
        now: Long = clock(),
    ): List<String> {
        val rows = tasks ?: repository.tasks.first()
        val stale = rows.filter { AutomationReliability.isStaleRunning(it, now) }
        stale.forEach { repository.markInterrupted(it.id) }
        return stale.map { it.id }
    }
}
