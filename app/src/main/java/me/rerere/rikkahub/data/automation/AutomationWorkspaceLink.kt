package me.rerere.rikkahub.data.automation

import android.content.Context

/**
 * 自动化任务与项目（工作区）的联动。
 *
 * 任务只记录 `PROJECT:<workspaceId>` 这一个事实来源：项目被真删时不用猜哪些任务受影响，
 * 也不需要给任务表加列（v47 schema 已发布，能不加迁移就不加）。
 */
class AutomationWorkspaceLink(
    private val context: Context,
    private val repository: AutomationTaskRepository,
) {
    /** 停用项目任务并取消它们的队列；返回停用数量，便于调用方记录。 */
    suspend fun onWorkspaceDeleted(workspaceId: String): Int {
        val paused = repository.pauseTasksForWorkspace(workspaceId)
        paused.forEach { AutomationScheduler.cancel(context, it) }
        return paused.size
    }
}
