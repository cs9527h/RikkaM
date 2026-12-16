package me.rerere.rikkahub.data.ai.agents

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Fair shared-resource locks for parallel agents. Multi-resource acquisition sorts names to avoid deadlocks. */
class AgentResourceLocks {
    private val mutexes = ConcurrentHashMap<String, Mutex>()

    suspend fun <T> withLock(resource: String, block: suspend () -> T): T {
        require(resource.isNotBlank() && resource.length <= 200) { "非法共享资源名" }
        return mutexes.computeIfAbsent(resource) { Mutex() }.withLock { block() }
    }

    suspend fun <T> withLocks(resources: Collection<String>, block: suspend () -> T): T {
        val ordered = resources.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        require(ordered.size <= 16) { "一次最多锁 16 个共享资源" }
        suspend fun acquire(index: Int): T {
            if (index == ordered.size) return block()
            return withLock(ordered[index]) { acquire(index + 1) }
        }
        return acquire(0)
    }
}

/** Bounded parallel-agent gate. Permits are released on success, failure and cancellation. */
class AgentConcurrencyGate(maxConcurrent: Int = 4) {
    val limit: Int = maxConcurrent.coerceIn(1, 32)
    private val semaphore = Semaphore(limit)
    private val active = AtomicInteger(0)

    val activeCount: Int get() = active.get()

    suspend fun <T> withPermit(block: suspend () -> T): T = semaphore.withPermit {
        active.incrementAndGet()
        try {
            block()
        } finally {
            active.decrementAndGet()
        }
    }
}

/** Per-agent role profile. Tool permission is an explicit allowlist: empty means no tools. */
@Serializable
data class AgentRoleProfile(
    val roleId: String,
    val modelId: String? = null,
    val allowedTools: Set<String> = emptySet(),
    val maxConcurrentTasks: Int = 1,
    val maxOutputTokens: Int? = null,
)

class AgentRolePolicy(
    private val defaultModelId: String?,
    roles: List<AgentRoleProfile>,
) {
    private val roles: Map<String, AgentRoleProfile> = roles.associateBy { it.roleId }

    fun profile(roleId: String): AgentRoleProfile? = roles[roleId]

    /** Role model wins only for an existing role and non-blank model; otherwise the parent/default model is used. */
    fun modelFor(roleId: String, fallbackModelId: String? = defaultModelId): String? {
        val configured = profile(roleId)?.modelId?.trim().orEmpty()
        return configured.ifBlank { fallbackModelId?.trim()?.ifBlank { null } }
    }

    /** No wildcard: `*` is treated literally and does not grant anything. */
    fun authorizeTool(roleId: String, toolName: String): Boolean {
        val tool = toolName.trim()
        if (tool.isEmpty() || tool == "*") return false
        return profile(roleId)?.allowedTools?.contains(tool) == true
    }

    fun filterTools(roleId: String, requested: Collection<String>): List<String> =
        requested.map { it.trim() }.distinct().filter { authorizeTool(roleId, it) }

    fun concurrencyLimit(roleId: String, globalLimit: Int): Int {
        val roleLimit = profile(roleId)?.maxConcurrentTasks?.coerceIn(1, 32) ?: 1
        return minOf(roleLimit, globalLimit.coerceIn(1, 32))
    }
}

@Serializable
data class DelegatedTask(
    val taskId: String = UUID.randomUUID().toString(),
    val parentAgentId: String,
    val childRoleId: String,
    val objective: String,
    val inputJson: String = "{}",
    val allowedTools: List<String> = emptyList(),
    val timeoutMs: Long = 60_000,
)

@Serializable
enum class DelegationStatus { COMPLETED, FAILED, TIMEOUT, CANCELLED, REJECTED }

@Serializable
data class DelegationResult(
    val taskId: String,
    val status: DelegationStatus,
    val outputJson: String? = null,
    val error: String? = null,
    val durationMs: Long,
)

/** One-shot result inbox keyed by task id. Results are consumed once to avoid duplicate collection. */
class DelegationRegistry {
    private val pending = ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<DelegationResult>>()
    private val completed = ConcurrentHashMap<String, DelegationResult>()

    fun prepare(taskId: String): kotlinx.coroutines.CompletableDeferred<DelegationResult> =
        pending.computeIfAbsent(taskId) { kotlinx.coroutines.CompletableDeferred() }

    fun publish(result: DelegationResult) {
        completed[result.taskId] = result
        pending[result.taskId]?.complete(result)
    }

    suspend fun await(taskId: String, timeoutMs: Long): DelegationResult? {
        val existing = completed[taskId]
        if (existing != null) return existing
        val deferred = pending[taskId] ?: return null
        return try {
            withTimeout(timeoutMs) { deferred.await() }
        } catch (_: TimeoutCancellationException) {
            null
        }
    }

    fun consume(taskId: String): DelegationResult? = completed.remove(taskId)

    fun snapshot(): List<DelegationResult> = completed.values.sortedBy { it.taskId }
}

/**
 * Structured parent→child agent delegation. The child executor receives only the task contract;
 * results must be a JSON object, bounded and validated before collection.
 */
class SubAgentDelegator(
    private val policy: AgentRolePolicy,
    private val gate: AgentConcurrencyGate,
    private val registry: DelegationRegistry,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val executor: suspend (DelegatedTask) -> String,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val roleSemaphores = ConcurrentHashMap<String, Semaphore>()

    suspend fun delegate(rawTask: DelegatedTask): DelegationResult {
        val task = rawTask.copy(
            objective = rawTask.objective.trim(),
            allowedTools = rawTask.allowedTools.map { it.trim() }.distinct(),
            inputJson = rawTask.inputJson.trim().ifEmpty { "{}" },
        )
        val started = clock()
        fun rejected(message: String) = DelegationResult(
            taskId = task.taskId,
            status = DelegationStatus.REJECTED,
            error = message,
            durationMs = (clock() - started).coerceAtLeast(0),
        )
        if (task.taskId.isBlank() || task.taskId.length > 120) return rejected("taskId 非法")
        if (task.parentAgentId.isBlank() || task.childRoleId.isBlank()) return rejected("缺少父/子 Agent 标识")
        if (task.objective.isBlank() || task.objective.length > 2000) return rejected("objective 为空或超过 2000 字符")
        if (task.timeoutMs !in 1..600_000) return rejected("timeoutMs 必须在 1..600000")
        if (task.inputJson.length > 32_768 || runCatching { json.parseToJsonElement(task.inputJson) is JsonObject }.getOrDefault(false).not()) {
            return rejected("inputJson 必须是 ≤32KB 的 JSON 对象")
        }
        if (task.allowedTools.size > 64) return rejected("allowedTools 过多")
        val denied = task.allowedTools.filterNot { policy.authorizeTool(task.childRoleId, it) }
        if (denied.isNotEmpty()) return rejected("角色 ${task.childRoleId} 无权限使用工具: ${denied.joinToString(",")}")

        val roleSemaphore = roleSemaphores.computeIfAbsent(task.childRoleId) {
            Semaphore(policy.concurrencyLimit(it, gate.limit))
        }
        registry.prepare(task.taskId)
        val result = gate.withPermit { roleSemaphore.withPermit {
            try {
                val output = withTimeout(task.timeoutMs) { executor(task) }
                val clean = output.trim()
                val objectOk = runCatching { json.parseToJsonElement(clean) is JsonObject }.getOrDefault(false)
                when {
                    clean.toByteArray().size > MAX_OUTPUT_BYTES -> DelegationResult(
                        task.taskId, DelegationStatus.FAILED, error = "子 Agent 输出超过 ${MAX_OUTPUT_BYTES}B 上限",
                        durationMs = (clock() - started).coerceAtLeast(0),
                    )
                    !objectOk -> DelegationResult(
                        task.taskId, DelegationStatus.FAILED, error = "子 Agent 输出必须是 JSON 对象",
                        durationMs = (clock() - started).coerceAtLeast(0),
                    )
                    else -> DelegationResult(
                        task.taskId, DelegationStatus.COMPLETED, outputJson = clean,
                        durationMs = (clock() - started).coerceAtLeast(0),
                    )
                }
            } catch (_: TimeoutCancellationException) {
                DelegationResult(
                    task.taskId, DelegationStatus.TIMEOUT,
                    error = "子 Agent 超过 ${task.timeoutMs}ms 未返回，已取消本次执行",
                    durationMs = (clock() - started).coerceAtLeast(0),
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                DelegationResult(
                    task.taskId, DelegationStatus.CANCELLED, error = "父任务已取消",
                    durationMs = (clock() - started).coerceAtLeast(0),
                ).also { registry.publish(it) }
                throw cancelled
            } catch (error: Throwable) {
                DelegationResult(
                    task.taskId, DelegationStatus.FAILED,
                    error = (error.message ?: error.javaClass.simpleName).take(300),
                    durationMs = (clock() - started).coerceAtLeast(0),
                )
            }
        } }
        registry.publish(result)
        return result
    }

    companion object {
        const val MAX_OUTPUT_BYTES = 64 * 1024
    }
}
