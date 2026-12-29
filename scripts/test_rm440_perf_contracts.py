"""RM4.4.0 性能优化接线源码契约守卫：耗时诊断轨迹接入 + Token 对照口径。

行为级测试（JVM 单测，不在本脚本内运行）：
- app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm422LatencyTraceTest.kt

本脚本只做源码级断言：
- 关键阶段打点确实接在生产请求/解析/渲染链路上；
- 轨迹默认关闭、关闭早退，打点不传正文/提示词/URL/Key；
- 未新增默认模型请求；默认系统提示词仍不注入富媒体协议段，rich_media 描述受门控；
- 新增设置项默认 false 且九语言文案齐备。
"""
from __future__ import annotations

import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
RES = ROOT / "app/src/main/res"

TRACE = APP / "data/ai/rm4/Rm422LatencyTrace.kt"
CHAT_VM = APP / "ui/pages/chat/ChatVM.kt"
CHAT_SERVICE = APP / "service/ChatService.kt"
REQUEST_FACTORY = APP / "data/ai/ChatRequestFactory.kt"
RENDERER = APP / "ui/components/rm4/Rm4RichRenderer.kt"
SETTINGS = APP / "data/datastore/Settings.kt"
APP_ROOT = APP / "RikkaHubApp.kt"
DEVELOPER_PAGE = APP / "ui/pages/setting/SettingDeveloperPage.kt"
RICH_TOOL = APP / "data/ai/tools/local/Rm4RichMediaTool.kt"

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
    "developer_latency_trace_title",
    "developer_latency_trace_desc",
}

# 生产链路里允许出现的轨迹打点文件（避免把测试/遥测文件误算进来）
TRACE_SOURCES = [CHAT_VM, CHAT_SERVICE, REQUEST_FACTORY, RENDERER]


def read(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8")


def strings(locale: str) -> dict[str, str]:
    text = read(RES / locale / "strings.xml")
    return {
        m.group(1): m.group(2)
        for m in re.finditer(r'<string name="([^"]+)">([^<]*)</string>', text)
    }


class TraceWiringContractTest(unittest.TestCase):
    def test_send_tap_marked_at_chat_vm_entry(self) -> None:
        vm = read(CHAT_VM)
        self.assertIn("Rm422LatencyTrace.begin(", vm)
        self.assertIn("Stage.SEND_TAP", vm)
        # 发送入口用会话 id + 队首消息 id 构造稳定标识
        self.assertIn("Rm422LatencyTrace.turnId(", vm)

    def test_service_chain_stages_wired(self) -> None:
        service = read(CHAT_SERVICE)
        for stage in (
            "Stage.CONTEXT_ASSEMBLY",
            "Stage.REQUEST_SENT",
            "Stage.FIRST_REASONING_TOKEN",
            "Stage.FIRST_CONTENT_TOKEN",
            "Stage.REASONING_DONE",
            "Stage.CONTENT_DONE",
        ):
            self.assertIn(stage, service)
        # 正常/取消/失败都收口到 finish
        self.assertIn("Rm422LatencyTrace.finish(traceTurn)", service)
        self.assertIn("Rm422LatencyTrace.ensureBegin(traceTurn)", service)

    def test_system_prompt_stage_marked_in_factory(self) -> None:
        factory = read(REQUEST_FACTORY)
        self.assertIn("Stage.SYSTEM_PROMPT", factory)
        self.assertIn("traceTurnId: String? = null", factory)
        self.assertIn("turn.traceTurnId", factory)

    def test_parse_render_visible_stages_wired(self) -> None:
        renderer = read(RENDERER)
        self.assertIn("Stage.RICH_PARSE", renderer)
        self.assertIn("Stage.RENDER_FRAME", renderer)
        self.assertIn("Stage.FIRST_VISIBLE_RENDER", renderer)

    def test_mark_calls_carry_no_message_body_or_prompt(self) -> None:
        # 打点只允许传 turnId 与阶段枚举；不得把正文/提示词/参数/路径/Key 带进轨迹。
        call_pattern = re.compile(r"Rm422LatencyTrace\.mark\(([^)]*)\)")
        for source in TRACE_SOURCES:
            text = read(source)
            for call in call_pattern.finditer(text):
                args = [arg.strip() for arg in call.group(1).split(",") if arg.strip()]
                self.assertEqual(2, len(args), f"{source.name} 打点参数个数异常: {call.group(0)}")
                self.assertTrue(
                    args[1].startswith("Rm422LatencyTrace.Stage."),
                    f"{source.name} 第二参不是阶段枚举: {call.group(0)}",
                )

    def test_trace_model_stores_no_content(self) -> None:
        trace = read(TRACE)
        # 快照数据类只含阶段、耗时、哈希
        self.assertIn("data class StageMark(", trace)
        self.assertIn("data class TurnSnapshot(", trace)
        # 轨迹模型本身不读正文、不记 URL/Key，也不写日志正文
        for banned in ("message.text", "systemPrompt", "apiKey", "URL(", "Log."):
            self.assertNotIn(banned, trace)


class DefaultOffAndSettingsContractTest(unittest.TestCase):
    def test_trace_default_disabled_and_early_exit(self) -> None:
        trace = read(TRACE)
        self.assertIn("private val enabled = AtomicBoolean(false)", trace)
        # 关闭时 begin/mark/finish 先判开关，连时钟都不读
        for entry in ("fun begin(", "fun mark(", "fun finish(", "fun ensureBegin("):
            self.assertIn(entry, trace)
        self.assertIn("if (!enabled.get()) return", trace)

    def test_setting_default_false_and_restored_at_startup(self) -> None:
        settings = read(SETTINGS)
        self.assertIn("val enableLatencyTrace: Boolean = false", settings)

        app = read(APP_ROOT)
        self.assertIn("Rm422LatencyTrace.setEnabled(", app)
        self.assertIn("settings.displaySetting.enableLatencyTrace", app)

        developer = read(DEVELOPER_PAGE)
        self.assertIn("enableLatencyTrace", developer)
        self.assertIn("settingsStore.update", developer)

    def test_no_new_default_model_request(self) -> None:
        # 轨迹接线只在既有请求链路打点；UI 路径（发送入口/渲染）不得新增 provider/generateText/默认模型调用。
        ui_sources = [CHAT_VM, RENDERER]
        for source in ui_sources:
            text = read(source)
            for banned in ("generateText(", "chatCompletions(", "completions.create"):
                self.assertNotIn(banned, text, f"{source.name} 出现新的模型请求: {banned}")


class PromptAndToolGateContractTest(unittest.TestCase):
    def test_default_system_prompt_still_without_protocol_segment(self) -> None:
        factory = read(REQUEST_FACTORY)
        # 旧富媒体协议段仍只在声明式兼容 opt-in + 总开关 + CHAT 模型时注入
        self.assertIn(
            "if (enableRichUi && richMediaDeclarativeCompat && ModelType.CHAT == model.type)",
            factory,
        )
        settings = read(SETTINGS)
        self.assertIn("val richMediaDeclarativeCompat: Boolean = false", settings)

    def test_rich_media_tool_description_is_tool_assembly_only(self) -> None:
        tool = read(RICH_TOOL)
        self.assertIn('name = "rich_media"', tool)
        # 工具不向系统提示词追加散文；无 TOOL 能力模型收不到工具定义
        self.assertIn('systemPrompt = { _, _ -> "" }', tool)


class PerfStringsContractTest(unittest.TestCase):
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


if __name__ == "__main__":
    unittest.main()
