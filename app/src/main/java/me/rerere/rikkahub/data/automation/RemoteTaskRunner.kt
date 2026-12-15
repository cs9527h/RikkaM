package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class RemoteRunOutcome {
    /** 远程仍在跑/暂时失联：Worker 已结束，按 delay 再入队一次轮询。 */
    data class PollLater(val delayMs: Long, val note: String) : RemoteRunOutcome()
    data class Finished(val success: Boolean, val text: String) : RemoteRunOutcome()
}

/**
 * 一次远程轮询的完整决策。所有网络调用都在 IO 线程；状态落盘后才返回，
 * 进程在任意一步被杀，下一次启动都能按 jobId 继续，不会重复提交。
 */
class RemoteTaskRunner(
    private val repository: AutomationTaskRepository,
    private val store: RemoteNodeStore,
    private val client: RemoteTaskClient,
    private val history: AutomationRunHistory,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun poll(
        task: AutomationTask,
        binding: RemoteJobBinding,
        report: AutomationReportConfig,
    ): RemoteRunOutcome = withContext(Dispatchers.IO) {
        val now = clock()
        if (task.status == AutomationTaskStatus.CANCELLED) {
            store.clearBinding(task.id)
            return@withContext RemoteRunOutcome.Finished(false, "任务已取消")
        }
        if (binding.terminal) {
            return@withContext finishFailure(task, binding, binding.lastError ?: "远程任务已终止")
        }
        val node = store.node(binding.nodeId)
        if (node == null || node.revoked) {
            return@withContext finishFailure(task, binding, "节点已删除或凭据已撤销")
        }
        val token = store.token(binding.nodeId)
            ?: return@withContext finishFailure(task, binding, "节点令牌缺失或已撤销，请重新添加节点")
        if (now >= binding.deadlineAt) {
            client.cancel(node.baseUrl, token, binding.jobId)
            return@withContext finishFailure(task, binding, "远程任务超过最晚完成时间，已请求节点终止")
        }

        repository.markRunning(task.id, binding.submittedAt ?: now)
        var current = binding
        if (current.submittedAt == null) {
            val request = RemoteJobRequest(
                jobId = current.jobId,
                title = task.title,
                prompt = task.prompt,
                deadlineAt = current.deadlineAt,
                idempotencyKey = current.idempotencyKey,
            )
            when (val submitted = client.submit(node.baseUrl, token, request)) {
                is RemoteCallResult.Success -> {
                    current = current.copy(
                        submittedAt = now,
                        lastPolledAt = now,
                        lastState = submitted.value.state,
                        attempt = 0,
                        lastError = null,
                    )
                    store.update(current)
                }
                is RemoteCallResult.HttpError -> {
                    if (submitted.code in 400..499 && submitted.code != 408 && submitted.code != 429) {
                        return@withContext finishFailure(task, current, "节点拒绝任务（HTTP ${submitted.code}）：${submitted.message}")
                    }
                    return@withContext retryLater(task, current, "提交失败：HTTP ${submitted.code} ${submitted.message}", now)
                }
                is RemoteCallResult.NetworkError -> {
                    // 网络失败时节点可能已经收到请求；jobId 固定，下一次 PUT 是幂等的。
                    return@withContext retryLater(task, current, "节点暂时连不上：${submitted.message}", now)
                }
            }
        }

        when (val polled = client.status(node.baseUrl, token, current.jobId)) {
            is RemoteCallResult.Success -> {
                val status = polled.value
                val state = RemoteTaskProtocol.parseState(status.state)
                current = current.copy(
                    lastPolledAt = now,
                    lastState = state.name,
                    attempt = when {
                        state == RemoteJobState.RUNNING -> current.attempt + 1
                        state == RemoteJobState.QUEUED || state == RemoteJobState.PENDING -> 0
                        else -> current.attempt
                    },
                    lastError = null,
                )
                when (state) {
                    RemoteJobState.SUCCEEDED -> {
                        val result = RemoteTaskProtocol.sanitizeResult(status.result)
                        if (result.isNullOrBlank()) {
                            return@withContext finishFailure(task, current, "节点报告成功但没有返回内容")
                        }
                        val problem = AutomationReportPolicy.verify(result, report)
                        if (problem != null) {
                            return@withContext finishFailure(task, current, "报告未通过来源校验：$problem")
                        }
                        val next = task.nextRunAtAfterCompletion()
                        repository.markSuccess(task.id, result, next)
                        history.append(history.record(task, success = true, summary = result, error = null))
                        store.clearBinding(task.id)
                        return@withContext RemoteRunOutcome.Finished(true, result)
                    }
                    RemoteJobState.FAILED, RemoteJobState.EXPIRED, RemoteJobState.CANCELLED,
                    RemoteJobState.REVOKED -> {
                        return@withContext finishFailure(
                            task,
                            current,
                            RemoteTaskProtocol.sanitizeError(status.error) ?: "远程任务已终止（${state.name}）",
                        )
                    }
                    RemoteJobState.UNKNOWN -> {
                        return@withContext retryLater(task, current, "节点返回未知状态：${status.state}", now)
                    }
                    RemoteJobState.PENDING, RemoteJobState.QUEUED, RemoteJobState.RUNNING -> {
                        val note = buildString {
                            append("远程执行中")
                            if (status.progress in 1..99) append(" ${status.progress}%")
                            append(" · ${state.name}")
                        }
                        store.update(current)
                        repository.updateRemoteProgress(task.id, note)
                        return@withContext RemoteRunOutcome.PollLater(
                            delayMs = RemoteTaskProtocol.backoffMillis(current.attempt + 1, jitter = 0.25),
                            note = note,
                        )
                    }
                }
            }
            is RemoteCallResult.HttpError -> {
                if (polled.code == 404 && current.attempt < 2) {
                    // 节点丢失了 job（重装/清库）：用同一 jobId 重新 PUT，节点按幂等键去重。
                    current = current.copy(submittedAt = null, attempt = current.attempt + 1)
                    store.update(current)
                    return@withContext RemoteRunOutcome.PollLater(5_000, "节点上找不到任务，正在重新提交")
                }
                if (polled.code in 401..403) {
                    return@withContext finishFailure(task, current, "节点鉴权失败（HTTP ${polled.code}），请重新填写令牌")
                }
                return@withContext retryLater(task, current, "查询失败：HTTP ${polled.code} ${polled.message}", now)
            }
            is RemoteCallResult.NetworkError -> {
                return@withContext retryLater(task, current, "断连：${polled.message}", now)
            }
        }
    }

    /** 用户取消：先尽力通知节点终止，再清本地绑定。节点不在线也继续删凭据/取消本地任务。 */
    suspend fun cancelRemote(task: AutomationTask) = withContext(Dispatchers.IO) {
        val binding = store.binding(task.id) ?: return@withContext
        val node = store.node(binding.nodeId)
        val token = store.token(binding.nodeId)
        if (node != null && token != null && !binding.terminal) {
            client.cancel(node.baseUrl, token, binding.jobId)
        }
        store.update(binding.copy(terminal = true, lastState = RemoteJobState.CANCELLED.name, nextPollAt = 0))
        store.clearBinding(task.id)
    }

    private suspend fun retryLater(
        task: AutomationTask,
        binding: RemoteJobBinding,
        note: String,
        now: Long,
    ): RemoteRunOutcome {
        val failures = binding.failures + 1
        val updated = binding.copy(failures = failures, lastError = note, nextPollAt = now)
        store.update(updated)
        repository.updateRemoteProgress(task.id, note)
        if (RemoteTaskProtocol.shouldGiveUp(updated, now)) {
            return finishFailure(task, updated, "$note（已超过重试窗口）")
        }
        return RemoteRunOutcome.PollLater(
            delayMs = RemoteTaskProtocol.backoffMillis(failures, jitter = 0.25),
            note = note,
        )
    }

    private suspend fun finishFailure(
        task: AutomationTask,
        binding: RemoteJobBinding,
        message: String,
    ): RemoteRunOutcome.Finished {
        val text = RemoteTaskProtocol.sanitizeError(message) ?: "远程任务失败"
        store.update(binding.copy(terminal = true, lastState = RemoteJobState.FAILED.name, lastError = text))
        store.clearBinding(task.id)
        repository.markFailure(task.id, text)
        history.append(history.record(task, success = false, summary = null, error = text))
        return RemoteRunOutcome.Finished(false, text)
    }
}