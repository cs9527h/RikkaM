package me.rerere.rikkahub.data.automation

import kotlinx.serialization.Serializable
import java.net.URI
import java.util.Locale
import kotlin.math.min
import kotlin.math.pow

/**
 * RM3-089 远程长期任务的线协议。
 *
 * 设计目标不是“把本地 Worker 搬到服务器”，而是让用户自己的一台常在线节点承担
 * 可能持续数小时的任务，手机只负责提交、轮询状态、接收结果和撤销凭据。协议刻意保持
 * 成普通的 HTTPS + JSON：节点可以用任意语言实现，不需要公网回调、不需要长连接，
 * 手机掉线/进程被杀后仍能按 jobId 找回状态。
 *
 * 安全边界：
 * - 生产节点必须 https；只有回环/模拟器地址允许 http，方便自建调试。
 * - 客户端不跟随重定向，避免 Bearer token 被 30x 带到别的 host。
 * - token 只存在 Android Keystore 加密的独立文件里，节点配置 JSON 只保存 tokenId。
 */
@Serializable
data class RemoteNodeConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    /** 节点侧凭据标识，仅用于展示与撤销，不是 token 本身 */
    val tokenId: String,
    val revoked: Boolean = false,
    val createdAt: Long,
)

@Serializable
data class RemoteJobRequest(
    val jobId: String,
    val title: String,
    val prompt: String,
    /** 手机侧允许的最晚完成时刻；节点超时后必须终止执行 */
    val deadlineAt: Long,
    /** 重试提交时保持不变，节点据此去重 */
    val idempotencyKey: String,
)

@Serializable
data class RemoteJobStatus(
    val jobId: String,
    val state: String,
    val progress: Int = 0,
    val result: String? = null,
    val error: String? = null,
    val updatedAt: Long = 0,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
)

@Serializable
data class RemoteJobBinding(
    val taskId: String,
    val nodeId: String,
    val jobId: String,
    val idempotencyKey: String,
    val deadlineAt: Long,
    val submittedAt: Long? = null,
    val lastPolledAt: Long? = null,
    val nextPollAt: Long = 0,
    val attempt: Int = 0,
    val failures: Int = 0,
    val lastState: String = RemoteJobState.PENDING.name,
    val terminal: Boolean = false,
    val lastError: String? = null,
)

enum class RemoteJobState {
    PENDING,
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    EXPIRED,
    REVOKED,
    UNKNOWN;

    val isTerminal: Boolean
        get() = this == SUCCEEDED || this == FAILED || this == CANCELLED || this == EXPIRED || this == REVOKED
}

object RemoteTaskProtocol {
    const val API_PREFIX = "/v1"
    const val MAX_RESULT_CHARS = 4_000
    const val MAX_ERROR_CHARS = 500
    const val MAX_RESPONSE_BYTES = 256 * 1024
    const val MIN_POLL_MILLIS = 30_000L
    const val MAX_POLL_MILLIS = 15 * 60_000L
    /** 连续连不上节点多久后放弃，默认 24 小时；期间任务在节点侧继续跑。 */
    const val OFFLINE_GIVE_UP_MILLIS = 24 * 60 * 60_000L

    fun validateBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "节点地址不能为空" }
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: throw IllegalArgumentException("节点地址格式不正确")
        require(uri.userInfo == null) { "节点地址不能包含用户名或密码" }
        require(uri.query == null && uri.fragment == null) { "节点地址不能带查询参数或片段" }
        require(uri.host != null) { "节点地址缺少主机名" }
        require(uri.path.isNullOrEmpty() || uri.path == "/") { "节点地址请填到根路径，不要带 /v1" }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host.lowercase(Locale.ROOT)
        val loopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "10.0.2.2"
        require(scheme == "https" || (scheme == "http" && loopback)) {
            "远程节点必须使用 HTTPS；只有 localhost / 10.0.2.2 调试地址允许 HTTP"
        }
        return "$scheme://${uri.host}${if (uri.port > 0) ":${uri.port}" else ""}"
    }

    fun endpoint(baseUrl: String, path: String): String {
        val base = validateBaseUrl(baseUrl)
        require(path.startsWith("/")) { "path must start with /" }
        return base + API_PREFIX + path
    }

    fun parseState(raw: String?): RemoteJobState = when (raw?.uppercase(Locale.ROOT)) {
        "PENDING" -> RemoteJobState.PENDING
        "QUEUED" -> RemoteJobState.QUEUED
        "RUNNING" -> RemoteJobState.RUNNING
        "SUCCEEDED", "DONE", "COMPLETED" -> RemoteJobState.SUCCEEDED
        "FAILED", "ERROR" -> RemoteJobState.FAILED
        "CANCELLED", "CANCELED" -> RemoteJobState.CANCELLED
        "EXPIRED", "TIMEOUT" -> RemoteJobState.EXPIRED
        "REVOKED" -> RemoteJobState.REVOKED
        else -> RemoteJobState.UNKNOWN
    }

    /** 指数退避，30s 起、15 分钟封顶；jitter 由调用方传入 0..1，便于测试确定性。 */
    fun backoffMillis(attempt: Int, jitter: Double = 0.0): Long {
        val exp = min(attempt.coerceIn(0, 10), 10)
        val base = (MIN_POLL_MILLIS * 2.0.pow(exp)).toLong().coerceAtMost(MAX_POLL_MILLIS)
        val spread = (base * 0.2 * jitter.coerceIn(0.0, 1.0)).toLong()
        return (base + spread).coerceAtMost(MAX_POLL_MILLIS)
    }

    fun shouldGiveUp(binding: RemoteJobBinding, now: Long): Boolean {
        if (binding.terminal) return true
        if (now >= binding.deadlineAt) return true
        val lastContact = binding.lastPolledAt ?: binding.submittedAt ?: return false
        return now - lastContact >= OFFLINE_GIVE_UP_MILLIS
    }

    fun sanitizeResult(raw: String?): String? = raw?.trim()?.take(MAX_RESULT_CHARS)?.takeIf { it.isNotEmpty() }

    fun sanitizeError(raw: String?): String? = raw?.trim()?.take(MAX_ERROR_CHARS)?.takeIf { it.isNotEmpty() }

    /** 日志/界面展示前抹掉 URL 里的凭据类查询参数，节点返回的文本也可能带回来。 */
    fun redact(text: String): String = text
        .replace(Regex("(?i)(token|key|secret|password|authorization)=([^&\\s]+)"), "$1=***")
        .replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._~+/-]+=*"), "Bearer ***")
}