package me.rerere.rikkahub.data.ai.agents

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class AgentStepStatus { PENDING, IN_PROGRESS, DONE, FAILED, SKIPPED }

@Serializable
enum class AgentPlanTrigger { MANUAL, FAILURE, USER_CHANGE }

@Serializable
data class AgentPlanStep(
    val id: String,
    val title: String,
    val dependsOn: List<String> = emptyList(),
    val status: AgentStepStatus = AgentStepStatus.PENDING,
    val note: String = "",
)

@Serializable
data class AgentPlanEvent(
    val revision: Int,
    val timestamp: Long,
    val trigger: AgentPlanTrigger,
    val reason: String,
    val summary: String,
)

@Serializable
data class AgentPlan(
    val revision: Int = 0,
    val steps: List<AgentPlanStep> = emptyList(),
    val events: List<AgentPlanEvent> = emptyList(),
) {
    /** Pending steps whose dependencies have all completed. */
    val readyStepIds: List<String>
        get() {
            val done = steps.filter { it.status == AgentStepStatus.DONE }.mapTo(HashSet()) { it.id }
            return steps.filter { step ->
                step.status == AgentStepStatus.PENDING && step.dependsOn.all { it in done }
            }.map { it.id }
        }

    /** Non-skipped steps that cannot proceed because an upstream dependency failed or is skipped. */
    val blockedStepIds: List<String>
        get() {
            val terminalBlocked = steps.filter {
                it.status == AgentStepStatus.FAILED || it.status == AgentStepStatus.SKIPPED
            }.mapTo(HashSet()) { it.id }
            val blocked = HashSet<String>()
            var changed = true
            while (changed) {
                changed = false
                for (step in steps) {
                    if (step.id in terminalBlocked || step.id in blocked) continue
                    if (step.dependsOn.any { it in terminalBlocked || it in blocked }) {
                        blocked.add(step.id)
                        changed = true
                    }
                }
            }
            return steps.filter { it.id in blocked && it.status !in setOf(AgentStepStatus.FAILED, AgentStepStatus.SKIPPED) }
                .map { it.id }
        }
}

object AgentPlanner {
    const val MAX_STEPS = 50
    const val MAX_TITLE_CHARS = 200
    const val MAX_REASON_CHARS = 500
    private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,40}")

    /** Returns human-readable validation errors; empty means the plan graph is executable. */
    fun validate(steps: List<AgentPlanStep>): List<String> {
        val errors = mutableListOf<String>()
        if (steps.size > MAX_STEPS) errors += "计划最多允许 $MAX_STEPS 个步骤"
        val byId = steps.groupBy { it.id }
        byId.filterValues { it.size > 1 }.keys.forEach { errors += "步骤 id 重复: $it" }
        val ids = byId.keys
        for (step in steps) {
            if (!ID_PATTERN.matches(step.id)) errors += "步骤 id 非法: ${step.id}"
            if (step.title.isBlank() || step.title.length > MAX_TITLE_CHARS) errors += "步骤标题为空或过长: ${step.id}"
            if (step.dependsOn.size != step.dependsOn.toSet().size) errors += "步骤依赖重复: ${step.id}"
            if (step.id in step.dependsOn) errors += "步骤不能依赖自身: ${step.id}"
            step.dependsOn.filterNot { it in ids }.forEach { errors += "步骤 ${step.id} 依赖不存在的步骤 $it" }
        }
        val state = HashMap<String, Int>()
        fun visit(id: String): Boolean {
            when (state[id]) {
                1 -> return false
                2 -> return true
            }
            state[id] = 1
            for (dep in byId[id].orEmpty().flatMap { it.dependsOn }) {
                if (!visit(dep)) return false
            }
            state[id] = 2
            return true
        }
        if (ids.any { !visit(it) }) errors += "步骤依赖存在环"
        // A failed/skipped dependency cannot feed an active/done step in a valid plan.
        for (step in steps) {
            if (step.status == AgentStepStatus.PENDING || step.status == AgentStepStatus.IN_PROGRESS) continue
            if (step.status == AgentStepStatus.SKIPPED) continue
            val bad = step.dependsOn.firstOrNull { dep ->
                byId[dep]?.any { it.status == AgentStepStatus.FAILED || it.status == AgentStepStatus.SKIPPED } == true
            }
            if (bad != null) errors += "步骤 ${step.id} 的依赖 $bad 已失败或跳过"
        }
        return errors.distinct()
    }

    private fun canonical(steps: List<AgentPlanStep>) = steps.sortedBy { it.id }

    /**
     * Applies a proposed plan, preserving an append-only event log and recording why the plan changed.
     * Passing the same steps is a no-op that keeps the revision unchanged.
     */
    fun propose(
        existing: AgentPlan?,
        proposedSteps: List<AgentPlanStep>,
        trigger: AgentPlanTrigger,
        reason: String,
        now: Long = System.currentTimeMillis(),
    ): Result<AgentPlan> {
        val errors = validate(proposedSteps)
        if (errors.isNotEmpty()) return Result.failure(IllegalArgumentException(errors.joinToString("; ")))
        val cleanReason = reason.trim().take(MAX_REASON_CHARS)
        if (existing != null && trigger != AgentPlanTrigger.MANUAL && cleanReason.isBlank()) {
            return Result.failure(IllegalArgumentException("非手动重规划必须说明原因"))
        }
        val old = existing?.steps.orEmpty()
        val oldById = old.associateBy { it.id }
        val newById = proposedSteps.associateBy { it.id }
        if (existing != null && canonical(old) == canonical(proposedSteps).map { it.copy(note = "") } &&
            old.none { it.note.isNotBlank() } && proposedSteps.none { it.note.isNotBlank() }
        ) {
            return Result.success(existing)
        }
        val added = newById.keys - oldById.keys
        val removed = oldById.keys - newById.keys
        val statusChanged = newById.values.filter { step ->
            oldById[step.id]?.status != null && oldById[step.id]?.status != step.status
        }.map { "${it.id}:${oldById.getValue(it.id).status}->${it.status}" }
        val dependencyChanged = newById.values.filter { step ->
            oldById[step.id]?.let { it.dependsOn.toSet() != step.dependsOn.toSet() } == true
        }.map { it.id }
        val revision = (existing?.revision ?: 0) + 1
        val summary = buildList {
            if (added.isNotEmpty()) add("新增=${added.sorted().joinToString(",")}")
            if (removed.isNotEmpty()) add("移除=${removed.sorted().joinToString(",")}")
            if (statusChanged.isNotEmpty()) add("状态=${statusChanged.joinToString(",")}")
            if (dependencyChanged.isNotEmpty()) add("依赖=${dependencyChanged.sorted().joinToString(",")}")
            if (isEmpty()) add("更新说明/步骤详情")
        }.joinToString("; ")
        val trimmed = proposedSteps.map { it.copy(note = it.note.take(300), dependsOn = it.dependsOn.distinct()) }
        val event = AgentPlanEvent(revision, now, trigger, cleanReason, summary)
        val events = ((existing?.events.orEmpty() + event)).takeLast(50)
        return Result.success(AgentPlan(revision = revision, steps = trimmed, events = events))
    }
}

/** Durable per-conversation plan store. Files are bounded and corrupt payloads degrade to null. */
class AgentPlanStore(private val directory: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val lock = Any()

    private fun fileFor(conversationId: String): File? {
        if (!Regex("[A-Za-z0-9-]{1,64}").matches(conversationId)) return null
        return File(directory, "$conversationId.json")
    }

    fun load(conversationId: String): AgentPlan? = synchronized(lock) {
        val file = fileFor(conversationId) ?: return null
        if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
        runCatching { json.decodeFromString<AgentPlan>(file.readText()) }
            .onFailure { file.delete() }
            .getOrNull()
    }

    fun save(conversationId: String, plan: AgentPlan): Boolean = synchronized(lock) {
        val file = fileFor(conversationId) ?: return false
        val encoded = runCatching { json.encodeToString(plan) }.getOrNull() ?: return false
        if (encoded.toByteArray().size > MAX_FILE_BYTES) return false
        runCatching {
            directory.mkdirs()
            val temp = File(directory, "${file.name}.tmp")
            temp.writeText(encoded)
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                file.writeText(encoded)
                temp.delete()
            }
            true
        }.getOrDefault(false)
    }

    fun clear(conversationId: String) {
        synchronized(lock) { fileFor(conversationId)?.delete() }
    }

    companion object {
        const val MAX_FILE_BYTES = 256 * 1024
    }
}
