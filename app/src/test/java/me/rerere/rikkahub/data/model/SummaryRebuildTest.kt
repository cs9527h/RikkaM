package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class SummaryRebuildTest {
    private fun conversation(vararg nodes: MessageNode) =
        Conversation(assistantId = Uuid.random(), messageNodes = nodes.toList())

    @Test
    fun `sources cover messages since previous checkpoint with selected branch only`() {
        val branch = MessageNode(
            messages = listOf(UIMessage.user("old branch"), UIMessage.assistant("selected branch")),
            selectIndex = 1,
        )
        val first = conversation(
            UIMessage.user("u0").toMessageNode(),
            UIMessage.assistant("a1").toMessageNode(),
            branch,
        )
        val compressed = first.insertContextCheckpoint(first.messageNodes.last().id, "first summary")!!
        val checkpointId = compressed.messageNodes.last().currentMessage.id

        val sources = compressed.summarySources(checkpointId)!!

        assertEquals(listOf("u0", "a1", "selected branch"), sources.messages.map { it.preview })
        assertEquals(3, sources.messageCount)
        assertNull(sources.previousCheckpointId)
        assertEquals(sources.messages.sumOf { it.tokenEstimate }, sources.totalTokens)
        // preview 不泄露未选中的分支
        assertFalse(sources.messages.any { it.preview.contains("old branch") })
    }

    @Test
    fun `second checkpoint sources start at previous checkpoint`() {
        val first = conversation(
            UIMessage.user("u0").toMessageNode(),
            UIMessage.assistant("a1").toMessageNode(),
        )
        val compressed1 = first.insertContextCheckpoint(first.messageNodes.last().id, "first summary")!!
        val withMore = compressed1.copy(
            messageNodes = compressed1.messageNodes +
                UIMessage.user("u2").toMessageNode() +
                UIMessage.assistant("a3").toMessageNode(),
        )
        val compressed2 = withMore.insertContextCheckpoint(withMore.messageNodes.last().id, "second summary")!!
        val checkpoint2 = compressed2.messageNodes.last().currentMessage.id
        val checkpoint1 = compressed1.messageNodes.last().currentMessage.id

        val sources = compressed2.summarySources(checkpoint2)!!

        assertEquals(checkpoint1, sources.previousCheckpointId)
        assertEquals(listOf("first summary", "u2", "a3"), sources.messages.map { it.preview })
        assertTrue(sources.messages.first().isCheckpoint)
    }

    @Test
    fun `preview predicts token delta and does not mutate conversation`() {
        val source = conversation(
            UIMessage.user("one two three").toMessageNode(),
            UIMessage.assistant("four five").toMessageNode(),
        )
        val compressed = source.insertContextCheckpoint(source.messageNodes.last().id, "short summary")!!
        val checkpointId = compressed.messageNodes.last().currentMessage.id

        val preview = compressed.previewSummaryEdit(checkpointId, "  a much longer replacement summary text  ")!!

        assertEquals("short summary", preview.oldSummary)
        assertEquals("a much longer replacement summary text", preview.newSummary)
        assertTrue(preview.deltaSummaryTokens > 0)
        assertEquals(preview.newSummaryTokens - preview.oldSummaryTokens, preview.deltaActiveContextTokens)
        assertTrue(preview.isChanged)
        assertEquals(compressed, compressed)
        assertEquals("short summary", compressed.messageNodes.last().currentMessage.toText())
    }

    @Test
    fun `apply replaces only checkpoint summary and keeps originals branches and attachments`() {
        val image = UIMessagePart.Image("file:///tmp/photo.png")
        val branch = MessageNode(
            messages = listOf(
                UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("branch zero"))),
                UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("branch one"), image)),
            ),
            selectIndex = 1,
        )
        val source = conversation(UIMessage.user("before").toMessageNode(), branch)
        val compressed = source.insertContextCheckpoint(branch.id, "old summary")!!
        val checkpointId = compressed.messageNodes.last().currentMessage.id
        val preview = compressed.previewSummaryEdit(checkpointId, "new summary")!!

        val outcome = compressed.applySummaryEdit(checkpointId, preview, "new summary")

        assertTrue(outcome is SummaryEditOutcome.Applied)
        val result = (outcome as SummaryEditOutcome.Applied).conversation
        assertEquals("new summary", result.messageNodes.last().currentMessage.toText())
        assertTrue(result.messageNodes.last().currentMessage.isContextCheckpoint)
        assertEquals(source.messageNodes[0], result.messageNodes[0])
        assertEquals(branch, result.messageNodes[1])
        assertEquals(1, result.messageNodes[1].selectIndex)
        assertEquals(listOf(image), branch.currentMessage.parts.drop(1))
        // 原节点数量不变，仅在检查点处改写摘要
        assertEquals(compressed.messageNodes.size, result.messageNodes.size)
        assertEquals(preview.newSummaryTokens, outcome.preview.oldSummaryTokens)
    }

    @Test
    fun `apply rejects stale summary and changed sources`() {
        val source = conversation(
            UIMessage.user("first").toMessageNode(),
            UIMessage.assistant("second").toMessageNode(),
        )
        val compressed = source.insertContextCheckpoint(source.messageNodes.last().id, "summary")!!
        val checkpointId = compressed.messageNodes.last().currentMessage.id
        val preview = compressed.previewSummaryEdit(checkpointId, "edited")!!

        val staleConversation = compressed.applySummaryEdit(checkpointId, preview, "edited") as SummaryEditOutcome.Applied
        val stale = staleConversation.conversation.applySummaryEdit(checkpointId, preview, "edited again")
        assertEquals(SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.STALE_SUMMARY), stale)

        val changedSource = compressed.copy(
            messageNodes = listOf(
                compressed.messageNodes.first().copy(messages = listOf(UIMessage.user("first changed"))),
            ) + compressed.messageNodes.drop(1),
        )
        val changed = changedSource.applySummaryEdit(checkpointId, preview, "edited")
        assertEquals(SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.SOURCES_CHANGED), changed)

        // 分支切换也改变来源
        val branch = MessageNode(
            messages = listOf(UIMessage.user("selected"), UIMessage.user("other")),
            selectIndex = 0,
        )
        val withBranch = conversation(branch).insertContextCheckpoint(branch.id, "summary")!!
        val branchCheckpoint = withBranch.messageNodes.last().currentMessage.id
        val branchPreview = withBranch.previewSummaryEdit(branchCheckpoint, "x")!!
        val switched = withBranch.copy(
            messageNodes = listOf(branch.copy(selectIndex = 1)) + withBranch.messageNodes.drop(1),
        )
        assertEquals(
            SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.SOURCES_CHANGED),
            switched.applySummaryEdit(branchCheckpoint, branchPreview, "x"),
        )
    }

    @Test
    fun `blank non checkpoint and missing checkpoint are rejected`() {
        val source = conversation(UIMessage.user("only").toMessageNode())
        val compressed = source.insertContextCheckpoint(source.messageNodes.last().id, "summary")!!
        val checkpointId = compressed.messageNodes.last().currentMessage.id
        val userMessageId = compressed.messageNodes.first().currentMessage.id
        val preview = compressed.previewSummaryEdit(checkpointId, "edited")!!

        assertNull(compressed.previewSummaryEdit(checkpointId, "   "))
        assertNull(compressed.previewSummaryEdit(userMessageId, "edited"))
        assertNull(compressed.summarySources(Uuid.random()))
        assertEquals(
            SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.BLANK_SUMMARY),
            compressed.applySummaryEdit(checkpointId, preview, " \n "),
        )
        assertEquals(
            SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.NOT_CHECKPOINT),
            compressed.applySummaryEdit(userMessageId, preview, "edited"),
        )
        assertEquals(
            SummaryEditOutcome.Rejected(SummaryEditOutcome.Reason.NOT_FOUND),
            compressed.applySummaryEdit(Uuid.random(), preview, "edited"),
        )
    }

    @Test
    fun `editing older checkpoint does not change active context estimate`() {
        val first = conversation(UIMessage.user("u0").toMessageNode())
        val one = first.insertContextCheckpoint(first.messageNodes.last().id, "first summary")!!
        val two = one.copy(messageNodes = one.messageNodes + UIMessage.user("u1").toMessageNode())
        val compressed = two.insertContextCheckpoint(two.messageNodes.last().id, "second summary")!!
        val firstCheckpointId = compressed.messageNodes[1].currentMessage.id
        val preview = compressed.previewSummaryEdit(firstCheckpointId, "first summary rewritten")!!

        val outcome = compressed.applySummaryEdit(firstCheckpointId, preview, "first summary rewritten")
        assertTrue(outcome is SummaryEditOutcome.Applied)
        val result = (outcome as SummaryEditOutcome.Applied).conversation
        assertEquals("first summary rewritten", result.messageNodes[1].currentMessage.toText())
        assertEquals("second summary", result.messageNodes.last().currentMessage.toText())
        assertEquals(0, outcome.preview.deltaActiveContextTokens)
        assertNotNull(result.summarySources(compressed.messageNodes.last().currentMessage.id))
    }
}
