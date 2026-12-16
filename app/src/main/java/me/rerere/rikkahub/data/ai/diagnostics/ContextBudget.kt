package me.rerere.rikkahub.data.ai.diagnostics

import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount

/** 图片/音视频等无法在本地解码的媒体按占位值估算，仅用于预算提示，不作为计费依据。 */
private const val MEDIA_PLACEHOLDER_TOKENS = 256
private const val TOOL_DEFINITION_OVERHEAD = 16

/**
 * 一次真实请求的上下文分项 Token 预算（全部为本地估算，不落正文）。
 * 分项相加等于 [totalTokens]；媒体使用固定占位估算，文本按 [estimateTokenCount] 计算。
 */
data class ContextBudgetBreakdown(
    val textTokens: Int,
    val imageTokens: Int,
    val attachmentTokens: Int,
    val toolResultTokens: Int,
    val toolCallTokens: Int,
    val toolDefinitionTokens: Int,
    val memoryTokens: Int,
    val reasoningTokens: Int,
    val otherTokens: Int,
    val totalTokens: Int,
    val contextLength: Int,
    val maxOutputTokens: Int?,
) {
    val inputBudget: Int get() = (contextLength - (maxOutputTokens ?: 0)).coerceAtLeast(0)
    val exceedsContextWindow: Boolean get() = totalTokens > contextLength
    val exceedsInputBudget: Boolean get() = totalTokens > inputBudget

    /** 超限时的固定提示码；不包含任何请求正文。 */
    val warnings: List<String>
        get() = buildList {
            if (exceedsContextWindow) add("EXCEEDS_CONTEXT_WINDOW")
            if (exceedsInputBudget) add("EXCEEDS_INPUT_BUDGET")
        }
}

private fun UIMessagePart.tokenEstimate(): Int = when (this) {
    is UIMessagePart.Text -> estimateTokenCount(text)
    is UIMessagePart.Reasoning -> estimateTokenCount(reasoning)
    is UIMessagePart.Image -> MEDIA_PLACEHOLDER_TOKENS
    is UIMessagePart.Document, is UIMessagePart.Audio, is UIMessagePart.Video -> MEDIA_PLACEHOLDER_TOKENS
    is UIMessagePart.ToolCall -> estimateTokenCount(toolName) + estimateTokenCount(arguments)
    is UIMessagePart.ToolResult -> estimateTokenCount(content.toString())
    is UIMessagePart.Tool -> estimateTokenCount(toolName) + estimateTokenCount(input) + output.sumOf { it.tokenEstimate() }
    is UIMessagePart.ServerTool -> estimateTokenCount(input?.toString().orEmpty()) + estimateTokenCount(output?.toString().orEmpty())
    is UIMessagePart.Notice -> estimateTokenCount(text)
    UIMessagePart.Search -> 0
}

/**
 * 按类别统计上下文占用。传入的 [memoryTokens] 从文本桶里扣除，避免同一段记忆被算两次。
 */
fun summarizeContextBudget(
    messages: List<UIMessage>,
    params: TextGenerationParams,
    memoryTokens: Int = 0,
    contextLength: Int = params.model.contextLength,
): ContextBudgetBreakdown {
    var text = 0
    var images = 0
    var attachments = 0
    var toolResult = 0
    var toolCall = 0
    var reasoning = 0
    var other = 0

    messages.forEach { message ->
        message.parts.forEach { part ->
            when (part) {
                is UIMessagePart.Text -> text += estimateTokenCount(part.text)
                is UIMessagePart.Reasoning -> reasoning += estimateTokenCount(part.reasoning)
                is UIMessagePart.Image -> images += MEDIA_PLACEHOLDER_TOKENS
                is UIMessagePart.Document, is UIMessagePart.Audio, is UIMessagePart.Video ->
                    attachments += MEDIA_PLACEHOLDER_TOKENS
                is UIMessagePart.ToolCall -> toolCall += part.tokenEstimate()
                is UIMessagePart.Tool -> {
                    toolCall += estimateTokenCount(part.toolName) + estimateTokenCount(part.input)
                    toolResult += part.output.sumOf { it.tokenEstimate() }
                }
                is UIMessagePart.ToolResult -> toolResult += part.tokenEstimate()
                is UIMessagePart.ServerTool -> toolResult += part.tokenEstimate()
                is UIMessagePart.Notice, UIMessagePart.Search -> other += part.tokenEstimate()
            }
        }
    }

    val toolDefinitions = params.tools.sumOf { tool ->
        estimateTokenCount(tool.name) + estimateTokenCount(tool.description) + TOOL_DEFINITION_OVERHEAD
    }
    val memory = memoryTokens.coerceAtLeast(0).coerceAtMost(text)
    val textOnly = (text - memory).coerceAtLeast(0)
    val total = textOnly + images + attachments + toolResult + toolCall + toolDefinitions + memory + reasoning + other
    return ContextBudgetBreakdown(
        textTokens = textOnly,
        imageTokens = images,
        attachmentTokens = attachments,
        toolResultTokens = toolResult,
        toolCallTokens = toolCall,
        toolDefinitionTokens = toolDefinitions,
        memoryTokens = memory,
        reasoningTokens = reasoning,
        otherTokens = other,
        totalTokens = total,
        contextLength = contextLength,
        maxOutputTokens = params.maxTokens,
    )
}
