package me.rerere.rikkahub.ui.pages.browser

import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.automation.AutomationFailureCategory
import me.rerere.rikkahub.data.automation.AutomationRunHistory
import me.rerere.rikkahub.data.automation.AutomationRunRecord
import me.rerere.rikkahub.data.automation.classifyAutomationFailure

/** 浏览器 run 的生命周期阶段。 */
enum class BrowserRunPhase(val code: String, val label: String) {
    START("START", "开始"),
    STOP("STOP", "停止"),
    FINISH("FINISH", "结束"),
}

/**
 * 浏览器 run 事件。[toHistoryRecord] 把它映射到现有的 [AutomationRunRecord]：
 * 自动化中心的「历史」面板读的就是这份结构，浏览器 run 因此能复用同一套展示与失败分类，
 * 不需要给已经发布的 v47 schema 加表。
 */
@Serializable
data class BrowserRunEvent(
    val runId: String,
    val phase: String,
    val atMillis: Long,
    val source: String = "",
    val steps: Int = 0,
    val failures: Int = 0,
    val detail: String = "",
) {
    fun toHistoryRecord(): AutomationRunRecord = when (phase) {
        BrowserRunPhase.START.code -> AutomationRunRecord(
            taskId = BrowserRunReporter.taskIdFor(runId),
            finishedAt = atMillis,
            success = true,
            summary = "开始 · 来源 $source",
        )

        BrowserRunPhase.STOP.code -> AutomationRunRecord(
            taskId = BrowserRunReporter.taskIdFor(runId),
            finishedAt = atMillis,
            success = false,
            summary = "停止 · 已执行 $steps 步",
            error = "已取消：用户停止（已执行 $steps 步）",
            category = AutomationFailureCategory.CANCELLED.name,
        )

        else -> AutomationRunRecord(
            taskId = BrowserRunReporter.taskIdFor(runId),
            finishedAt = atMillis,
            success = failures == 0 && detail.isBlank(),
            summary = "结束 · $steps 步 · $failures 失败",
            error = detail.takeIf { it.isNotBlank() },
            category = if (failures == 0 && detail.isBlank()) {
                AutomationFailureCategory.UNKNOWN.name
            } else {
                classifyAutomationFailure(detail).name
            },
        )
    }
}

/**
 * 把浏览器 run 的开始/停止/结束写进 [AutomationRunHistory]（每个 run 一份 JSONL）。
 *
 * 用文件而不是 Room：v47 已经发布，加表要新版本 + 迁移矩阵；运行历史是可丢弃的诊断信息，
 * 和现有自动化任务历史放在同一套结构里即可复用「历史」界面与失败分类。
 */
class BrowserRunReporter(
    private val history: AutomationRunHistory,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun start(runId: String, source: String): BrowserRunEvent = emit(
        BrowserRunEvent(runId = runId, phase = BrowserRunPhase.START.code, atMillis = clock(), source = source),
    )

    fun stop(runId: String, steps: Int, detail: String = ""): BrowserRunEvent = emit(
        BrowserRunEvent(runId = runId, phase = BrowserRunPhase.STOP.code, atMillis = clock(), steps = steps, detail = detail),
    )

    fun finish(runId: String, steps: Int, failures: Int, error: String? = null): BrowserRunEvent = emit(
        BrowserRunEvent(
            runId = runId,
            phase = BrowserRunPhase.FINISH.code,
            atMillis = clock(),
            steps = steps,
            failures = failures,
            detail = error.orEmpty(),
        ),
    )

    fun records(runId: String): List<AutomationRunRecord> = history.read(taskIdFor(runId))

    private fun emit(event: BrowserRunEvent): BrowserRunEvent {
        history.append(event.toHistoryRecord())
        return event
    }

    companion object {
        /** 复用 AutomationRunHistory 的文件名规则，同时避免把任意 runId 直接拼进路径。 */
        fun taskIdFor(runId: String): String {
            val filtered = runId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            return "browser-" + filtered.ifEmpty { "anonymous" }.take(48)
        }
    }
}