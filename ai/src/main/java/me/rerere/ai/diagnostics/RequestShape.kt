package me.rerere.ai.diagnostics

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

/**
 * 一次实际请求的脱敏结构快照。
 *
 * 只统计「有多少、是什么类型」，不保存也不返回任何正文、URL、文件名、参数、密钥或异常文本。
 * 诊断页和日志都只消费这个结构，保证排查能力不以泄露用户内容为代价。
 */
data class RequestShape(
    val messageCount: Int,
    val roles: Map<String, Int>,
    val textParts: Int,
    val imageParts: Int,
    val documentParts: Int,
    val audioParts: Int,
    val videoParts: Int,
    val reasoningParts: Int,
    val toolCallParts: Int,
    val otherParts: Int,
    val textCharacters: Int,
    val toolDefinitionCount: Int,
    val approxTextTokens: Int,
    val maxOutputTokens: Int?,
) {
    val mediaParts: Int get() = imageParts + documentParts + audioParts + videoParts
}

/**
 * 把真实发给模型的 messages 与 params 折算成脱敏结构。纯函数，无 I/O。
 */
fun summarizeRequestShape(
    messages: List<UIMessage>,
    params: TextGenerationParams,
): RequestShape {
    var text = 0
    var images = 0
    var documents = 0
    var audios = 0
    var videos = 0
    var reasoning = 0
    var toolCalls = 0
    var other = 0
    var characters = 0

    messages.forEach { message ->
        message.parts.forEach { part ->
            when (part) {
                is UIMessagePart.Text -> {
                    text++
                    characters += part.text.length
                }
                is UIMessagePart.Image -> images++
                is UIMessagePart.Document -> documents++
                is UIMessagePart.Audio -> audios++
                is UIMessagePart.Video -> videos++
                is UIMessagePart.Reasoning -> {
                    reasoning++
                    characters += part.reasoning.length
                }
                is UIMessagePart.Tool -> toolCalls++
                is UIMessagePart.ToolCall -> toolCalls++
                is UIMessagePart.ToolResult -> toolCalls++
                is UIMessagePart.ServerTool -> toolCalls++
                is UIMessagePart.Notice -> other++
                UIMessagePart.Search -> other++
            }
        }
    }

    val roles = messages.groupingBy { it.role.name }.eachCount()
    return RequestShape(
        messageCount = messages.size,
        roles = roles,
        textParts = text,
        imageParts = images,
        documentParts = documents,
        audioParts = audios,
        videoParts = videos,
        reasoningParts = reasoning,
        toolCallParts = toolCalls,
        otherParts = other,
        textCharacters = characters,
        toolDefinitionCount = params.tools.size,
        approxTextTokens = (characters + 3) / 4,
        maxOutputTokens = params.maxTokens,
    )
}

/** 失败只保留固定分类码，不保留异常 message / 堆栈 / 主机名。 */
fun classifyFailure(error: Throwable): String = when (error) {
    is java.net.SocketTimeoutException -> "TIMEOUT"
    is java.net.UnknownHostException -> "NETWORK"
    is javax.net.ssl.SSLException -> "TLS"
    is java.io.IOException -> "IO"
    is kotlinx.coroutines.CancellationException -> "CANCELLED"
    is IllegalArgumentException -> "INVALID_ARGUMENT"
    is IllegalStateException -> "INVALID_STATE"
    is OutOfMemoryError -> "OUT_OF_MEMORY"
    else -> "UNKNOWN"
}
