package me.rerere.rikkahub.data.ai.agents

import kotlinx.serialization.Serializable

@Serializable
enum class AgentGoalStatus { ACTIVE, COMPLETED, FAILED, CANCELLED, BUDGET_EXHAUSTED }

@Serializable
data class AgentGoal(
    val id: String,
    val objective: String,
    val successCriteria: String = "",
    val maxSteps: Int = 20,
    val maxFailures: Int = 3,
    val status: AgentGoalStatus = AgentGoalStatus.ACTIVE,
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "invalid goal id" }
        require(objective.isNotBlank() && objective.length <= 1000) { "objective must be 1..1000 chars" }
        require(maxSteps in 1..1000) { "maxSteps out of range" }
        require(maxFailures in 1..100) { "maxFailures out of range" }
    }
}

data class AgentGoalEvaluation(
    val status: AgentGoalStatus,
    val reason: String,
    val readyStepIds: List<String> = emptyList(),
    val blockedStepIds: List<String> = emptyList(),
)

/** 目标驱动执行引擎的终止条件判定：计划、步骤预算、失败预算和阻塞共同决定何时停止。 */
object AgentGoalEngine {
    fun start(
        id: String,
        objective: String,
        successCriteria: String = "",
        maxSteps: Int = 20,
        maxFailures: Int = 3,
    ): Result<AgentGoal> = runCatching {
        AgentGoal(id, objective.trim(), successCriteria.trim().take(1000), maxSteps, maxFailures)
    }

    fun evaluate(
        goal: AgentGoal,
        plan: AgentPlan?,
        stepsUsed: Int,
        failures: Int,
    ): AgentGoalEvaluation {
        require(stepsUsed >= 0 && failures >= 0) { "counters must not be negative" }
        if (goal.status != AgentGoalStatus.ACTIVE) {
            return AgentGoalEvaluation(goal.status, "目标已处于终态：${goal.status.name}")
        }
        if (stepsUsed >= goal.maxSteps) {
            return AgentGoalEvaluation(AgentGoalStatus.BUDGET_EXHAUSTED, "步骤预算已用完（$stepsUsed/${goal.maxSteps}）")
        }
        if (failures >= goal.maxFailures) {
            return AgentGoalEvaluation(AgentGoalStatus.FAILED, "失败次数达到上限（$failures/${goal.maxFailures}）")
        }
        if (plan == null || plan.steps.isEmpty()) {
            return AgentGoalEvaluation(AgentGoalStatus.ACTIVE, "尚未制定可执行计划")
        }
        val ready = plan.readyStepIds
        val blocked = plan.blockedStepIds
        val terminal = plan.steps.all { it.status == AgentStepStatus.DONE || it.status == AgentStepStatus.SKIPPED }
        if (terminal && plan.steps.any { it.status == AgentStepStatus.DONE }) {
            return AgentGoalEvaluation(AgentGoalStatus.COMPLETED, "计划步骤已完成", ready, blocked)
        }
        if (blocked.isNotEmpty() && ready.isEmpty()) {
            return AgentGoalEvaluation(AgentGoalStatus.FAILED, "所有剩余步骤都被失败或跳过的依赖阻塞", ready, blocked)
        }
        return AgentGoalEvaluation(AgentGoalStatus.ACTIVE, "仍有待执行步骤", ready, blocked)
    }

    /** 终态不可被重新激活；需要新目标时创建新的 AgentGoal。 */
    fun transition(goal: AgentGoal, next: AgentGoalStatus): AgentGoal? {
        if (goal.status != AgentGoalStatus.ACTIVE || next == AgentGoalStatus.ACTIVE) return null
        return goal.copy(status = next)
    }
}
