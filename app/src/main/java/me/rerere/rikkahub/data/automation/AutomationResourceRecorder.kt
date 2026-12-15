package me.rerere.rikkahub.data.automation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class AutomationRunMetrics(
    val taskId: String,
    val startedAt: Long,
    val finishedAt: Long,
    /** 这次运行原定的触发时刻，用来算 Doze/省电策略造成的唤醒延迟。 */
    val scheduledAt: Long,
    val durationMs: Long,
    val wakeDelayMs: Long,
    val batteryStart: Int? = null,
    val batteryEnd: Int? = null,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val success: Boolean,
    val category: String = AutomationFailureCategory.UNKNOWN.name,
)

data class AutomationResourceSummary(
    val runs: Int = 0,
    val averageDurationMs: Long = 0,
    val averageWakeDelayMs: Long = 0,
    val maxWakeDelayMs: Long = 0,
    val batteryDrop: Int = 0,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
)

/**
 * RM3-090 的资源与调度误差台账。每次运行一行 JSONL，保留最近 100 次；
 * 只记录可解释的数字，不采模型名、提示词或结果正文。
 *
 * 费用口径：这里记录 usage_record 实际写入的 prompt/completion token，不臆造货币单价；
 * 用户要换算费用时按自己模型的单价乘即可。
 */
class AutomationResourceRecorder(
    private val root: File,
    private val maxRecords: Int = MAX_RECORDS,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(root, "resource-runs.jsonl")

    fun append(metrics: AutomationRunMetrics) {
        file.parentFile?.mkdirs()
        runCatching {
            file.appendText(json.encodeToString(AutomationRunMetrics.serializer(), metrics) + "\n")
            val lines = file.readLines()
            if (lines.size > maxRecords) {
                file.writeText(lines.takeLast(maxRecords).joinToString("\n", postfix = "\n"))
            }
        }
    }

    fun read(taskId: String): List<AutomationRunMetrics> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines()
                .filter { it.isNotBlank() }
                .mapNotNull {
                    runCatching { json.decodeFromString(AutomationRunMetrics.serializer(), it) }.getOrNull()
                }
                .filter { it.taskId == taskId }
                .sortedByDescending { it.finishedAt }
        }.getOrDefault(emptyList())
    }

    fun summary(taskId: String): AutomationResourceSummary {
        val rows = read(taskId)
        if (rows.isEmpty()) return AutomationResourceSummary()
        val battery = rows.mapNotNull { row ->
            val start = row.batteryStart ?: return@mapNotNull null
            val end = row.batteryEnd ?: return@mapNotNull null
            (start - end).coerceAtLeast(0)
        }
        return AutomationResourceSummary(
            runs = rows.size,
            averageDurationMs = rows.sumOf { it.durationMs } / rows.size,
            averageWakeDelayMs = rows.sumOf { it.wakeDelayMs } / rows.size,
            maxWakeDelayMs = rows.maxOf { it.wakeDelayMs },
            batteryDrop = battery.sum(),
            promptTokens = rows.sumOf { it.promptTokens },
            completionTokens = rows.sumOf { it.completionTokens },
        )
    }

    fun forget(taskId: String) {
        if (!file.isFile) return
        runCatching {
            val kept = file.readLines().filter { line ->
                !line.contains("\"taskId\":\"" + taskId + "\"")
            }
            file.writeText(kept.joinToString("\n", postfix = if (kept.isEmpty()) "" else "\n"))
        }
    }

    companion object {
        const val MAX_RECORDS = 100
    }
}