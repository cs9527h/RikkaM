package me.rerere.rikkahub.ui.pages.automation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.automation.AutomationScheduleType
import me.rerere.rikkahub.data.automation.AutomationScheduler
import me.rerere.rikkahub.data.automation.AutomationTask
import me.rerere.rikkahub.data.automation.AutomationTaskRepository

class AutomationCenterVM(
    private val repository: AutomationTaskRepository,
    private val context: Context,
    private val runHistory: me.rerere.rikkahub.data.automation.AutomationRunHistory,
) : ViewModel() {
    val tasks = repository.tasks.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    fun create(
        title: String,
        prompt: String,
        assistantId: String,
        scheduleType: AutomationScheduleType,
        runAt: Long,
        intervalMinutes: Int?,
        source: String = me.rerere.rikkahub.data.automation.SOURCE_USER,
    ) {
        viewModelScope.launch {
            val task = repository.create(title, prompt, assistantId, scheduleType, runAt, intervalMinutes, source)
            AutomationScheduler.schedule(context, task)
        }
    }

    fun setEnabled(task: AutomationTask, enabled: Boolean) {
        viewModelScope.launch {
            val updated = repository.setEnabled(task.id, enabled) ?: return@launch
            if (enabled) AutomationScheduler.schedule(context, updated)
            else AutomationScheduler.cancel(context, task.id)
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
        }
    }

    /** 运行历史在应用私有目录里，打开弹窗时读一次即可。 */
    fun history(task: AutomationTask): List<me.rerere.rikkahub.data.automation.AutomationRunRecord> =
        runHistory.read(task.id)
}
