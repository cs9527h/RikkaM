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
