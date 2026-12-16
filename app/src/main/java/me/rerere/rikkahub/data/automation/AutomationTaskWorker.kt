package me.rerere.rikkahub.data.automation

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import me.rerere.common.util.formatExceptionForLog
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.db.AppDatabase
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 自动化任务的真实执行链：WorkManager → 新建会话 → ChatService 入队并等待这一轮结束
 * → 写回结果/下一次触发 → 通知。
 *
 * 没有自动重试：任务提示词可能已经对工作区产生副作用，重复跑比失败更危险；
 * 失败会保留错误，用户可在中心里手动「立即运行」。
 */
class AutomationTaskWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params), KoinComponent {
    private val repository: AutomationTaskRepository by inject()
    private val chatService: ChatService by inject()
    private val conversationRepository: ConversationRepository by inject()
    private val settingsStore: SettingsStore by inject()
    private val runHistory: AutomationRunHistory by inject()
    private val triggerStore: AutomationTriggerStore by inject()
    private val deviceState: AutomationDeviceStateReader by inject()
    private val remoteStore: RemoteNodeStore by inject()
    private val remoteRunner: RemoteTaskRunner by inject()
    private val resources: AutomationResourceRecorder by inject()
    private val database: AppDatabase by inject()

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_TASK_ID) ?: return Result.success()
        val task = repository.get(id) ?: return Result.success()
        if (!task.isRunnable) return Result.success()
        if (!projectStillAvailable(task)) {
            // 项目没了就别再拿旧助手跑：固定作用域失效时安全停用，保留记录给用户看。
            repository.pauseForMissingProject(id)
            val note = notifyAndNote(task, success = false, text = "所属项目已删除或助手已解绑，任务已停用。")
            runHistory.append(
                runHistory.record(
                    task,
                    success = false,
                    summary = null,
                    error = "所属项目已删除或助手已解绑，任务已停用",
                    note = note,
                )
            )
            return Result.success()
        }

        val startedAt = System.currentTimeMillis()
        val scheduledAt = task.nextRunAt
        val batteryStart = runCatching { deviceState.read().batteryPercent }.getOrNull()
        val remoteBinding = remoteStore.binding(id)
        if (remoteBinding != null) {
            return runRemote(task, remoteBinding)
        }
        val spec = triggerStore.spec(id)
        val forced = inputData.getBoolean(KEY_FORCE_RUN, false)
        when (if (forced) AutomationTriggerKind.TIME else spec.kind) {
            AutomationTriggerKind.EVENT -> {
                // 只有事件监控真正投递过才算触发；启动重排或遗留队列里的旧 work 不能直接跑。
                val fired = triggerStore.consumeEvent(id, startedAt)
                if (fired == null || fired != spec.event) return Result.success()
            }
            AutomationTriggerKind.CONDITION -> {
                val gate = AutomationTriggerEvaluator.evaluate(spec, deviceState.read())
                triggerStore.recordGate(id, gate, startedAt)
                if (!gate.passed) {
                    val firstDeferred = triggerStore.deferStart(id, startedAt)
                    if (AutomationTriggerEvaluator.deferExpired(firstDeferred, startedAt)) {
                        repository.pauseForConditionTimeout(id, "条件 24 小时未满足（${gate.reason}），任务已暂停")
                        val note = notifyAndNote(
                            task,
                            success = false,
                            text = "条件 24 小时未满足，任务已暂停：${gate.reason}",
                        )
                        runHistory.append(
                            runHistory.record(
                                task,
                                success = false,
                                summary = null,
                                error = "条件 24 小时未满足：${gate.reason}",
                                note = listOfNotNull("任务已暂停", note).joinToString("；"),
                                deferred = true,
                            )
                        )
                    } else {
                        repository.deferForCondition(
                            id,
                            startedAt + AutomationTriggerEvaluator.RECHECK_INTERVAL_MS,
                        )
                        repository.get(id)?.let { AutomationScheduler.schedule(applicationContext, it, startedAt) }
                        runHistory.append(
                            runHistory.record(
                                task,
                                success = false,
                                summary = null,
                                error = "条件未满足：${gate.reason}",
                                note = "已延期，稍后重新检查条件",
                                deferred = true,
                            )
                        )
                    }
                    return Result.success()
                }
                triggerStore.clearDeferred(id)
            }
            AutomationTriggerKind.TIME -> Unit
        }
        repository.markRunning(id, startedAt)
        val report = triggerStore.report(id)
        var conversationId: kotlin.uuid.Uuid? = task.conversationId?.let { kotlin.uuid.Uuid.parse(it) }
        try {
            val activeConversationId = conversationId ?: createConversation(task.assistantId).also {
                repository.attachConversation(id, it.toString())
            }
            conversationId = activeConversationId
            val reply = withTimeout(TIMEOUT_MILLIS) {
                chatService.enqueueVoiceMessage(
                    activeConversationId,
                    AutomationReportPolicy.composePrompt(task.prompt, report),
                ).await()
            }
            val reportProblem = AutomationReportPolicy.verify(reply, report)
            if (reportProblem != null) {
                repository.markFailure(id, reportProblem)
                val note = notifyAndNote(task, success = false, text = "报告未通过来源校验：$reportProblem")
                runHistory.append(
                    runHistory.record(task, success = false, summary = null, error = reportProblem, note = note)
                )
                recordResources(task, startedAt, scheduledAt, batteryStart, conversationId, success = false, category = "UNKNOWN")
                return Result.success()
            }
            // 事件任务的节奏由下一次事件决定，不能沿用周期任务的间隔。
            val next = if (spec.kind == AutomationTriggerKind.EVENT) null else task.nextRunAtAfterCompletion()
            val updated = repository.markSuccess(id, reply, next)
            if (updated != null && next != null) {
                AutomationScheduler.schedule(applicationContext, updated)
            }
            val text = reply?.takeIf { it.isNotBlank() } ?: "任务已完成，但没有返回文本。"
            triggerStore.touchRun(id)
            val note = notifyAndNote(task, success = true, text = text)
            runHistory.append(runHistory.record(task, success = true, summary = text, error = null, note = note))
            recordResources(task, startedAt, scheduledAt, batteryStart, conversationId, success = true, category = "UNKNOWN")
        } catch (cancelled: CancellationException) {
            // WorkManager 取消只停 Worker 协程；聊天轮次还在 ChatService 自己的 job 里跑。
            // 用 NonCancellable 显式停掉这一轮，避免界面显示「已取消」但模型继续产生副作用。
            val stopConfirmed = AutomationCancellation.handle(
                conversationId = conversationId,
                stopGeneration = { chatService.stopGeneration(it) },
                markInterrupted = { repository.markInterrupted(id) },
            )
            if (!stopConfirmed) {
                Log.w(TAG, "自动任务 $id 已标记中断，但停止生成未在时限内确认；不自动重放")
            }
            recordResources(task, startedAt, scheduledAt, batteryStart, conversationId, success = false, category = "CANCELLED")
            throw cancelled
        } catch (error: Throwable) {
            val message = formatExceptionForLog("automation.task", error)
            Log.w(TAG, message)
            repository.markFailure(id, message)
            val note = notifyAndNote(task, success = false, text = "任务执行失败：$message")
            runHistory.append(runHistory.record(task, success = false, summary = null, error = message, note = note))
            recordResources(task, startedAt, scheduledAt, batteryStart, conversationId, success = false, category = "UNKNOWN")
        }
        return Result.success()
    }

    /**
     * 远程任务的一次轮询。Worker 不在 doWork 里等待几小时：拿到“还在跑”就按退避
     * 再入队一次；进程死了，下次启动由 [AutomationBootstrap] 重新排期，jobId 不变。
     */
    private suspend fun runRemote(task: AutomationTask, binding: RemoteJobBinding): Result {
        val report = triggerStore.report(task.id)
        val outcome = try {
            remoteRunner.poll(task, binding, report)
        } catch (cancelled: CancellationException) {
            // 显式取消（WorkManager cancel / 用户删除）才走到这里；进程被杀不会执行 catch。
            remoteRunner.cancelRemote(task)
            repository.markInterrupted(task.id)
            throw cancelled
        }
        return when (outcome) {
            is RemoteRunOutcome.PollLater -> {
                AutomationScheduler.scheduleRemotePoll(applicationContext, task, outcome.delayMs)
                Result.success()
            }
            is RemoteRunOutcome.Finished -> {
                AutomationNotification.notify(
                    applicationContext,
                    task,
                    success = outcome.success,
                    text = outcome.text,
                )
                if (outcome.success) {
                    repository.get(task.id)?.let { updated ->
                        if (updated.enabled && updated.status == AutomationTaskStatus.SCHEDULED) {
                            AutomationScheduler.schedule(applicationContext, updated)
                        }
                    }
                }
                Result.success()
            }
        }
    }

    /** 一次运行结束后落一行资源台账；查询/写盘失败都不能影响任务本身。 */
    private suspend fun recordResources(
        task: AutomationTask,
        startedAt: Long,
        scheduledAt: Long,
        batteryStart: Int?,
        conversationId: kotlin.uuid.Uuid?,
        success: Boolean,
        category: String,
    ) {
        runCatching {
            val finishedAt = System.currentTimeMillis()
            val usage = conversationId?.let { id ->
                database.usageRecordDao().getTotalsForConversation(id.toString(), startedAt, finishedAt)
            }
            val batteryEnd = runCatching { deviceState.read().batteryPercent }.getOrNull()
            resources.append(
                AutomationRunMetrics(
                    taskId = task.id,
                    startedAt = startedAt,
                    finishedAt = finishedAt,
                    scheduledAt = scheduledAt,
                    durationMs = (finishedAt - startedAt).coerceAtLeast(0),
                    wakeDelayMs = (startedAt - scheduledAt).coerceAtLeast(0),
                    batteryStart = batteryStart,
                    batteryEnd = batteryEnd,
                    promptTokens = usage?.promptTokens ?: 0,
                    completionTokens = usage?.completionTokens ?: 0,
                    success = success,
                    category = category,
                )
            )
        }
    }

    /** 通知发不出去时在运行历史里留下可读说明，历史记录本身不受通知权限影响。 */
    private fun notifyAndNote(task: AutomationTask, success: Boolean, text: String): String? {
        val sent = AutomationNotification.notify(applicationContext, task, success, text)
        return if (sent) null else "通知未授权或不可用，已跳过通知"
    }

    /** 项目来源的任务要求助手仍然绑在同一个工作区；用户手工任务不受影响。 */
    private fun projectStillAvailable(task: AutomationTask): Boolean {
        val workspaceId = task.sourceWorkspaceId ?: return true
        val assistant = runCatching {
            settingsStore.settingsFlow.value.getAssistantById(kotlin.uuid.Uuid.parse(task.assistantId))
        }.getOrNull() ?: return false
        return assistant.workspaceId?.toString() == workspaceId
    }

    private suspend fun createConversation(assistantId: String): kotlin.uuid.Uuid {
        val id = kotlin.uuid.Uuid.random()
        conversationRepository.insertConversation(
            Conversation(
                id = id,
                assistantId = kotlin.uuid.Uuid.parse(assistantId),
                messageNodes = emptyList(),
            )
        )
        return id
    }

    companion object {
        const val KEY_TASK_ID = "automation_task_id"
        const val KEY_FORCE_RUN = "automation_force_run"
        const val KEY_REMOTE_POLL = "automation_remote_poll"
        private const val TAG = "AutomationTaskWorker"
        private const val TIMEOUT_MILLIS = 15 * 60 * 1000L
    }
}
