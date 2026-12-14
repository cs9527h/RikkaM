package me.rerere.rikkahub.data.automation

import me.rerere.rikkahub.data.db.entity.AutomationTaskEntity
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

enum class AutomationScheduleType {
    ONE_TIME,
    INTERVAL,
}

enum class AutomationTaskStatus {
    SCHEDULED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    PAUSED,
    CANCELLED,
}

/**
 * 自动化中心的领域模型。数据库实体只负责持久化；界面和调度器都用这个类型，
 * 避免把字符串状态散落到各处。
 */
data class AutomationTask(
    val id: String,
    val title: String,
    val prompt: String,
    val assistantId: String,
    val scheduleType: AutomationScheduleType,
    val nextRunAt: Long,
    val intervalMinutes: Int?,
    val zoneId: String,
    val status: AutomationTaskStatus,
    val enabled: Boolean,
    val source: String,
    val conversationId: String?,
    val lastRunAt: Long?,
    val lastResult: String?,
    val lastError: String?,
    val createdAt: Long,
    val updatedAt: Long,
) {
    val isRunnable: Boolean
        get() = enabled && status != AutomationTaskStatus.CANCELLED && status != AutomationTaskStatus.PAUSED

    fun zone(): ZoneId = runCatching { ZoneId.of(zoneId) }.getOrDefault(ZoneId.systemDefault())
}

fun AutomationTaskEntity.toDomain(): AutomationTask = AutomationTask(
    id = id,
    title = title,
    prompt = prompt,
    assistantId = assistantId,
    scheduleType = AutomationScheduleType.valueOf(scheduleType),
    nextRunAt = nextRunAt,
    intervalMinutes = intervalMinutes,
    zoneId = zoneId,
    status = AutomationTaskStatus.valueOf(status),
    enabled = enabled,
    source = source,
    conversationId = conversationId,
    lastRunAt = lastRunAt,
    lastResult = lastResult,
    lastError = lastError,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun AutomationTask.toEntity(): AutomationTaskEntity = AutomationTaskEntity(
    id = id,
    title = title,
    prompt = prompt,
    assistantId = assistantId,
    scheduleType = scheduleType.name,
    nextRunAt = nextRunAt,
    intervalMinutes = intervalMinutes,
    zoneId = zoneId,
    status = status.name,
    enabled = enabled,
    source = source,
    conversationId = conversationId,
    lastRunAt = lastRunAt,
    lastResult = lastResult,
    lastError = lastError,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

/**
 * 完成一次运行后的下一次触发时刻。一次性任务返回 null；周期任务以「原定时刻 + 间隔」
 * 向后推，如果这个时刻已经过去（进程被杀、系统休眠、应用长期未打开），就从当前时刻
 * 重新起算，避免恢复后连续补跑一串过期任务。
 */
fun AutomationTask.nextRunAtAfterCompletion(now: Long = System.currentTimeMillis()): Long? {
    if (scheduleType == AutomationScheduleType.ONE_TIME) return null
    val interval = (intervalMinutes ?: return null).coerceAtLeast(MIN_INTERVAL_MINUTES)
    val step = TimeUnit.MINUTES.toMillis(interval.toLong())
    val scheduled = nextRunAt + step
    return if (scheduled > now) scheduled else now + step
}

/** 新建任务时的一次性/周期触发时刻；过去的一次性时间按立即执行处理。 */
fun initialNextRunAt(
    now: Long,
    runAt: Long,
    scheduleType: AutomationScheduleType,
): Long = if (scheduleType == AutomationScheduleType.ONE_TIME) {
    runAt.coerceAtLeast(now)
} else {
    runAt.coerceAtLeast(now)
}

fun formatRunAt(task: AutomationTask, epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(task.zone()).format(
        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    )

const val MIN_INTERVAL_MINUTES = 15

/** 任务来源。项目任务写成 PROJECT:<workspaceId>，项目被真删时据此安全停用。 */
const val SOURCE_USER = "USER"
const val SOURCE_PROJECT_PREFIX = "PROJECT:"

fun projectSource(workspaceId: String): String = SOURCE_PROJECT_PREFIX + workspaceId

/** 项目任务绑定到哪个工作区；用户手工任务返回 null。 */
val AutomationTask.sourceWorkspaceId: String?
    get() = source.removePrefix(SOURCE_PROJECT_PREFIX)
        .takeIf { source.startsWith(SOURCE_PROJECT_PREFIX) && it.isNotBlank() }

/**
 * 调度可靠性口径：进程在 RUNNING 中死亡时，数据库不会有任何回调，
 * 只能按 lastRunAt 判断“这个运行已经不可能还活着”，启动时统一改回可重试状态。
 */
object AutomationReliability {
    const val STALE_RUNNING_MS = 30 * 60 * 1000L

    fun isStaleRunning(task: AutomationTask, now: Long): Boolean {
        if (task.status != AutomationTaskStatus.RUNNING) return false
        val startedAt = task.lastRunAt ?: return true
        return now - startedAt >= STALE_RUNNING_MS
    }
}
