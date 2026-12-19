package me.rerere.rikkahub.data.ai.execution

import me.rerere.rikkahub.data.ai.agents.AgentGoal
import me.rerere.rikkahub.data.ai.agents.AgentGoalEngine
import me.rerere.rikkahub.data.ai.agents.AgentGoalStatus
import kotlin.uuid.Uuid

/** 聊天一轮执行的安全上限；所有值都有界，避免后台会话无限占用资源。 */
data class ChatExecutionLimits(
    val maxConcurrentTurns: Int = 8,
    val timeoutMs: Long = 10 * 60_000L,
    val maxOutputChars: Int = 200_000,
    val maxSteps: Int = 256,
    val maxToolCalls: Int = 1_024,
    val maxFailures: Int = 8,
) {
    init {
        require(maxConcurrentTurns > 0) { "maxConcurrentTurns must be positive" }
        require(timeoutMs in 1..600_000L) { "timeoutMs out of range" }
        require(maxOutputChars > 0) { "maxOutputChars must be positive" }
        require(maxSteps in 1..1_000) { "maxSteps out of range" }
        require(maxToolCalls > 0) { "maxToolCalls must be positive" }
        require(maxFailures in 1..100) { "maxFailures out of range" }
    }
}

/** 一轮聊天的执行状态：把生命周期租约、预算账本和目标引擎的终止条件接到同一处。 */
class ChatTurnGuard internal constructor(
    private val lifecycle: ExecutionLifecycleManager,
    private val requestId: String,
    private val budget: TaskBudgetTracker,
    private var goal: AgentGoal,
    private val clockMs: () -> Long,
) {
    private var steps = 0
    private var failures = 0
    private var settled = false
    private var stoppingReason: String? = null

    val goalStatus: AgentGoalStatus
        get() = synchronized(this) { goal.status }

    @Synchronized
    fun recordStep(): TaskBudgetDecision {
        steps += 1
        return budget.recordStep(clockMs())
    }

    @Synchronized
    fun recordToolResult(success: Boolean): TaskBudgetDecision {
        if (!success) failures += 1
        return budget.recordToolCall(clockMs())
    }

    /** 在下一批工具执行前/下一次模型请求前检查；一旦返回原因，本轮不再自动继续。 */
    @Synchronized
    fun shouldStop(): String? {
        if (settled) return null
        stoppingReason?.let { return it }
        if (lifecycle.expireIfTimedOut(requestId, clockMs())) {
            stopGoal(AgentGoalStatus.BUDGET_EXHAUSTED)
            return "本轮执行超过 ${lifecycle.limits.timeoutMs / 1000} 秒，已自动停止".also { stoppingReason = it }
        }
        val decision = budget.check(clockMs())
        if (decision is TaskBudgetDecision.Exceeded) {
            stopGoal(AgentGoalStatus.BUDGET_EXHAUSTED)
            return decision.message.also { stoppingReason = it }
        }
        val evaluation = AgentGoalEngine.evaluate(goal, null, steps, failures)
        if (evaluation.status == AgentGoalStatus.BUDGET_EXHAUSTED || evaluation.status == AgentGoalStatus.FAILED) {
            val updated = AgentGoalEngine.transition(goal, evaluation.status)
            if (updated != null) goal = updated
            return evaluation.reason.also { stoppingReason = it }
        }
        return null
    }

    @Synchronized
    fun complete(): Boolean {
        if (settled) return false
        settled = true
        budget.releaseConcurrency()
        lifecycle.finish(requestId)
        lifecycle.pruneTerminal()
        if (goal.status == AgentGoalStatus.ACTIVE) {
            AgentGoalEngine.transition(goal, AgentGoalStatus.COMPLETED)?.let { goal = it }
        }
        return true
    }

    @Synchronized
    fun cancel(): Boolean {
        if (settled) return false
        settled = true
        budget.releaseConcurrency()
        lifecycle.cancel(requestId)
        if (goal.status == AgentGoalStatus.ACTIVE) {
            AgentGoalEngine.transition(goal, AgentGoalStatus.CANCELLED)?.let { goal = it }
        }
        lifecycle.pruneTerminal()
        return true
    }

    @Synchronized
    fun fail(): Boolean {
        if (settled) return false
        settled = true
        budget.releaseConcurrency()
        lifecycle.cancel(requestId)
        if (goal.status == AgentGoalStatus.ACTIVE) {
            AgentGoalEngine.transition(goal, AgentGoalStatus.FAILED)?.let { goal = it }
        }
        lifecycle.pruneTerminal()
        return true
    }

    /** 预算/超时停止后租约立即结束；目标状态固定为 BUDGET_EXHAUSTED。 */
    @Synchronized
    fun stopForBudget(): Boolean {
        if (settled) return false
        settled = true
        budget.releaseConcurrency()
        lifecycle.cancel(requestId)
        stopGoal(AgentGoalStatus.BUDGET_EXHAUSTED)
        lifecycle.pruneTerminal()
        return true
    }

    private fun stopGoal(status: AgentGoalStatus) {
        if (goal.status == AgentGoalStatus.ACTIVE) {
            AgentGoalEngine.transition(goal, status)?.let { goal = it }
        }
    }
}

sealed interface ChatTurnAdmission {
    data class Admitted(val guard: ChatTurnGuard) : ChatTurnAdmission
    data class Rejected(val error: ExecutionError) : ChatTurnAdmission
}

/** 所有聊天轮次共享的准入器：并发槽、超时租约和预算目标都在这里统一创建。 */
class ChatExecutionCoordinator(
    val limits: ChatExecutionLimits = ChatExecutionLimits(),
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val workspaceBytes: () -> Long = { 0L },
) {
    private val lifecycle = ExecutionLifecycleManager(
        limits = ExecutionResourceLimits(
            maxConcurrency = limits.maxConcurrentTurns,
            maxOutputChars = limits.maxOutputChars,
            timeoutMs = limits.timeoutMs,
            maxWorkspaceBytes = MAX_WORKSPACE_BYTES,
        ),
        clockMs = clockMs,
        workspaceBytes = workspaceBytes,
    )

    fun admit(objective: String): ChatTurnAdmission {
        val requestId = "chat-" + Uuid.random().toString().replace("-", "")
        val goalResult = AgentGoalEngine.start(
            id = requestId.take(64),
            objective = objective.trim().take(300).ifBlank { "chat" },
            maxSteps = limits.maxSteps,
            maxFailures = limits.maxFailures,
        )
        val goal = goalResult.getOrElse {
            return ChatTurnAdmission.Rejected(ExecutionError(ExecutionErrorCode.INVALID_ARGUMENT, it.message ?: "目标参数无效"))
        }
        return when (val acquired = lifecycle.acquire(requestId, "chat")) {
            is LeaseAcquireResult.Rejected -> ChatTurnAdmission.Rejected(acquired.error)
            is LeaseAcquireResult.Acquired -> {
                val budget = TaskBudgetTracker(
                    limits = TaskBudgetLimits(
                        maxWallClockMs = limits.timeoutMs,
                        maxToolCalls = limits.maxToolCalls,
                        maxSteps = limits.maxSteps,
                        maxConcurrent = limits.maxConcurrentTurns,
                    ),
                    clockMs = clockMs,
                )
                budget.acquireConcurrency(clockMs())
                ChatTurnAdmission.Admitted(
                    ChatTurnGuard(
                        lifecycle = lifecycle,
                        requestId = requestId,
                        budget = budget,
                        goal = goal,
                        clockMs = clockMs,
                    )
                )
            }
        }
    }

    fun activeTurns(): Int = lifecycle.activeCount()

    private companion object {
        // 仅用于为工作区体积检查提供必需的正数上限；聊天附件不落在这个目录，由文件管理模块单独限额。
        const val MAX_WORKSPACE_BYTES = 4L * 1024 * 1024 * 1024
    }
}
