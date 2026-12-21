"""用户明确要求的聊天交互契约：悬浮窗双击返回、删除消息只保留一层确认。"""
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
FLOATING = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/floating/ChatFloatingWindows.kt").read_text(encoding="utf-8")
FLOATING_CONTENT = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/floating/ChatFloatingContent.kt").read_text(encoding="utf-8")
CHAT_MESSAGE = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessage.kt").read_text(encoding="utf-8")
CHAT_PAGE = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatPage.kt").read_text(encoding="utf-8")


class ChatUxContractsTest(unittest.TestCase):
    def test_collapsed_floating_bubble_double_click_returns_to_app(self):
        self.assertIn("onDoubleClick = { openConversation(state.conversationId) }", FLOATING)
        self.assertIn("onDoubleClick: (() -> Unit)? = null", FLOATING_CONTENT)
        self.assertRegex(FLOATING_CONTENT, r"\.combinedClickable\([\s\S]*?onDoubleClick = onDoubleClick")

    def test_expanded_floating_panel_title_double_click_returns_to_app(self):
        header = FLOATING_CONTENT.split("private fun PanelHeader(", 1)[1].split("\n@Composable", 1)[0]
        self.assertIn("onDoubleClick = onOpenConversation", header)
        self.assertIn("combinedClickable(onClick = {}, onDoubleClick = onOpenConversation)", header)

    def test_message_delete_has_exactly_one_confirmation_dialog(self):
        # 用户要求：删除消息前面已有确认，不要再叠第二层确认弹窗
        self.assertNotIn("pendingDeleteMessage", CHAT_PAGE)
        self.assertNotIn("chat_page_delete_message_confirm", CHAT_PAGE)
        self.assertEqual(1, CHAT_PAGE.count("RikkaConfirmDialog("))
        # ChatMessage 里唯一的删除确认弹窗覆盖全部消息类型（通知/检查点/普通消息）
        delete_block = CHAT_MESSAGE.split("if (showDeleteConfirm) {", 1)[1].split("if (showRegenerateConfirm)", 1)[0]
        self.assertIn("RikkaConfirmDialog(", delete_block)
        self.assertIn("chat_page_delete_message_confirm", delete_block)
        all_sources = "\n".join(
            path.read_text(encoding="utf-8")
            for path in (ROOT / "app/src/main/java").rglob("*.kt")
        )
        self.assertEqual(1, len(re.findall(r"R\.string\.chat_page_delete_message_confirm", all_sources)))
        # 页面层在确认后直接删除，不再弹第二个对话框
        page_delete = CHAT_PAGE.split("onDelete = {", 2)[2].split("},", 1)[0]
        self.assertIn("vm.deleteMessage(it)", page_delete)
        self.assertNotIn("showDeleteConfirm = true", page_delete)


if __name__ == "__main__":
    unittest.main()
