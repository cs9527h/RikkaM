package me.rerere.rikkahub.ui.pages.automation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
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
import me.rerere.rikkahub.data.automation.RemoteJobBinding
import me.rerere.rikkahub.data.automation.RemoteNodeConfig
import me.rerere.rikkahub.data.automation.RemoteNodeStore
import me.rerere.rikkahub.data.automation.RemoteTaskRunner

class AutomationCenterVM(
    private val repository: AutomationTaskRepository,
    private val context: Context,
    private val runHistory: me.rerere.rikkahub.data.automation.AutomationRunHistory,
    private val triggerStore: AutomationTriggerStore,
    private val remoteStore: RemoteNodeStore,
    private val remoteRunner: RemoteTaskRunner,
    private val remoteClient: me.rerere.rikkahub.data.automation.RemoteTaskClient,
    private val resources: me.rerere.rikkahub.data.automation.AutomationResourceRecorder,
) : ViewModel() {
    // 避免把 Activity Context 长期保存在 ViewModel 中；调度只需应用级 Context。
    private val appContext: Context = context.applicationContext ?: context

    val tasks = repository.tasks.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList(),
    )

    private val _remoteNodes = MutableStateFlow(remoteStore.nodes())
    val remoteNodes = _remoteNodes.asStateFlow()

    private val _remoteBindings = MutableStateFlow(remoteStore.bindings())
    val remoteBindings = _remoteBindings.asStateFlow()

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
        remoteNodeId: String? = null,
        remoteDeadlineMinutes: Int = REMOTE_DEFAULT_DEADLINE_MINUTES,
    ) {
        viewModelScope.launch {
            val task = repository.create(title, prompt, assistantId, scheduleType, runAt, intervalMinutes, source)
            triggerStore.put(task.id, trigger)
            if (!report.isDefault) triggerStore.putReport(task.id, report)
            if (remoteNodeId != null) {
                // 远程任务把“节点 + jobId + 截止时间”写进独立 JSON，本地只负责轮询。
                val deadline = System.currentTimeMillis() +
                    remoteDeadlineMinutes.coerceIn(15, MAX_REMOTE_DEADLINE_MINUTES).toLong() * 60_000L
                try {
                    remoteStore.bind(task.id, remoteNodeId, deadline)
                } catch (error: Throwable) {
                    repository.markFailure(task.id, error.message ?: "节点不可用")
                    return@launch
                }
                refreshRemote()
                AutomationScheduler.scheduleRemotePoll(appContext, task, delayMs = 1_000)
            } else if (trigger.kind != AutomationTriggerKind.EVENT) {
                AutomationScheduler.schedule(appContext, task)
            }
        }
    }

    fun addRemoteNode(name: String, baseUrl: String, token: String, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { remoteStore.addNode(name, baseUrl, token) }
                .onSuccess { refreshRemote() }
                .onFailure { onError(it.message ?: "无法添加节点") }
        }
    }

    /** 撤销凭据：节点侧通知失败也继续删本地 token，并停掉所有绑定任务。 */
    fun revokeRemoteNode(node: RemoteNodeConfig) {
        viewModelScope.launch {
            val token = remoteStore.token(node.id)
            if (token != null) {
                runCatching { remoteClient.revoke(node.baseUrl, token, node.tokenId) }
            }
            val affected = remoteStore.revokeNode(node.id)
            affected.forEach { binding ->
                repository.markFailure(binding.taskId, "节点凭据已撤销，任务已停止")
                AutomationScheduler.cancel(appContext, binding.taskId)
                remoteStore.clearBinding(binding.taskId)
            }
            refreshRemote()
        }
    }

    fun removeRemoteNode(node: RemoteNodeConfig) {
        viewModelScope.launch {
            remoteStore.bindings().filter { it.nodeId == node.id }.forEach {
                remoteStore.clearBinding(it.taskId)
            }
            remoteStore.removeNode(node.id)
            refreshRemote()
        }
    }

    private fun refreshRemote() {
        _remoteNodes.value = remoteStore.nodes()
        _remoteBindings.value = remoteStore.bindings()
    }

    fun setEnabled(task: AutomationTask, enabled: Boolean) {
        viewModelScope.launch {
            val updated = repository.setEnabled(task.id, enabled) ?: return@launch
            if (enabled && triggerStore.spec(task.id).kind != AutomationTriggerKind.EVENT) {
                AutomationScheduler.schedule(appContext, updated)
            } else if (!enabled) {
                AutomationScheduler.cancel(appContext, task.id)
            }
        }
    }

    fun runNow(task: AutomationTask) {
        viewModelScope.launch {
            val updated = repository.setEnabled(task.id, true) ?: return@launch
            AutomationScheduler.runNow(appContext, updated.copy(nextRunAt = System.currentTimeMillis()))
        }
    }

    fun cancel(task: AutomationTask) {
        viewModelScope.launch {
            repository.cancel(task.id)
            AutomationScheduler.cancel(appContext, task.id)
            // 远程任务还要通知节点终止，否则手机取消了、服务器还在烧模型额度。
            remoteRunner.cancelRemote(task)
            refreshRemote()
        }
    }


    fun delete(task: AutomationTask) {
        viewModelScope.launch {
            AutomationScheduler.cancel(appContext, task.id)
            remoteRunner.cancelRemote(task)
            repository.delete(task.id)
            runHistory.forget(task.id)
            triggerStore.remove(task.id)
            resources.forget(task.id)
            refreshRemote()
        }
    }

    /** 运行历史在应用私有目录里，打开弹窗时读一次即可。 */
    fun history(task: AutomationTask): List<me.rerere.rikkahub.data.automation.AutomationRunRecord> =
        runHistory.read(task.id)

    fun resourceSummary(task: AutomationTask) = resources.summary(task.id)

    companion object {
        const val REMOTE_DEFAULT_DEADLINE_MINUTES = 6 * 60
        const val MAX_REMOTE_DEADLINE_MINUTES = 7 * 24 * 60
    }
}
