#!/usr/bin/env python3
"""RikkaM 4.2.0 视觉重塑源码级契约守卫。

这些断言不是用来代替真实 Compose 渲染测试的：真实布局/截图/语义由
Rm42VisualRedesignAcceptanceTest 和既有 rm4-surface/聊天契约测试覆盖。
本文件只防止后续重构把 4.2 的关键设计决策悄悄改回旧实现或忘记接入 CI。
"""
from __future__ import annotations

import json
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


class Rm42VisualRedesignContracts(unittest.TestCase):
    def test_version_is_bumped_and_release_note_exists(self):
        gradle = read("app/build.gradle.kts")
        self.assertRegex(gradle, r"versionCode\s*=\s*125\b")
        self.assertRegex(gradle, r'versionName\s*=\s*"4\.4\.0"')
        self.assertIn("VERSION: '4.4.0'", read(".github/workflows/release.yml"))
        updates = json.loads(read("app/src/main/assets/updates.json"))
        latest = updates["releases"][0]
        self.assertEqual("4.4.0", latest["version"])
        self.assertEqual("v4.4.0", latest["tag"])
        self.assertFalse(bool(latest.get("prerelease")))
        note = read("docs/releases/4.2.2.md")
        self.assertIn("已正式发布稳定版", note)
        self.assertNotIn("开发候选，未发布", note)
        released421 = read("docs/releases/4.2.1.md")
        self.assertIn("已正式发布", released421)
        self.assertNotIn("开发候选，未发布", released421)
        released = read("docs/releases/4.2.0.md")
        self.assertIn("已正式发布", released)
        self.assertNotIn("开发候选，未发布", released)
        baseline = json.loads(read("docs/perf/baseline.json"))
        self.assertEqual("4.4.0", baseline["version"])
        self.assertFalse(baseline["measured"])

    def test_design_tokens_are_centralized(self):
        design = read("app/src/main/java/me/rerere/rikkahub/ui/theme/Rm42Design.kt")
        self.assertIn("object Rm42Design", design)
        self.assertIn("val readingMaxWidth = 760.dp", design)
        self.assertIn("const val userBubbleMaxWidthFraction = 0.84f", design)
        self.assertIn("val userBubbleRadius = 22.dp", design)
        self.assertIn("val composerRadius = 28.dp", design)
        self.assertIn("val codeRadius = 14.dp", design)
        self.assertIn("surfaceContainerHighest", design)

    def test_chat_message_uses_reading_first_layout_without_repeated_header(self):
        source = read("app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessage.kt")
        # 默认不渲染每条消息前重复的头像/模型名标题栏；旧设置通过显式总开关保留。
        self.assertIn("showMessageIdentityHeader", source)
        self.assertIn("settings.showMessageIdentityHeader", source)
        settings = read("app/src/main/java/me/rerere/rikkahub/data/datastore/Settings.kt")
        self.assertIn("val showMessageIdentityHeader: Boolean = false", settings)
        self.assertNotIn("if (!message.parts.isEmptyUIMessage()) {\n            Row(", source)
        self.assertIn("BoxWithConstraints", source)
        self.assertIn("Rm42Design.userBubbleColor", source)
        self.assertIn("Rm42Design.userBubbleMaxWidthFraction", source)
        # 操作栏/时间/用量与无障碍契约仍由原组件承担。
        self.assertIn("ChatMessageMetaBlock(visual = visual)", source)
        self.assertIn("ChatMessageActionButtons(", source)

    def test_composer_and_code_use_unified_surface_language(self):
        chat_input = read("app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatInput.kt")
        self.assertIn("val containerColor = Rm42Design.composerColor", chat_input)
        self.assertIn("val containerShape = Rm42Design.composerShape", chat_input)
        self.assertIn("Rm42Design.composerContentShape", chat_input)
        self.assertNotIn("val themeShape = MaterialTheme.shapes.largeIncreased", chat_input)
        code = read("app/src/main/java/me/rerere/rikkahub/ui/components/richtext/HighlightCodeBlock.kt")
        self.assertIn("Rm42Design.codeShape", code)
        self.assertIn("Rm42Design.codeBlockColor", code)
        self.assertNotIn(".background(MaterialTheme.colorScheme.surfaceContainerHighest)", code)
        markdown = read("app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MaterialMarkdown.kt")
        self.assertIn("FontWeight.SemiBold", markdown)
        self.assertIn("floatArrayOf(1.42f, 1.28f, 1.16f, 1.07f, 1f, 0.94f)", markdown)
        self.assertIn("background = colorScheme.surfaceContainerHigh", markdown)

    def test_screenshot_acceptance_test_is_registered_in_rm4_surface_batch(self):
        workflow = read(".github/workflows/daily-build.yml")
        lines = [line for line in workflow.splitlines() if "run_instrumented_test_batch.sh rm4-surface" in line]
        self.assertEqual(1, len(lines))
        parts = lines[0].split("'")
        classes = parts[1].split(",")
        expected = parts[2].split()
        self.assertEqual(classes, expected)
        target = "me.rerere.rikkahub.ui.pages.chat.Rm42VisualRedesignAcceptanceTest"
        self.assertIn(target, classes)
        self.assertEqual(workflow.count(target), 2)
        test_src = read("app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/Rm42VisualRedesignAcceptanceTest.kt")
        for shot in [
            '"rm42-chat-light.png"',
            '"rm42-chat-dark.png"',
            '"rm42-chat-light-font200.png"',
            '"rm42-chat-rich.png"',
        ]:
            self.assertIn(shot, test_src)
        self.assertIn("MediaStore.Images.Media.EXTERNAL_CONTENT_URI", test_src)
        self.assertIn("Environment.DIRECTORY_PICTURES + \"/RikkaM-RM4\"", test_src)
        self.assertIn("rm42_user_turn", test_src)
        self.assertIn("rm42_assistant_content", test_src)
        self.assertIn("chat_input", test_src)
        self.assertIn("确定已知量", test_src)
        self.assertIn("2. 代入公式", test_src)


if __name__ == "__main__":
    unittest.main()
