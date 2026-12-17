package me.rerere.rikkahub.data.ai.execution

/** 工具执行过程的统一展示模型：摘要用于 UI/日志，避免把原始凭据或完整大输出直接暴露。 */
enum class ExecutionDisplayStatus { PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED, TIMED_OUT, DENIED }

enum class ExecutionDisplayError { NONE, TIMEOUT, PERMISSION_DENIED, NOT_FOUND, INVALID_INPUT, NETWORK, RATE_LIMITED, CANCELLED, UNKNOWN }

data class ExecutionDisplayItem(
    val toolName: String,
    val status: ExecutionDisplayStatus,
    val inputSummary: String,
    val outputSummary: String,
    val errorCategory: ExecutionDisplayError,
    val durationMs: Long?,
    val truncated: Boolean,
    val redacted: Boolean,
)

object ExecutionPresentation {
    private val patterns = listOf(
        Regex("(?i)(\"?authorization\"?\\s*[:=]\\s*\"?(?:bearer\\s+)?)([^\\s,;\"'}]+)") to "$1***",
        Regex("(?i)((?:api[_-]?key|token|secret|password|passwd|pwd)[\"']?\\s*[:=]\\s*[\"']?)([^\\s,;\"'&}]+)") to "$1***",
        Regex("(?i)(bearer\\s+)([A-Za-z0-9._~+/-]{8,}=*)") to "$1***",
        Regex("\\b(sk-[A-Za-z0-9_-]{8,})\\b") to "***",
        Regex("(?i)([?&](?:access_token|token|api_key|key|sig|signature)=)([^&#\\s\"'},]+)") to "$1***",
    )
    fun redactSensitive(input: String): String {
        var result = input
        for ((pattern, replacement) in patterns) result = pattern.replace(result, replacement)
        return result
    }

    fun summarize(
        toolName: String,
        argumentsJson: String,
        output: String?,
        status: ExecutionDisplayStatus,
        durationMs: Long? = null,
        maxChars: Int = 240,
    ): ExecutionDisplayItem {
        require(maxChars in 20..4000) { "maxChars out of range" }
        val safeArgs = redactSensitive(argumentsJson)
        val safeOutput = output?.let(::redactSensitive).orEmpty()
        val inputText = collapse(safeArgs)
        val outputText = collapse(safeOutput)
        val inputTruncated = inputText.length > maxChars
        val outputTruncated = outputText.length > maxChars
        return ExecutionDisplayItem(
            toolName = toolName.take(80),
            status = status,
            inputSummary = if (inputTruncated) inputText.take(maxChars) + "…" else inputText,
            outputSummary = if (outputTruncated) outputText.take(maxChars) + "…" else outputText,
            errorCategory = classify(status, outputText),
            durationMs = durationMs?.coerceAtLeast(0),
            truncated = inputTruncated || outputTruncated,
            redacted = safeArgs != argumentsJson || safeOutput != output.orEmpty(),
        )
    }

    fun classify(status: ExecutionDisplayStatus, output: String): ExecutionDisplayError {
        if (status == ExecutionDisplayStatus.CANCELLED) return ExecutionDisplayError.CANCELLED
        if (status == ExecutionDisplayStatus.TIMED_OUT) return ExecutionDisplayError.TIMEOUT
        if (status == ExecutionDisplayStatus.DENIED) return ExecutionDisplayError.PERMISSION_DENIED
        if (status != ExecutionDisplayStatus.FAILED) return ExecutionDisplayError.NONE
        val lower = output.lowercase()
        return when {
            "timeout" in lower || "timed out" in lower || "超时" in lower -> ExecutionDisplayError.TIMEOUT
            "permission" in lower || "denied" in lower || "forbidden" in lower || "未授权" in lower || "拒绝" in lower -> ExecutionDisplayError.PERMISSION_DENIED
            "not found" in lower || "404" in lower || "不存在" in lower -> ExecutionDisplayError.NOT_FOUND
            "429" in lower || "rate limit" in lower || "quota" in lower || "限流" in lower -> ExecutionDisplayError.RATE_LIMITED
            "network" in lower || "connect" in lower || "dns" in lower || "socket" in lower || "网络" in lower -> ExecutionDisplayError.NETWORK
            "invalid" in lower || "参数" in lower || "格式" in lower || "json" in lower -> ExecutionDisplayError.INVALID_INPUT
            else -> ExecutionDisplayError.UNKNOWN
        }
    }

    private fun collapse(text: String): String = text.replace(Regex("\\s+"), " ").trim()
}
