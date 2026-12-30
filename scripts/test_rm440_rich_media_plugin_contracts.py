"""RM4.4.0 「恢复插件/工具调用式富媒体架构」源码级契约守卫。

行为级测试：
- app/src/test/java/me/rerere/rikkahub/data/ai/Rm4NativePromptInjectionTest.kt
- app/src/test/java/me/rerere/rikkahub/data/ai/tools/local/Rm4RichMediaToolTest.kt
- app/src/test/java/me/rerere/rikkahub/data/datastore/RichMediaToolMigrationTest.kt
- app/src/test/java/me/rerere/rikkahub/ui/components/message/ChatMessageCotRichMediaTest.kt
"""
from __future__ import annotations

import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
RES = ROOT / "app/src/main/res"

CHAT_REQUEST = APP / "data/ai/ChatRequestFactory.kt"
LOCAL_TOOLS = APP / "data/ai/tools/local/LocalTools.kt"
LOCAL_OPTION = APP / "data/ai/tools/local/LocalToolOption.kt"
RICH_TOOL = APP / "data/ai/tools/local/Rm4RichMediaTool.kt"
TOOL_FACTORY = APP / "data/ai/tools/ChatToolFactory.kt"
ASSISTANT = APP / "data/model/Assistant.kt"
SETTINGS = APP / "data/datastore/Settings.kt"
FIELDS = APP / "data/datastore/SettingsFields.kt"
NORMALIZATION = APP / "data/datastore/SettingsNormalization.kt"
COT = APP / "ui/components/message/ChatMessageCot.kt"
CHAT_MESSAGE = APP / "ui/components/message/ChatMessage.kt"
EXPORT = APP / "ui/pages/chat/ConversationExport.kt"
RENDERER = APP / "ui/components/rm4/Rm4RichRenderer.kt"

LOCALES = [
    "values",
    "values-zh",
    "values-zh-rTW",
    "values-ar",
    "values-de",
    "values-ja",
    "values-ko-rKR",
    "values-ru",
    "values-th",
]

NEW_STRINGS = {
    "setting_rich_media_declarative_compat_title",
    "setting_rich_media_declarative_compat_desc",
    "assistant_page_local_tools_rich_media_title",
    "assistant_page_local_tools_rich_media_desc",
    "chat_message_tool_rich_media",
    "chat_message_tool_rich_media_with_title",
}


def read(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8")


def strings(locale: str) -> dict[str, str]:
    text = read(RES / locale / "strings.xml")
    return {
        m.group(1): m.group(2)
        for m in re.finditer(r'<string name="([^"]+)">([^<]*)</string>', text)
    }


class RichMediaPluginPromptContractTest(unittest.TestCase):
    def test_default_plain_chat_does_not_inject_protocol_prompt(self) -> None:
        request = read(CHAT_REQUEST)
        # 协议提示词只在声明式兼容模式 + 全局开关 + CHAT + 无 TOOL 能力模型时注入
        self.assertIn(
            "if (enableRichUi && richMediaDeclarativeCompat && ModelType.CHAT == model.type &&\n"
            "        ModelAbility.TOOL !in model.abilities",
            request,
        )
        self.assertIn("richMediaDeclarativeCompat: Boolean = false", request)
        # 默认参数声明：兼容模式关闭
        self.assertIn("richMediaDeclarativeCompat: Boolean = false", request)

    def test_declarative_compat_is_opt_in_and_stable_constant(self) -> None:
        request = read(CHAT_REQUEST)
        # 提示词本体仍是稳定常量，不随轮次变化
        self.assertIn("Rm4RichUiPrompt.build()", request)
        settings = read(SETTINGS)
        self.assertIn("val richMediaDeclarativeCompat: Boolean = false", settings)
        self.assertIn("val enableRichUi: Boolean = true", settings)


class RichMediaToolContractTest(unittest.TestCase):
    def test_local_option_and_assistant_defaults(self) -> None:
        option = read(LOCAL_OPTION)
        self.assertIn('@SerialName("rich_media")', option)
        self.assertIn("data object RichMedia : LocalToolOption()", option)

        assistant = read(ASSISTANT)
        self.assertIn("LocalToolOption.RichMedia", assistant)

    def test_tool_is_gated_by_master_switch_and_uses_loose_schema(self) -> None:
        tools = read(LOCAL_TOOLS)
        self.assertIn("richMediaEnabled: Boolean = true", tools)
        self.assertIn("LocalToolOption.RichMedia", tools)
        self.assertIn("richMediaEnabled", tools)

        factory = read(TOOL_FACTORY)
        self.assertIn("settings.displaySetting.enableRichUi", factory)

        tool = read(RICH_TOOL)
        self.assertIn('name = "rich_media"', tool)
        self.assertIn('"blocks"', tool)
        # 工具不向系统提示词追加散文，避免无 TOOL 能力模型收到工具说明
        self.assertIn("systemPrompt = { _, _ -> \"\" }", tool)

    def test_tool_does_not_execute_arbitrary_code(self) -> None:
        tool = read(RICH_TOOL)
        for banned in ("eval(", "new Function", "ScriptEngine", "javax.script", "Runtime.exec"):
            self.assertNotIn(banned, tool)

    def test_migration_marker_and_normalization(self) -> None:
        settings = read(SETTINGS)
        self.assertIn("val richMediaToolMigrated: Boolean = false", settings)

        fields = read(FIELDS)
        self.assertIn("RICH_MEDIA_TOOL_MIGRATED", fields)
        self.assertIn("Settings::richMediaToolMigrated", fields)

        normalization = read(NORMALIZATION)
        self.assertIn("LocalToolOption.RichMedia", normalization)
        # 空工具列表（用户主动关闭）不追加
        self.assertIn("assistant.localTools.isNotEmpty()", normalization)

    def test_rich_media_envelope_is_excluded_from_output_truncation(self) -> None:
        factory = read(TOOL_FACTORY)
        # 内联渲染从 output 反解 document；截断成文件指针后本地组件读不到，必须原样保留信封。
        self.assertIn("TOOLS_WITHOUT_OUTPUT_TRUNCATION", factory)
        self.assertIn('"rich_media"', factory)
        self.assertRegex(
            factory,
            r"TOOLS_WITHOUT_OUTPUT_TRUNCATION\s*=\s*setOf\([^)]*\"rich_media\"[^)]*\)",
        )


class RichMediaRenderingContractTest(unittest.TestCase):
    def test_group_parts_classifies_successful_rich_media(self) -> None:
        cot = read(COT)
        self.assertIn("data class RichMediaBlock", cot)
        self.assertIn("RICH_MEDIA_TOOL_NAME = \"rich_media\"", cot)

    def test_message_and_export_render_block(self) -> None:
        self.assertIn("MessagePartBlock.RichMediaBlock", read(CHAT_MESSAGE))
        self.assertIn("MessagePartBlock.RichMediaBlock", read(EXPORT))
        self.assertIn("Rm4RichDocumentsContent", read(CHAT_MESSAGE))
        self.assertIn("Rm4RichDocumentsContent", read(EXPORT))

    def test_renderer_reuses_native_pipeline(self) -> None:
        renderer = read(RENDERER)
        self.assertIn("fun Rm4RichDocumentsContent(", renderer)
        self.assertIn("Rm4NativeRichMedia.normalize(it)", renderer)
        # 同一批文档共享一份参数状态，不跨消息泄漏
        self.assertIn("Rm4SharedParameterState()", renderer)


class RichMediaStringsContractTest(unittest.TestCase):
    def test_new_strings_present_in_every_locale(self) -> None:
        for locale in LOCALES:
            keys = strings(locale)
            missing = NEW_STRINGS - set(keys)
            self.assertEqual(set(), missing, f"{locale} 缺少字符串: {missing}")

    def test_non_english_locales_are_not_english_placeholder(self) -> None:
        base = strings("values")
        for locale in LOCALES[1:]:
            translated = strings(locale)
            for key in NEW_STRINGS:
                self.assertNotEqual(
                    base[key],
                    translated[key],
                    f"{locale} 的 {key} 仍是英文占位",
                )

    def test_master_switch_keeps_plugin_semantics(self) -> None:
        base = strings("values")
        self.assertIn("Rich media", base["setting_rich_ui_title"])
        for locale in LOCALES[1:]:
            keys = strings(locale)
            self.assertIn("setting_rich_ui_title", keys)
            self.assertIn("setting_rich_ui_desc", keys)


if __name__ == "__main__":
    unittest.main()
