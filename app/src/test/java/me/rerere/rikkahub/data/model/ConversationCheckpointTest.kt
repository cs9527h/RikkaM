package me.rerere.rikkahub.data.model

import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.limitContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationCheckpointTest {
    @Test
    fun `context checkpoint is inserted after the anchor node without touching other nodes`() {
        val nodes = List(4) { UIMessage.user("message $it").toMessageNode() }
        val source = Conversation(assistantId = Uuid.random(), messageNodes = nodes)

        val result = source.insertContextCheckpoint(afterNodeId = nodes[1].id, summary = "summary")!!

        assertEquals(nodes.subList(0, 2), result.messageNodes.subList(0, 2))
        assertEquals(nodes.subList(2, 4), result.messageNodes.subList(3, 5))
        val checkpoint = result.messageNodes[2].currentMessage
        assertTrue(checkpoint.isContextCheckpoint)
        assertEquals("summary", checkpoint.toText())
        // 只有检查点之后的消息会继续发送给模型
        assertEquals(result.currentMessages.subList(2, 5), result.currentMessages.limitContext(0))
    }

    @Test
    fun `undo compression removes only the checkpoint and keeps branches and all originals`() {
        val branch = MessageNode(
            messages = listOf(UIMessage.user("first branch"), UIMessage.user("selected branch")),
            selectIndex = 1,
        )
        val nodes = listOf(
            UIMessage.user("message 0").toMessageNode(),
            UIMessage.user("message 1").toMessageNode(),
            branch,
            UIMessage.user("message 3").toMessageNode(),
        )
        val source = Conversation(assistantId = Uuid.random(), messageNodes = nodes)
        val compressed = source.insertContextCheckpoint(afterNodeId = branch.id, summary = "summary")!!

        val checkpointId = compressed.messageNodes[3].currentMessage.id
        val undone = compressed.undoCompression(checkpointId)!!

        assertEquals(source, undone)
        assertEquals(nodes, undone.messageNodes)
        assertEquals(1, undone.messageNodes[2].selectIndex)
        // 不是检查点的消息不能被当成压缩来撤销
        assertNull(compressed.undoCompression(branch.currentMessage.id))
        assertNull(compressed.undoCompression(Uuid.random()))
    }

    @Test
    fun `context checkpoint is not inserted when the anchor node is gone`() {
        val source = Conversation(
            assistantId = Uuid.random(),
            messageNodes = listOf(UIMessage.user("message").toMessageNode()),
        )

        assertNull(source.insertContextCheckpoint(afterNodeId = Uuid.random(), summary = "summary"))
    }
}
