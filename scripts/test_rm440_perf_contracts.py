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


class RemovedDeveloperTraceContractTest(unittest.TestCase):
    """4.4.2 精简：开发者模式耗时轨迹及其设置项必须保持删除状态。"""

    def test_trace_implementation_and_ui_removed(self) -> None:
        self.assertFalse(TRACE.exists())
        self.assertFalse(DEVELOPER_PAGE.exists())

    def test_removed_trace_is_not_wired_back(self) -> None:
        for source in TRACE_SOURCES + [APP_ROOT, SETTINGS]:
            text = read(source)
            for banned in ("Rm422LatencyTrace", "enableLatencyTrace"):
                self.assertNotIn(banned, text, f"{source.name} 仍保留已删除的耗时轨迹: {banned}")


class PromptAndToolGateContractTest(unittest.TestCase):
    def test_default_system_prompt_still_without_protocol_segment(self) -> None:
        factory = read(REQUEST_FACTORY)
        # 旧富媒体协议段只在声明式兼容 opt-in + 总开关 + CHAT + 无 TOOL 能力模型时注入（避免与工具双通道）
        self.assertIn(
            "if (enableRichUi && richMediaDeclarativeCompat && ModelType.CHAT == model.type &&\n"
            "        ModelAbility.TOOL !in model.abilities",
            factory,
        )
        settings = read(SETTINGS)
        self.assertIn("val richMediaDeclarativeCompat: Boolean = false", settings)

    def test_rich_media_tool_description_is_tool_assembly_only(self) -> None:
        tool = read(RICH_TOOL)
        self.assertIn('name = "rich_media"', tool)
        # 工具不向系统提示词追加散文；无 TOOL 能力模型收不到工具定义
        self.assertIn('systemPrompt = { _, _ -> "" }', tool)


class RemovedDeveloperStringsContractTest(unittest.TestCase):
    def test_developer_and_telemetry_strings_removed_in_every_locale(self) -> None:
        for locale in LOCALES:
            keys = strings(locale)
            leftovers = sorted(
                key for key in keys
                if key.startswith(("developer_", "feedback_", "setting_telemetry"))
            )
            self.assertEqual([], leftovers, f"{locale} 仍有已删除功能文案: {leftovers}")


if __name__ == "__main__":
    unittest.main()
