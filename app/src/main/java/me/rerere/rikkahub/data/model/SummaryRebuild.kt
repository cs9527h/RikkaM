package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.estimateTokenCount
import kotlin.uuid.Uuid

/**
 * RM3-014 摘要编辑与重建：每个压缩检查点都能追溯到被它替换的原始消息，
 * 修改摘要前先算出修改后的上下文估算，修改只在检查点节点上生效，原历史、分支与附件引用不变。
 */
data class SummarySourceMessage(
    val nodeId: Uuid,
    val messageId: Uuid,
    val role: MessageRole,
    val preview: String,
    val tokenEstimate: Int,
    val isCheckpoint: Boolean,
)

data class SummarySources(
    val checkpointId: Uuid,
    val checkpointNodeId: Uuid,
    /** 来源范围之前最近的检查点（如果存在），它的摘要也是本次压缩的输入 */
    val previousCheckpointId: Uuid?,
    val messages: List<SummarySourceMessage>,
    val totalTokens: Int,
    /** 来源消息与选中分支的指纹，用于在应用修改前确认来源没有变化 */
    val fingerprint: String,
) {
    val messageCount: Int get() = messages.size
}

data class SummaryEditPreview(
    val checkpointId: Uuid,
    val sources: SummarySources,
    val oldSummary: String,
    val newSummary: String,
    val oldSummaryTokens: Int,
    val newSummaryTokens: Int,
    /** 修改前后实际生效上下文（最后一个检查点及其之后的消息）的本地 token 估算 */
    val oldActiveContextTokens: Int,
    val newActiveContextTokens: Int,
) {
    val deltaActiveContextTokens: Int get() = newActiveContextTokens - oldActiveContextTokens
    val deltaSummaryTokens: Int get() = newSummaryTokens - oldSummaryTokens
    val isChanged: Boolean get() = oldSummary != newSummary
}

sealed interface SummaryEditOutcome {
    data class Applied(
        val conversation: Conversation,
        val preview: SummaryEditPreview,
    ) : SummaryEditOutcome

    data class Rejected(val reason: Reason) : SummaryEditOutcome

    enum class Reason {
        NOT_FOUND,
        NOT_CHECKPOINT,
        BLANK_SUMMARY,
        STALE_SUMMARY,
        SOURCES_CHANGED,
    }
}

private const val SOURCE_PREVIEW_CHARS = 120

/**
 * 列出压缩检查点的来源消息：上一个检查点（如有）之后直到该检查点之前的全部节点，
 * 与压缩请求实际发送的消息范围一致，每条取当前选中的分支。
 */
fun Conversation.summarySources(checkpointId: Uuid): SummarySources? {
    val node = getMessageNodeByMessageId(checkpointId) ?: return null
    if (!node.currentMessage.isContextCheckpoint) return null
    val index = messageNodes.indexOfFirst { it.id == node.id }
    if (index < 0) return null
    var start = 0
    var previousCheckpointId: Uuid? = null
    for (i in index - 1 downTo 0) {
        val candidate = messageNodes[i].currentMessage
        if (candidate.isContextCheckpoint) {
            start = i
            previousCheckpointId = candidate.id
            break
        }
    }
    val sourceMessages = messageNodes.subList(start, index).map { sourceNode ->
        val message = sourceNode.currentMessage
        SummarySourceMessage(
            nodeId = sourceNode.id,
            messageId = message.id,
            role = message.role,
            preview = message.toText().trim().replace(Regex("\\s+"), " ").take(SOURCE_PREVIEW_CHARS),
            tokenEstimate = estimateTokenCount(message.toText()),
            isCheckpoint = message.isContextCheckpoint,
        )
    }
    val fingerprint = buildString {
        append(node.id).append(':').append(node.currentMessage.id)
        sourceMessages.forEach { source ->
            val text = messageNodes.first { it.id == source.nodeId }.currentMessage.toText()
            append('|').append(source.nodeId).append(':').
                append(source.messageId).append(':').append(text.length).append(':').append(text.hashCode())
        }
    }
    return SummarySources(
        checkpointId = checkpointId,
        checkpointNodeId = node.id,
        previousCheckpointId = previousCheckpointId,
        messages = sourceMessages,
        totalTokens = sourceMessages.sumOf { it.tokenEstimate },
        fingerprint = fingerprint,
    )
}

/**
 * 修改摘要前的预览。newSummary 仅做首尾空白清理，空白摘要不生成预览（返回 null）。
 */
fun Conversation.previewSummaryEdit(checkpointId: Uuid, newSummary: String): SummaryEditPreview? {
    val sources = summarySources(checkpointId) ?: return null
    val trimmed = newSummary.trim()
    if (trimmed.isBlank()) return null
    val checkpoint = getMessageNodeByMessageId(checkpointId)?.currentMessage ?: return null
    val oldSummary = checkpoint.toText()
    val updated = applySummaryParts(this, checkpointId, trimmed)
    return SummaryEditPreview(
        checkpointId = checkpointId,
        sources = sources,
        oldSummary = oldSummary,
        newSummary = trimmed,
        oldSummaryTokens = estimateTokenCount(oldSummary),
        newSummaryTokens = estimateTokenCount(trimmed),
        oldActiveContextTokens = activeContextTokenEstimate(this),
        newActiveContextTokens = activeContextTokenEstimate(updated),
    )
}

/**
 * 应用摘要编辑：检查点仍然存在、摘要未在预览后被别人改过、来源消息未变，才替换检查点的摘要正文。
 * 失败时不改动会话，调用方按 reason 给出提示。
 */
fun Conversation.applySummaryEdit(
    checkpointId: Uuid,
    preview: SummaryEditPreview,
    newSummary: String,
): SummaryEditOutcome {
    val node = getMessageNodeByMessageId(checkpointId)
        ?: return SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.NOT_FOUND)
    val current = node.currentMessage
    if (!current.isContextCheckpoint) {
        return SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.NOT_CHECKPOINT)
    }
    val trimmed = newSummary.trim()
    if (trimmed.isBlank()) {
        return SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.BLANK_SUMMARY)
    }
    if (current.toText() != preview.oldSummary) {
        return SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.STALE_SUMMARY)
    }
    val liveSources = summarySources(checkpointId)
        ?: return SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.SOURCES_CHANGED)
    if (liveSources.fingerprint != preview.sources.fingerprint) {
        return SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.SOURCES_CHANGED)
    }
    val updatedConversation = applySummaryParts(this, checkpointId, trimmed)
    val updatedPreview = previewSummaryEdit(updatedConversation, checkpointId, trimmed)
        ?: return SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.NOT_FOUND)
    return SummaryEditOutcome.Applied(updatedConversation, updatedPreview)
}

private fun applySummaryParts(conversation: Conversation, checkpointId: Uuid, summary: String): Conversation {
    val node = conversation.getMessageNodeByMessageId(checkpointId) ?: return conversation
    val original = node.currentMessage
    val updated = original.copy(parts = listOf(UIMessagePart.Text(summary)))
    return conversation.upsertMessage(node.id, updated)
}

/** 与 limitContext 一致：最后一个检查点之前的消息不再发送，估算从检查点开始。 */
internal fun activeContextTokenEstimate(conversation: Conversation): Int {
    val messages = conversation.currentMessages
    val checkpointIndex = messages.indexOfLast { it.isContextCheckpoint }
    val active = if (checkpointIndex >= 0) messages.drop(checkpointIndex) else messages
    return active.sumOf { message ->
        message.parts.sumOf { part ->
            when (part) {
                is UIMessagePart.Text -> estimateTokenCount(part.text)
                else -> estimateTokenCount(part.toString())
            }
        }
    }
}
