package me.rerere.rikkahub.data.automation

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * 用 WorkManager 的 unique work 保证同一任务只有一个待执行实例。
 *
 * 不用 PeriodicWork：系统会把周期任务按 Doze 批处理、且最小 15 分钟，长周期会漂移。
 * 一次性任务执行完后再由 Worker 按 [AutomationTask.nextRunAtAfterCompletion] 预约下一次，
 * 这样每次触发的目标时刻都能被重新校准。
 */
object AutomationScheduler {
    private fun uniqueName(id: String) = "rm-automation-$id"

    fun schedule(
        context: Context,
        task: AutomationTask,
        now: Long = System.currentTimeMillis(),
        force: Boolean = false,
    ) {
        if (!task.isRunnable) {
            cancel(context, task.id)
            return
        }
        val delay = (task.nextRunAt - now).coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<AutomationTaskWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    AutomationTaskWorker.KEY_TASK_ID to task.id,
                    AutomationTaskWorker.KEY_FORCE_RUN to force,
                )
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueName(task.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /** 用户手动「立即运行」：跳过条件/事件门禁，明确表达这一次就是要跑。 */
    fun runNow(context: Context, task: AutomationTask) {
        schedule(context, task.copy(nextRunAt = System.currentTimeMillis()), force = true)
    }

    /**
     * 远程任务轮询：不复用 nextRunAt（它仍是任务的下一次业务触发时刻），
     * 只按退避时间把同一个 Worker 再排一次。REPLACE 保证同一任务不会并行轮询。
     */
    fun scheduleRemotePoll(context: Context, task: AutomationTask, delayMs: Long) {
        val request = OneTimeWorkRequestBuilder<AutomationTaskWorker>()
            .setInitialDelay(delayMs.coerceAtLeast(1_000), TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    AutomationTaskWorker.KEY_TASK_ID to task.id,
                    AutomationTaskWorker.KEY_REMOTE_POLL to true,
                )
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueName(task.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueName(id))
    }
}
