package me.rerere.rikkahub.data.ai.execution

/** 执行资源上限：并发、输出、时间与工作区占用。 */
data class ExecutionResourceLimits(
    val maxConcurrency: Int,
    val maxOutputChars: Int,
    val timeoutMs: Long,
    val maxWorkspaceBytes: Long,
) {
    init {
        require(maxConcurrency > 0) { "maxConcurrency must be positive" }
        require(maxOutputChars > 0) { "maxOutputChars must be positive" }
        require(timeoutMs in 1..600_000) { "timeoutMs out of range" }
        require(maxWorkspaceBytes > 0) { "maxWorkspaceBytes must be positive" }
    }
}

enum class ExecutionLeaseState { ACTIVE, DISCONNECTED, CANCELLED, FINISHED }

data class ExecutionLease(
    val requestId: String,
    val toolName: String,
    val acquiredAtMs: Long,
    val state: ExecutionLeaseState = ExecutionLeaseState.ACTIVE,
)

sealed interface LeaseAcquireResult {
    data class Acquired(val lease: ExecutionLease) : LeaseAcquireResult
    data class Rejected(val error: ExecutionError) : LeaseAcquireResult
}

/**
 * 执行资源生命周期：统一管理并发槽位、超时、取消、断线重连状态与输出上限。
 * 任何状态变化都同步更新租约，取消后的租约不会因为重连而复活。
 */
class ExecutionLifecycleManager(
    val limits: ExecutionResourceLimits,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val workspaceBytes: () -> Long = { 0L },
) {
    private val leases = LinkedHashMap<String, ExecutionLease>()

    @Synchronized
    fun acquire(requestId: String, toolName: String): LeaseAcquireResult {
        require(requestId.isNotBlank()) { "requestId is blank" }
        require(toolName.isNotBlank()) { "toolName is blank" }
        if (leases.containsKey(requestId)) {
            return LeaseAcquireResult.Rejected(ExecutionError(ExecutionErrorCode.INVALID_ARGUMENT, "重复的 requestId"))
        }
        val active = leases.values.count { it.state == ExecutionLeaseState.ACTIVE || it.state == ExecutionLeaseState.DISCONNECTED }
        if (active >= limits.maxConcurrency) {
            return LeaseAcquireResult.Rejected(ExecutionError(ExecutionErrorCode.TOO_LARGE, "并发数已达上限（$active/${limits.maxConcurrency}）", retryable = true))
        }
        if (workspaceBytes() > limits.maxWorkspaceBytes) {
            return LeaseAcquireResult.Rejected(ExecutionError(ExecutionErrorCode.TOO_LARGE, "工作区占用超过上限"))
        }
        val lease = ExecutionLease(requestId, toolName, clockMs())
        leases[requestId] = lease
        return LeaseAcquireResult.Acquired(lease)
    }

    @Synchronized
    fun stateOf(requestId: String): ExecutionLeaseState? = leases[requestId]?.state

    @Synchronized
    fun activeCount(): Int = leases.values.count { it.state == ExecutionLeaseState.ACTIVE || it.state == ExecutionLeaseState.DISCONNECTED }

    /** 超时检查：超时租约立即标记取消，返回 true，调用方不得自动重放。 */
    @Synchronized
    fun expireIfTimedOut(requestId: String, now: Long = clockMs()): Boolean {
        val lease = leases[requestId] ?: return false
        if (lease.state != ExecutionLeaseState.ACTIVE && lease.state != ExecutionLeaseState.DISCONNECTED) return false
        if (now - lease.acquiredAtMs < limits.timeoutMs) return false
        leases[requestId] = lease.copy(state = ExecutionLeaseState.CANCELLED)
        return true
    }

    @Synchronized
    fun markDisconnected(requestId: String): Boolean {
        val lease = leases[requestId] ?: return false
        if (lease.state != ExecutionLeaseState.ACTIVE) return false
        leases[requestId] = lease.copy(state = ExecutionLeaseState.DISCONNECTED)
        return true
    }

    /** 只允许从 DISCONNECTED 恢复；已取消/已结束的租约不能重连复活。 */
    @Synchronized
    fun markReconnected(requestId: String): Boolean {
        val lease = leases[requestId] ?: return false
        if (lease.state != ExecutionLeaseState.DISCONNECTED) return false
        leases[requestId] = lease.copy(state = ExecutionLeaseState.ACTIVE)
        return true
    }

    @Synchronized
    fun cancel(requestId: String): Boolean {
        val lease = leases[requestId] ?: return false
        if (lease.state == ExecutionLeaseState.FINISHED || lease.state == ExecutionLeaseState.CANCELLED) return false
        leases[requestId] = lease.copy(state = ExecutionLeaseState.CANCELLED)
        return true
    }

    @Synchronized
    fun finish(requestId: String): Boolean {
        val lease = leases[requestId] ?: return false
        if (lease.state == ExecutionLeaseState.FINISHED || lease.state == ExecutionLeaseState.CANCELLED) return false
        leases[requestId] = lease.copy(state = ExecutionLeaseState.FINISHED)
        return true
    }

    /** 清理已终止租约，防止长期运行时 map 膨胀。 */
    @Synchronized
    fun pruneTerminal(): Int {
        val removed = leases.values.count { it.state == ExecutionLeaseState.CANCELLED || it.state == ExecutionLeaseState.FINISHED }
        leases.entries.removeAll { it.value.state == ExecutionLeaseState.CANCELLED || it.value.state == ExecutionLeaseState.FINISHED }
        return removed
    }

    fun boundOutput(output: String): ExecutionOutcome.Success = if (output.length > limits.maxOutputChars) {
        ExecutionOutcome.Success(output.take(limits.maxOutputChars), truncated = true)
    } else ExecutionOutcome.Success(output)
}
