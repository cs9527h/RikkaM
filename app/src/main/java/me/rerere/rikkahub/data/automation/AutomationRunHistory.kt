package me.rerere.rikkahub.data.automation

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** 失败分类：只按错误文本做粗分，够界面提示用户下一步（换网、检查密钥、等额度）。 */
enum class AutomationFailureCategory {
    NETWORK,
    AUTH,
    QUOTA,
    TIMEOUT,
    CANCELLED,
    UNKNOWN,
}

fun classifyAutomationFailure(message: String?): AutomationFailureCategory {
    val text = message.orEmpty().lowercase()
    return when {
        text.isBlank() -> AutomationFailureCategory.UNKNOWN
        "timeout" in text || "timed out" in text || "超时" in text -> AutomationFailureCategory.TIMEOUT
        "cancel" in text || "取消" in text || "中断" in text -> AutomationFailureCategory.CANCELLED
        "401" in text || "403" in text || "unauthor" in text || "api key" in text ||
            "forbidden" in text || "鉴权" in text || "密钥" in text -> AutomationFailureCategory.AUTH
        "429" in text || "quota" in text || "rate limit" in text || "额度" in text ||
            "insufficient" in text -> AutomationFailureCategory.QUOTA
        "network" in text || "connect" in text || "socket" in text || "dns" in text ||
            "unreachable" in text || "网络" in text -> AutomationFailureCategory.NETWORK
        else -> AutomationFailureCategory.UNKNOWN
    }
}

@Serializable
data class AutomationRunRecord(
    val taskId: String,
    val finishedAt: Long,
    val success: Boolean,
    /** 成功时的结果摘要；失败时为空 */
    val summary: String? = null,
    /** 失败时的错误原文（已截断） */
    val error: String? = null,
    val category: String = AutomationFailureCategory.UNKNOWN.name,
    /** 给用户的补充说明：延期原因、通知未授权等 */
    val note: String? = null,
    val deferred: Boolean = false,
)

/**
 * 每个任务一份 JSONL 运行历史。
 *
 * 用文件而不是数据库表：v47 schema 已发布，加表要新版本 + 迁移矩阵；历史只是可丢弃的
 * 诊断信息，放应用私有目录即可，删任务时顺手删文件。
 */
class AutomationRunHistory(
    private val root: File,
    private val maxRecords: Int = MAX_RECORDS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun append(record: AutomationRunRecord) {
        val file = fileFor(record.taskId)
        file.parentFile?.mkdirs()
        runCatching {
            val line = json.encodeToString(AutomationRunRecord.serializer(), record.copy(
                summary = record.summary?.take(MAX_SUMMARY_CHARS),
                error = record.error?.take(MAX_ERROR_CHARS),
                note = record.note?.take(MAX_ERROR_CHARS),
            ))
            file.appendText(line + "\n")
            trim(file)
        }
        // 历史写失败不影响任务本身：这里刻意吞掉 IO 异常。
    }

    fun read(taskId: String): List<AutomationRunRecord> {
        val file = fileFor(taskId)
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines()
                .filter { it.isNotBlank() }
                .mapIndexedNotNull { index, line ->
                    runCatching { json.decodeFromString(AutomationRunRecord.serializer(), line) }.getOrNull()
                        ?.let { index to it }
                }
                // 同一毫秒内开始/停止时 finishedAt 相同；用写入顺序兜底，后写的排前面。
                .sortedWith(
                    compareByDescending<Pair<Int, AutomationRunRecord>> { it.second.finishedAt }
                        .thenByDescending { it.first },
                )
                .map { it.second }
        }.getOrDefault(emptyList())
    }

    fun forget(taskId: String) {
        runCatching { fileFor(taskId).delete() }
    }

    fun record(
        task: AutomationTask,
        success: Boolean,
        summary: String?,
        error: String?,
        note: String? = null,
        deferred: Boolean = false,
    ): AutomationRunRecord = AutomationRunRecord(
        taskId = task.id,
        finishedAt = clock(),
        success = success,
        summary = summary,
        error = error,
        category = if (success) AutomationFailureCategory.UNKNOWN.name
        else classifyAutomationFailure(error).name,
        note = note,
        deferred = deferred,
    )

    private fun fileFor(taskId: String): File =
        File(root, taskId.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".jsonl")

    private fun trim(file: File) {
        val lines = file.readLines()
        if (lines.size <= maxRecords) return
        file.writeText(lines.takeLast(maxRecords).joinToString("\n", postfix = "\n"))
    }

    companion object {
        const val MAX_RECORDS = 20
        private const val MAX_SUMMARY_CHARS = 1_000
        private const val MAX_ERROR_CHARS = 500
    }
}
