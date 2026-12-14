package me.rerere.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 自动化中心的一条持久化任务。
 *
 * 调度信息用绝对毫秒存：一次性任务在 DST 切换或改时区后仍指向同一个真实时刻；
 * 周期任务则按间隔向后推，不依赖本地日历。`source` 记录任务由谁创建，便于以后区分
 * 用户手工、项目或智能体委派，当前统一写 USER。
 */
@Entity(
    tableName = "automation_task",
    indices = [Index(value = ["status"]), Index(value = ["next_run_at"])]
)
data class AutomationTaskEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("title")
    val title: String,
    @ColumnInfo("prompt")
    val prompt: String,
    @ColumnInfo("assistant_id")
    val assistantId: String,
    @ColumnInfo("schedule_type")
    val scheduleType: String,
    @ColumnInfo("next_run_at")
    val nextRunAt: Long,
    /** 周期任务的间隔；一次性任务为 null */
    @ColumnInfo("interval_minutes")
    val intervalMinutes: Int?,
    /** 任务创建时所在时区，只用于展示，不参与计算 */
    @ColumnInfo("zone_id")
    val zoneId: String,
    @ColumnInfo("status")
    val status: String,
    @ColumnInfo("enabled")
    val enabled: Boolean,
    @ColumnInfo("source")
    val source: String,
    @ColumnInfo("conversation_id")
    val conversationId: String?,
    @ColumnInfo("last_run_at")
    val lastRunAt: Long?,
    @ColumnInfo("last_result")
    val lastResult: String?,
    @ColumnInfo("last_error")
    val lastError: String?,
    @ColumnInfo("created_at")
    val createdAt: Long,
    @ColumnInfo("updated_at")
    val updatedAt: Long,
)
