package me.rerere.rikkahub.ui.components.message

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * RM4.4.0：成功且可解析为有效文档的 rich_media 工具调用替换为 RichMediaBlock；
 * 失败/进行中的调用保持普通工具步骤。
 */
class ChatMessageCotRichMediaTest {

    private fun richMediaTool(outputText: String) = UIMessagePart.Tool(
        toolCallId = Uuid.random().toString(),
        toolName = RICH_MEDIA_TOOL_NAME,
        input = "{}",
        output = listOf(UIMessagePart.Text(outputText)),
    )

    @Test
    fun `successful rich media call becomes RichMediaBlock`() {
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                richMediaTool(
                    """{"ok":true,"document":{"version":1,"blocks":[{"type":"text","text":"hi"}]}}""",
                ),
            ),
        )

        val parts = message.parts.groupMessageParts()
        assertTrue(parts.any { it is MessagePartBlock.RichMediaBlock })
    }

    @Test
    fun `failed rich media call stays an ordinary tool step`() {
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(richMediaTool("""{"ok":false,"error":"invalid block"}""")),
        )

        val parts = message.parts.groupMessageParts()
        assertTrue(parts.none { it is MessagePartBlock.RichMediaBlock })
    }
}
