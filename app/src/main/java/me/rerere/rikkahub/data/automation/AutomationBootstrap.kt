package me.rerere.rikkahub.data.automation

import android.content.Context
import kotlinx.coroutines.flow.first

/**
 * 应用启动后重排所有可运行任务。
 *
 * WorkManager 本身会跨重启保留队列，但用户清除后台、系统清数据或升级后 unique work 可能丢失；
 * 数据库里的 nextRunAt 才是任务事实。重排用 REPLACE，不会产生重复实例。
 */
class AutomationBootstrap(
    private val repository: AutomationTaskRepository,
    private val context: Context,
) {
    suspend fun rescheduleAll() {
        repository.tasks.first()
            .filter { it.isRunnable }
            .forEach { AutomationScheduler.schedule(context, it) }
    }
}
