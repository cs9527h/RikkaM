package me.rerere.rikkahub.data.ai.execution

/** 任务预算上限；null 表示不限制。 */
data class TaskBudgetLimits(
    val maxTokens: Long? = null,
    val maxCostMicros: Long? = null,
    val maxWallClockMs: Long? = null,
    val maxToolCalls: Int? = null,
    val maxSteps: Int? = null,
    val maxConcurrent: Int = 1,
) {
    init {
        require(maxTokens == null || maxTokens > 0) { "maxTokens must be positive" }
        require(maxCostMicros == null || maxCostMicros > 0) { "maxCostMicros must be positive" }
        require(maxWallClockMs == null || maxWallClockMs > 0) { "maxWallClockMs must be positive" }
        require(maxToolCalls == null || maxToolCalls > 0) { "maxToolCalls must be positive" }
        require(maxSteps == null || maxSteps > 0) { "maxSteps must be positive" }
        require(maxConcurrent > 0) { "maxConcurrent must be positive" }
    }
}

enum class TaskBudgetDimension { TOKENS, COST, WALL_CLOCK, TOOL_CALLS, STEPS, CONCURRENCY }

data class TaskBudgetSnapshot(
    val tokens: Long,
    val costMicros: Long,
    val elapsedMs: Long,
    val toolCalls: Int,
    val steps: Int,
    val activeConcurrency: Int,
)

sealed interface TaskBudgetDecision {
    data object Allowed : TaskBudgetDecision
    data class Exceeded(
        val dimension: TaskBudgetDimension,
        val message: String,
        val snapshot: TaskBudgetSnapshot,
    ) : TaskBudgetDecision
}

/** 线程安全的任务预算账本：在每一步、每次工具调用和并发槽位获取前检查，达到上限即返回停止原因。 */
class TaskBudgetTracker(
    val limits: TaskBudgetLimits,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private var startedAt = clockMs()
    private var tokens = 0L
    private var costMicros = 0L
    private var toolCalls = 0
    private var steps = 0
    private var activeConcurrency = 0

    @Synchronized
    fun snapshot(now: Long = clockMs()): TaskBudgetSnapshot = TaskBudgetSnapshot(
        tokens = tokens,
        costMicros = costMicros,
        elapsedMs = (now - startedAt).coerceAtLeast(0),
        toolCalls = toolCalls,
        steps = steps,
        activeConcurrency = activeConcurrency,
    )

    @Synchronized
    fun check(now: Long = clockMs()): TaskBudgetDecision {
        val snap = snapshot(now)
        limits.maxTokens?.let { if (tokens >= it) return exceeded(TaskBudgetDimension.TOKENS, "Token 预算已用完（$tokens/$it）", snap) }
        limits.maxCostMicros?.let { if (costMicros >= it) return exceeded(TaskBudgetDimension.COST, "费用预算已用完（$costMicros/$it）", snap) }
        limits.maxWallClockMs?.let { if (snap.elapsedMs >= it) return exceeded(TaskBudgetDimension.WALL_CLOCK, "时间预算已用完（${snap.elapsedMs}/${it}ms）", snap) }
        limits.maxToolCalls?.let { if (toolCalls >= it) return exceeded(TaskBudgetDimension.TOOL_CALLS, "工具调用次数已达上限（$toolCalls/$it）", snap) }
        limits.maxSteps?.let { if (steps >= it) return exceeded(TaskBudgetDimension.STEPS, "步骤数已达上限（$steps/$it）", snap) }
        return TaskBudgetDecision.Allowed
    }

    @Synchronized
    fun recordTokens(delta: Long, now: Long = clockMs()): TaskBudgetDecision {
        require(delta >= 0) { "tokens delta must not be negative" }
        tokens = saturatedAdd(tokens, delta)
        return check(now)
    }

    @Synchronized
    fun recordCost(deltaMicros: Long, now: Long = clockMs()): TaskBudgetDecision {
        require(deltaMicros >= 0) { "cost delta must not be negative" }
        costMicros = saturatedAdd(costMicros, deltaMicros)
        return check(now)
    }

    @Synchronized
    fun recordStep(now: Long = clockMs()): TaskBudgetDecision {
        steps += 1
        return check(now)
    }

    @Synchronized
    fun recordToolCall(now: Long = clockMs()): TaskBudgetDecision {
        toolCalls += 1
        return check(now)
    }

    /** 获取一个并发槽位；超过 maxConcurrent 时拒绝，不改变计数。 */
    @Synchronized
    fun acquireConcurrency(now: Long = clockMs()): TaskBudgetDecision {
        val snap = snapshot(now)
        if (activeConcurrency >= limits.maxConcurrent) {
            return exceeded(TaskBudgetDimension.CONCURRENCY, "并发数已达上限（$activeConcurrency/${limits.maxConcurrent}）", snap)
        }
        val current = check(now)
        if (current is TaskBudgetDecision.Exceeded) return current
        activeConcurrency += 1
        return TaskBudgetDecision.Allowed
    }

    @Synchronized
    fun releaseConcurrency() {
        if (activeConcurrency > 0) activeConcurrency -= 1
    }

    @Synchronized
    fun reset() {
        startedAt = clockMs()
        tokens = 0
        costMicros = 0
        toolCalls = 0
        steps = 0
        activeConcurrency = 0
    }

    private fun exceeded(dimension: TaskBudgetDimension, message: String, snap: TaskBudgetSnapshot) =
        TaskBudgetDecision.Exceeded(dimension, message, snap)

    private fun saturatedAdd(a: Long, b: Long): Long = if (Long.MAX_VALUE - a < b) Long.MAX_VALUE else a + b
}
