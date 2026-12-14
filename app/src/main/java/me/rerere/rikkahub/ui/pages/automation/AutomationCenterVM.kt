package me.rerere.rikkahub.ui.pages.automation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.automation.AutomationScheduleType
import me.rerere.rikkahub.data.automation.AutomationScheduler
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.AutomationTaskRepository
import me.rerere.rikkahub.data.automation.AutomationTriggerInfo
import me.rerere.rikkahub.data.automation.AutomationTriggerKind
import me.rerere.rikkahub.data.automation.AutomationReportConfig
import me.rerere.rikkahub.data.automation.AutomationTriggerSpec
import me.rerere.rikkahub.data.automation.AutomationTriggerStore

class AutomationCenterVM(
    private val repository: AutomationTaskRepository,
    private val context: Context,
    private val runHistory: me.rerere.rikkahub.data.automation.AutomationRunHistory,
    private val triggerStore: AutomationTriggerStore,
) : ViewModel() {
    val tasks = repository.tasks.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    /** 触发条件与最近一次检查结果，卡片上直接展示，用户能看懂为什么还没跑。 */
    val triggers = repository.tasks
        .map { list -> list.associate { it.id to triggerStore.info(it.id) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap<String, AutomationTriggerInfo>())

    fun create(
        title: String,
        prompt: String,
        assistantId: String,
        scheduleType: AutomationScheduleType,
        runAt: Long,
        intervalMinutes: Int?,
        source: String = me.rerere.rikkahub.data.automation.SOURCE_USER,
        trigger: AutomationTriggerSpec = AutomationTriggerSpec(),
        report: AutomationReportConfig = AutomationReportConfig(),
    ) {
        viewModelScope.launch {
            val task = repository.create(title, prompt, assistantId, scheduleType, runAt, intervalMinutes, source)
            triggerStore.put(task.id, trigger)
            if (!report.isDefault) triggerStore.putReport(task.id, report)
            // 事件任务不预先排期：等真实事件到达由 AutomationEventMonitor 入队。
            if (trigger.kind != AutomationTriggerKind.EVENT) {
                AutomationScheduler.schedule(context, task)
            }
        }
    }

    fun setEnabled(task: AutomationTask, enabled: Boolean) {
        viewModelScope.launch {
            val updated = repository.setEnabled(task.id, enabled) ?: return@launch
            if (enabled && triggerStore.spec(task.id).kind != AutomationTriggerKind.EVENT) {
                AutomationScheduler.schedule(context, updated)
            } else if (!enabled) {
                AutomationScheduler.cancel(context, task.id)
            }
        }
    }

    fun runNow(task: AutomationTask) {
        viewModelScope.launch {
            val updated = repository.setEnabled(task.id, true) ?: return@launch
            AutomationScheduler.runNow(context, updated.copy(nextRunAt = System.currentTimeMillis()))
        }
    }

    fun cancel(task: AutomationTask) {
        viewModelScope.launch {
            repository.cancel(task.id)
            AutomationScheduler.cancel(context, task.id)
        }
    }


    fun delete(task: AutomationTask) {
        viewModelScope.launch {
            AutomationScheduler.cancel(context, task.id)
            repository.delete(task.id)
            runHistory.forget(task.id)
            triggerStore.remove(task.id)
        }
    }

    /** 运行历史在应用私有目录里，打开弹窗时读一次即可。 */
    fun history(task: AutomationTask): List<me.rerere.rikkahub.data.automation.AutomationRunRecord> =
        runHistory.read(task.id)
}
