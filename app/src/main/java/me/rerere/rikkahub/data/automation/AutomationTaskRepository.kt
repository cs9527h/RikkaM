package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.rerere.rikkahub.data.db.dao.AutomationTaskDAO
import me.rerere.rikkahub.data.db.entity.AutomationTaskEntity
import java.time.ZoneId
import java.util.UUID

/**
 * 自动化任务的唯一读写入口。所有状态变更都重新读取当前行再写，避免界面和 Worker
 * 各自持有旧副本把对方的字段覆盖掉。
 */
class AutomationTaskRepository(
    private val dao: AutomationTaskDAO,
) {
    val tasks: Flow<List<AutomationTask>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun get(id: String): AutomationTask? = dao.getById(id)?.toDomain()

    suspend fun create(
        title: String,
        prompt: String,
        assistantId: String,
        scheduleType: AutomationScheduleType,
        runAt: Long,
        intervalMinutes: Int? = null,
        source: String = SOURCE_USER,
    ): AutomationTask {
        require(title.isNotBlank()) { "title required" }
        require(prompt.isNotBlank()) { "prompt required" }
        require(UUID.fromString(assistantId).toString().isNotBlank()) { "assistant required" }
        val now = System.currentTimeMillis()
        val task = AutomationTask(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            prompt = prompt.trim(),
            assistantId = assistantId,
            scheduleType = scheduleType,
            nextRunAt = initialNextRunAt(now, runAt, scheduleType),
            intervalMinutes = intervalMinutes?.takeIf { scheduleType == AutomationScheduleType.INTERVAL }
                ?.coerceAtLeast(MIN_INTERVAL_MINUTES),
            zoneId = ZoneId.systemDefault().id,
            status = AutomationTaskStatus.SCHEDULED,
            enabled = true,
            source = source,
            conversationId = null,
            lastRunAt = null,
            lastResult = null,
            lastError = null,
            createdAt = now,
            updatedAt = now,
        )
        dao.insert(task.toEntity())
        return task
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = mutate(id) {
        it.copy(enabled = enabled, status = if (enabled) AutomationTaskStatus.SCHEDULED else AutomationTaskStatus.PAUSED)
    }

    suspend fun cancel(id: String) = mutate(id) {
        it.copy(enabled = false, status = AutomationTaskStatus.CANCELLED)
    }

    /**
     * 项目被永久删除后调用：该项目来源的任务全部停用，保留行与最近结果，便于用户看到发生了什么。
     * 返回被停用的任务 id，调用方据此取消 WorkManager 队列。
     */
    suspend fun pauseTasksForWorkspace(workspaceId: String): List<String> {
        val prefix = projectSource(workspaceId)
        val now = System.currentTimeMillis()
        return dao.listBySource(prefix).mapNotNull { row ->
            val current = row.toDomain()
            if (!current.enabled && current.status == AutomationTaskStatus.PAUSED) return@mapNotNull null
            dao.update(
                current.copy(
                    enabled = false,
                    status = AutomationTaskStatus.PAUSED,
                    lastError = "所属项目已删除，任务已停用",
                    updatedAt = now,
                ).toEntity()
            )
            current.id
        }
    }

    /** 执行时发现项目作用域已失效：停用任务并留下原因，不删除行。 */
    suspend fun pauseForMissingProject(id: String) = mutate(id) {
        it.copy(
            enabled = false,
            status = AutomationTaskStatus.PAUSED,
            lastError = "所属项目已删除或助手已解绑，任务已停用",
        )
    }

    suspend fun delete(id: String) {
        dao.delete(id)
    }

    suspend fun markRunning(id: String, now: Long = System.currentTimeMillis()) = mutate(id) {
        it.copy(status = AutomationTaskStatus.RUNNING, lastRunAt = now, lastError = null)
    }

    suspend fun markSuccess(id: String, result: String?, nextRunAt: Long?, now: Long = System.currentTimeMillis()) = mutate(id) {
        it.copy(
            status = if (nextRunAt != null) AutomationTaskStatus.SCHEDULED else AutomationTaskStatus.SUCCEEDED,
            nextRunAt = nextRunAt ?: it.nextRunAt,
            lastResult = result?.take(MAX_RESULT_CHARS),
            lastError = null,
            updatedAt = now,
        )
    }

    /** 条件未满足：不改 enabled，只把下一次检查推到 15 分钟后，状态仍是已排程。 */
    suspend fun deferForCondition(id: String, nextCheckAt: Long, now: Long = System.currentTimeMillis()) = mutate(id) {
        it.copy(status = AutomationTaskStatus.SCHEDULED, nextRunAt = nextCheckAt, lastError = null, updatedAt = now)
    }

    /** 条件 24 小时都没满足：停用并保留原因，防止后台无限空转。 */
    suspend fun pauseForConditionTimeout(id: String, reason: String, now: Long = System.currentTimeMillis()) = mutate(id) {
        it.copy(
            enabled = false,
            status = AutomationTaskStatus.PAUSED,
            lastError = reason.take(MAX_ERROR_CHARS),
            updatedAt = now,
        )
    }

    suspend fun attachConversation(id: String, conversationId: String) = mutate(id) {
        it.copy(conversationId = conversationId)
    }

    suspend fun markFailure(id: String, error: String, now: Long = System.currentTimeMillis()) = mutate(id) {
        it.copy(
            status = AutomationTaskStatus.FAILED,
            lastError = error.take(MAX_ERROR_CHARS),
            updatedAt = now,
        )
    }

    /** 远程任务轮询期间只更新可见进度，状态保持 RUNNING，不触发重排。 */
    suspend fun updateRemoteProgress(id: String, note: String, now: Long = System.currentTimeMillis()) = mutate(id) {
        it.copy(status = AutomationTaskStatus.RUNNING, lastError = note.take(MAX_ERROR_CHARS), updatedAt = now)
    }

    suspend fun markInterrupted(id: String) = mutate(id) {
        if (it.status == AutomationTaskStatus.CANCELLED) it
        else it.copy(status = AutomationTaskStatus.SCHEDULED, lastError = "执行被系统中断")
    }

    private suspend fun mutate(id: String, block: (AutomationTask) -> AutomationTask): AutomationTask? {
        val current = dao.getById(id)?.toDomain() ?: return null
        val changed = block(current).copy(updatedAt = System.currentTimeMillis())
        dao.update(changed.toEntity())
        return changed
    }

    companion object {
        private const val MAX_RESULT_CHARS = 4_000
        private const val MAX_ERROR_CHARS = 500
    }
}
