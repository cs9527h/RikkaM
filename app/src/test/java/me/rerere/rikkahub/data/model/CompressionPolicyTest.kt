package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class CompressionPolicyTest {
    private fun conv(vararg messages: UIMessage) =
        Conversation(assistantId = Uuid.random(), messageNodes = messages.map { it.toMessageNode() })

    @Test
    fun `plan covers all messages when no checkpoint and keep zero`() {
        val c = conv(UIMessage.user("a"), UIMessage.assistant("b"), UIMessage.user("c"))
        val result = c.planCompression(CompressionPolicy()) as CompressionPlanResult.Ready
        assertEquals(-1, result.plan.checkpointIndex)
        assertEquals(0, result.plan.inputStartIndex)
        assertEquals(3, result.plan.endIndex)
        assertEquals(3, result.plan.sourceMessageCount)
        assertEquals(3, result.plan.compressedNewNodeCount)
        assertEquals(0, result.plan.keptMessageCount)
        assertTrue(result.plan.sourceTokenEstimate > 0)
    }

    @Test
    fun `plan keeps recent messages and includes previous checkpoint as input`() {
        val base = conv(UIMessage.user("a"), UIMessage.assistant("b"))
        val compressed = base.insertContextCheckpoint(base.messageNodes.last().id, "summary")!!
        val more = compressed.copy(
            messageNodes = compressed.messageNodes +
                UIMessage.user("c").toMessageNode() +
                UIMessage.assistant("d").toMessageNode() +
                UIMessage.user("e").toMessageNode(),
        )
        val result = more.planCompression(CompressionPolicy(keepRecentMessages = 2)) as CompressionPlanResult.Ready
        assertEquals(2, result.plan.checkpointIndex)
        assertEquals(2, result.plan.inputStartIndex)
        assertEquals(4, result.plan.endIndex)
        assertEquals(listOf("summary", "c"), result.plan.sourceNodeIds.map { id ->
            more.messageNodes.first { it.id == id }.currentMessage.toText()
        })
        assertEquals(listOf("d", "e"), result.plan.keptNodeIds.map { id ->
            more.messageNodes.first { it.id == id }.currentMessage.toText()
        })
        assertEquals(1, result.plan.compressedNewNodeCount)
    }

    @Test
    fun `blocked when nothing new to compress`() {
        val base = conv(UIMessage.user("a"))
        val compressed = base.insertContextCheckpoint(base.messageNodes.last().id, "summary")!!
        val result = compressed.planCompression(CompressionPolicy()) as CompressionPlanResult.Blocked
        assertEquals(CompressionPlanResult.Reason.NOTHING_TO_COMPRESS, result.reason)
    }

    @Test
    fun `blocked when keep recent leaves no message to compress`() {
        val c = conv(UIMessage.user("a"), UIMessage.assistant("b"))
        val result = c.planCompression(CompressionPolicy(keepRecentMessages = 2)) as CompressionPlanResult.Blocked
        assertEquals(CompressionPlanResult.Reason.NOT_ENOUGH_MESSAGES, result.reason)
        val negative = c.planCompression(CompressionPolicy(keepRecentMessages = -5)) as CompressionPlanResult.Ready
        assertEquals(0, negative.plan.keptMessageCount)
    }

    @Test
    fun `blocked when source contains pending tool`() {
        val pendingTool = UIMessagePart.Tool(
            toolCallId = "call-1",
            toolName = "shell",
            input = "{}",
            approvalState = me.rerere.ai.ui.ToolApprovalState.Pending,
        )
        val c = conv(
            UIMessage.user("go"),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(pendingTool)),
            UIMessage.user("later"),
        )
        val result = c.planCompression(CompressionPolicy(keepRecentMessages = 0)) as CompressionPlanResult.Blocked
        assertEquals(CompressionPlanResult.Reason.PENDING_TOOLS, result.reason)
        // 待审批工具留在保留区时可以压缩前面的消息
        val kept = c.planCompression(CompressionPolicy(keepRecentMessages = 2)) as CompressionPlanResult.Ready
        assertEquals(1, kept.plan.sourceMessageCount)
        assertEquals(2, kept.plan.keptMessageCount)
    }
}
