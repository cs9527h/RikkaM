package me.rerere.rikkahub.data.ai.execution

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

enum class ExecutionBackend { NATIVE, REMOTE_MCP, LOCAL_ADAPTER }

/** Capability declaration required before the gateway routes any tool execution to an adapter. */
data class ExecutionCapabilities(
    val backend: ExecutionBackend,
    val supportsCancel: Boolean = false,
    val supportsTimeout: Boolean = true,
    val supportsStreaming: Boolean = false,
    val requiresNetwork: Boolean = false,
    val requiresUserApproval: Boolean = false,
    val maxOutputChars: Int = 32 * 1024,
) {
    init {
        require(maxOutputChars > 0) { "maxOutputChars must be positive" }
    }
}

enum class ExecutionErrorCode {
    TIMEOUT, CANCELLED, PERMISSION_DENIED, NOT_AVAILABLE, INVALID_ARGUMENT,
    NETWORK, TOO_LARGE, ADAPTER_FAILURE, UNKNOWN,
}

data class ExecutionError(
    val code: ExecutionErrorCode,
    val message: String,
    val retryable: Boolean = false,
)

data class ExecutionRequest(
    val requestId: String,
    val toolName: String,
    val argumentsJson: String = "{}",
    val timeoutMs: Long = 30_000,
    val maxOutputChars: Int = 32 * 1024,
    val userApproved: Boolean = false,
) {
    init {
        require(requestId.isNotBlank() && requestId.length <= 128) { "invalid requestId" }
        require(toolName.isNotBlank() && toolName.length <= 128) { "invalid toolName" }
        require(timeoutMs in 1..600_000) { "timeoutMs out of range" }
        require(maxOutputChars in 1..1_000_000) { "maxOutputChars out of range" }
    }
}

sealed interface ExecutionOutcome {
    data class Success(
        val output: String,
        val truncated: Boolean = false,
        val metadata: Map<String, String> = emptyMap(),
    ) : ExecutionOutcome

    data class Failure(val error: ExecutionError) : ExecutionOutcome
}

/** Common adapter contract for native tools, remote MCP tools and optional local runtimes. */
interface ExecutionAdapter {
    val adapterId: String
    val capabilities: ExecutionCapabilities
    suspend fun execute(request: ExecutionRequest): ExecutionOutcome
    suspend fun cancel(requestId: String): Boolean = false
}

class UnifiedExecutionGateway(
    adapters: List<ExecutionAdapter>,
) {
    private val adaptersByName: Map<String, ExecutionAdapter> = buildMap {
        for (adapter in adapters) {
            require(adapter.adapterId.isNotBlank()) { "adapterId is blank" }
            require(put(adapter.adapterId, adapter) == null) { "duplicate adapter: ${adapter.adapterId}" }
        }
    }
    private val inFlight = ConcurrentHashMap<String, ExecutionAdapter>()

    fun capabilities(toolName: String): ExecutionCapabilities? = adaptersByName[toolName]?.capabilities

    fun adapterIds(): Set<String> = adaptersByName.keys

    suspend fun execute(toolName: String, request: ExecutionRequest): ExecutionOutcome {
        if (request.toolName != toolName) {
            return ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.INVALID_ARGUMENT, "toolName 与请求不一致"))
        }
        val adapter = adaptersByName[toolName] ?: return ExecutionOutcome.Failure(
            ExecutionError(ExecutionErrorCode.NOT_AVAILABLE, "执行适配器不可用：$toolName")
        )
        if (adapter.capabilities.requiresUserApproval && !request.userApproved) {
            return ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.PERMISSION_DENIED, "该工具需要用户明确批准"))
        }
        if (inFlight.putIfAbsent(request.requestId, adapter) != null) {
            return ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.INVALID_ARGUMENT, "重复的 requestId"))
        }
        return try {
            val outcome = try {
                withTimeout(request.timeoutMs) { adapter.execute(request) }
            } catch (_: TimeoutCancellationException) {
                if (adapter.capabilities.supportsCancel) runCatching { adapter.cancel(request.requestId) }
                return ExecutionOutcome.Failure(
                    ExecutionError(ExecutionErrorCode.TIMEOUT, "执行超过 ${request.timeoutMs}ms", retryable = true)
                )
            } catch (cancelled: CancellationException) {
                if (adapter.capabilities.supportsCancel) runCatching { adapter.cancel(request.requestId) }
                return ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.CANCELLED, "执行已取消"))
            } catch (error: Throwable) {
                return ExecutionOutcome.Failure(
                    ExecutionError(ExecutionErrorCode.ADAPTER_FAILURE, (error.message ?: "适配器异常").take(300), retryable = true)
                )
            }
            when (outcome) {
                is ExecutionOutcome.Failure -> outcome
                is ExecutionOutcome.Success -> {
                    val limit = minOf(request.maxOutputChars, adapter.capabilities.maxOutputChars)
                    if (outcome.output.length > limit) {
                        ExecutionOutcome.Success(
                            output = outcome.output.take(limit),
                            truncated = true,
                            metadata = outcome.metadata,
                        )
                    } else outcome
                }
            }
        } finally {
            inFlight.remove(request.requestId, adapter)
        }
    }

    suspend fun cancel(requestId: String): Boolean {
        val adapter = inFlight[requestId] ?: return false
        if (!adapter.capabilities.supportsCancel) return false
        return runCatching { adapter.cancel(requestId) }.getOrDefault(false)
    }
}


enum class RemoteConnectionState { DISCONNECTED, CONNECTING, READY, AUTH_REQUIRED, DEGRADED }

data class RemoteExecutionPolicy(
    val timeoutMs: Long = 30_000,
    val maxOutputChars: Int = 32 * 1024,
    val permissionLabel: String = "调用远程工具",
    val estimatedCostMicros: Long? = null,
) {
    init {
        require(timeoutMs in 1..600_000) { "timeoutMs out of range" }
        require(maxOutputChars > 0) { "maxOutputChars must be positive" }
        require(estimatedCostMicros == null || estimatedCostMicros >= 0) { "cost must not be negative" }
    }
}

/**
 * 远程 MCP / 用户自建沙箱适配器：把连接状态、权限、超时与费用显式暴露给统一网关。
 * 只有 READY 才真正发起调用；其余状态返回可解释错误，不伪装可用。
 */
class RemoteMcpExecutionAdapter(
    override val adapterId: String,
    override val capabilities: ExecutionCapabilities,
    private val policy: RemoteExecutionPolicy,
    private val connectionState: () -> RemoteConnectionState,
    private val call: suspend (toolName: String, argumentsJson: String) -> String,
) : ExecutionAdapter {
    init {
        require(adapterId.isNotBlank()) { "adapterId is blank" }
        require(capabilities.requiresNetwork) { "remote adapter must declare requiresNetwork" }
    }

    override suspend fun execute(request: ExecutionRequest): ExecutionOutcome {
        val state = connectionState()
        if (state != RemoteConnectionState.READY) {
            val code = when (state) {
                RemoteConnectionState.AUTH_REQUIRED -> ExecutionErrorCode.PERMISSION_DENIED
                RemoteConnectionState.DISCONNECTED, RemoteConnectionState.CONNECTING,
                RemoteConnectionState.DEGRADED -> ExecutionErrorCode.NOT_AVAILABLE
                RemoteConnectionState.READY -> ExecutionErrorCode.UNKNOWN
            }
            return ExecutionOutcome.Failure(ExecutionError(code, "远程连接状态：${state.name}，未执行调用", retryable = state != RemoteConnectionState.AUTH_REQUIRED))
        }
        val boundedTimeout = minOf(request.timeoutMs, policy.timeoutMs)
        val boundedOutput = minOf(request.maxOutputChars, policy.maxOutputChars, capabilities.maxOutputChars)
        return try {
            val output = withTimeout(boundedTimeout) { call(request.toolName, request.argumentsJson) }
            ExecutionOutcome.Success(
                output = output.take(boundedOutput),
                truncated = output.length > boundedOutput,
                metadata = buildMap {
                    put("permission", policy.permissionLabel)
                    put("connection", state.name)
                    policy.estimatedCostMicros?.let { put("estimatedCostMicros", it.toString()) }
                },
            )
        } catch (_: TimeoutCancellationException) {
            ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.TIMEOUT, "远程调用超过 ${boundedTimeout}ms", retryable = true))
        } catch (error: Throwable) {
            ExecutionOutcome.Failure(ExecutionError(ExecutionErrorCode.NETWORK, (error.message ?: "远程调用失败").take(300), retryable = true))
        }
    }
}
