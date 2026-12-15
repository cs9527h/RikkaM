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
    private val remoteStore: RemoteNodeStore? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun rescheduleAll() {
        val tasks = repository.tasks.first()
        // 远程任务的长任务可能跑几小时，不能按本地 30 分钟判死；有活跃 jobId 就继续轮询。
        val remoteBindings = remoteStore?.bindings().orEmpty()
            .filterNot { it.terminal }
            .associateBy { it.taskId }
        recoverStaleRuns(tasks, protectedIds = remoteBindings.keys)
        val specs = triggerStore.specs()
        tasks.filter { it.isRunnable }
            .filter { task -> (specs[task.id]?.kind ?: AutomationTriggerKind.TIME) != AutomationTriggerKind.EVENT }
            .forEach { task ->
                if (remoteBindings.containsKey(task.id)) {
                    AutomationScheduler.scheduleRemotePoll(context, task, delayMs = 1_000)
                } else {
                    AutomationScheduler.schedule(context, task)
                }
            }
    }

    /** 处理进程死亡留下的 RUNNING 行；返回被恢复的任务 id。 */
    suspend fun recoverStaleRuns(
        tasks: List<AutomationTask>? = null,
        now: Long = clock(),
        protectedIds: Set<String> = emptySet(),
    ): List<String> {
        val rows = tasks ?: repository.tasks.first()
        val stale = rows.filter { it.id !in protectedIds && AutomationReliability.isStaleRunning(it, now) }
        stale.forEach { repository.markInterrupted(it.id) }
        return stale.map { it.id }
    }
}
