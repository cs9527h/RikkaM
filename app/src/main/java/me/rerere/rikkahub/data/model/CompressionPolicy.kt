package me.rerere.rikkahub.data.model

import me.rerere.ai.ui.estimateTokenCount
import kotlin.uuid.Uuid

/**
 * RM3-013 手动压缩策略：压缩范围（保留最近 N 条）、摘要模型（null 表示跟随会话模型）以及附加指令。
 * 阈值继续由设置里的 autoCompressThreshold 控制，手动压缩入口展示同一策略的预览。
 */
data class CompressionPolicy(
    val additionalPrompt: String = "",
    val keepRecentMessages: Int = 0,
    val modelId: Uuid? = null,
)

data class CompressionPlan(
    val checkpointIndex: Int,
    val inputStartIndex: Int,
    val endIndex: Int,
    val sourceNodeIds: List<Uuid>,
    val keptNodeIds: List<Uuid>,
    val compressedNewNodeCount: Int,
    val sourceTokenEstimate: Int,
) {
    val keptMessageCount: Int get() = keptNodeIds.size
    val sourceMessageCount: Int get() = sourceNodeIds.size
}

sealed interface CompressionPlanResult {
    data class Ready(val plan: CompressionPlan) : CompressionPlanResult
    data class Blocked(val reason: Reason) : CompressionPlanResult

    enum class Reason {
        NOTHING_TO_COMPRESS,
        NOT_ENOUGH_MESSAGES,
        PENDING_TOOLS,
    }
}

/**
 * 与 ChatService.insertCompressionCheckpoint 使用同一套边界规则，供界面在确认前展示实际范围。
 */
fun Conversation.planCompression(policy: CompressionPolicy): CompressionPlanResult {
    val keep = policy.keepRecentMessages.coerceAtLeast(0)
    val checkpointIndex = messageNodes.indexOfLast { it.currentMessage.isContextCheckpoint }
    val endIndex = messageNodes.size - keep
    if (endIndex <= checkpointIndex + 1) {
        return CompressionPlanResult.Blocked(
            if (keep > 0) CompressionPlanResult.Reason.NOT_ENOUGH_MESSAGES
            else CompressionPlanResult.Reason.NOTHING_TO_COMPRESS
        )
    }
    val inputStartIndex = if (checkpointIndex >= 0) checkpointIndex else 0
    val sourceNodes = messageNodes.subList(inputStartIndex, endIndex)
    if (sourceNodes.any { node ->
            node.currentMessage.getTools().any { it.isPending || it.canResumeExecution }
        }) {
        return CompressionPlanResult.Blocked(CompressionPlanResult.Reason.PENDING_TOOLS)
    }
    return CompressionPlanResult.Ready(
        CompressionPlan(
            checkpointIndex = checkpointIndex,
            inputStartIndex = inputStartIndex,
            endIndex = endIndex,
            sourceNodeIds = sourceNodes.map { it.id },
            keptNodeIds = messageNodes.subList(endIndex, messageNodes.size).map { it.id },
            compressedNewNodeCount = endIndex - checkpointIndex - 1,
            sourceTokenEstimate = sourceNodes.sumOf { node ->
                estimateTokenCount(node.currentMessage.toText())
            },
        )
    )
}
