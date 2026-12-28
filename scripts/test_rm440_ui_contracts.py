"""RM 4.4.0 P0「UI、国际化及移动端体验」源码级契约守卫。

覆盖本工作包两轮实际落地的修复（文件预览对话框 / PDF 页签、关于与更新页、
安装中转页、聊天选择模型提示、WebView 预览、统计费用估算等页面 i18n；
文件列表触控目标与列表项 key 等体验修复），并防止回归：

  U001 已迁移页面的可见界面槽位不得再出现硬编码中文；
        允许保留的仅为内部异常/require 消息与 Markdown 占位兜底（非界面文案）。
  U002 已迁移页面 Kotlin 引用到的 `R.string.*` 必须在全部 9 个语言目录齐备。
  U003 本轮新增前缀的资源键，各语言占位符（%1$s / %1$d …）类型与基准语言一致。
  U004 自绘 Material `IconButton` 不得把命中区域压到 48dp 最小触控目标以下。

本守卫只盯本工作包改动过的文件；其他页面的存量文案在 docs/rm440/UI_I18N_AUDIT.md
登记为待迁移项，由对应工作包处理，不在此门禁内强行断言。
"""
from __future__ import annotations

import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
RES = ROOT / "app/src/main/res"

PREVIEW_DIALOG = UI / "components/file/ManagedFilePreviewDialog.kt"
PREVIEW_PDF = UI / "components/file/ManagedFilePreviewPdf.kt"
ABOUT_PAGE = UI / "pages/setting/SettingAboutPage.kt"
INSTALL_ACTIVITY = UI / "activity/UpdateInstallActivity.kt"
CHAT_PAGE = UI / "pages/chat/ChatPage.kt"
WEBVIEW_PAGE = UI / "pages/webview/WebViewPage.kt"
STATS_PAGE = UI / "pages/stats/StatsPage.kt"

# 第二轮新增的体验修复页面（触控目标 / 列表项 key）。
FILES_PAGE = UI / "pages/setting/SettingFilesPage.kt"
FILES_CONTENT = UI / "pages/setting/SettingFilesContent.kt"

I18N_FILES = (
    PREVIEW_DIALOG, PREVIEW_PDF, ABOUT_PAGE, INSTALL_ACTIVITY,
    CHAT_PAGE, WEBVIEW_PAGE, STATS_PAGE,
)
UX_FILES = (FILES_PAGE, FILES_CONTENT)

LOCALES = (
    "values", "values-zh", "values-zh-rTW", "values-ar", "values-de",
    "values-ja", "values-ko-rKR", "values-ru", "values-th",
)

# 本轮新增资源键的前缀；U003 占位符一致性只校验这些前缀，避免牵动历史共享键。
OWNED_PREFIXES = (
    "file_preview_", "about_page_", "update_install_",
    "webview_preview_", "stats_page_cost_", "chat_page_select_model_first",
)

CJK_RE = re.compile(r"[\u4e00-\u9fff]")
LITERAL_RE = re.compile(r'"([^"]*)"')
PLACEHOLDER_RE = re.compile(r"%(?:\d+\$)?([a-zA-Z])")

# 允许保留在这些文件里的中文文案：均为非界面槽位（内部异常/require 消息、
# Markdown 图片占位兜底标签）。若新增可见中文必须先入资源，不得挂在这里。
ALLOWED_CJK_LITERALS = {
    "预览解析被取消，可导出原文件。",
    "PDF 没有可预览的页面",
    "PDF 页面尺寸无效",
    "[图片] ${image.alt.orEmpty()}",
}

# Material `IconButton` 自身的 `modifier = Modifier.size(x.dp)` 把命中区域压到
# 48dp 以下的反模式；注意不匹配内部 `Icon(..., Modifier.size(20.dp))` 的图标尺寸。
TOUCH_TARGET_RE = re.compile(r"IconButton\([^)]*modifier = Modifier\.size\((\d+)\.dp\)")


def _cjk_literals(path: pathlib.Path) -> list[str]:
    literals: list[str] = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if line.startswith("//") or line.startswith("*"):
            continue
        for literal in LITERAL_RE.findall(raw):
            if CJK_RE.search(literal):
                literals.append(literal)
    return literals


def _resource_keys(locale_dir: str) -> dict[str, str]:
    keys: dict[str, str] = {}
    for xml in (RES / locale_dir).glob("*.xml"):
        for match in re.finditer(
            r'<string\b[^>]*\bname="([^"]+)"[^>]*>(.*?)</string>', xml.read_text(encoding="utf-8"), re.DOTALL
        ):
            keys[match.group(1)] = match.group(2)
    return keys


def _all_string_refs(paths: tuple[pathlib.Path, ...]) -> set[str]:
    refs: set[str] = set()
    for path in paths:
        refs.update(re.findall(r"R\.string\.(\w+)", path.read_text(encoding="utf-8")))
    return refs


class Rm440UiContractsTest(unittest.TestCase):
    def test_u001_visible_slots_have_no_hardcoded_chinese(self):
        for path in I18N_FILES:
            for literal in _cjk_literals(path):
                self.assertIn(
                    literal,
                    ALLOWED_CJK_LITERALS,
                    f"{path.name} 出现未入资源的可见中文文案: {literal!r}",
                )

    def test_u002_strings_exist_in_all_locales(self):
        refs = _all_string_refs(I18N_FILES)
        self.assertTrue(refs, "应至少引用一个资源键")
        for locale in LOCALES:
            keys = _resource_keys(locale)
            missing = sorted(refs - keys.keys())
            self.assertFalse(missing, f"{locale} 缺少资源: {missing}")

    def test_u003_owned_key_placeholder_parity(self):
        baseline = _resource_keys("values")
        owned = {k: v for k, v in baseline.items() if k.startswith(OWNED_PREFIXES)}
        self.assertTrue(owned, "基准语言缺少本轮归属资源")
        for locale in LOCALES[1:]:
            keys = _resource_keys(locale)
            for name, base_value in owned.items():
                self.assertIn(name, keys, f"{locale} 缺少 {name}")
                self.assertEqual(
                    PLACEHOLDER_RE.findall(base_value),
                    PLACEHOLDER_RE.findall(keys[name]),
                    f"{locale}/{name} 占位符与基准语言不一致",
                )

    def test_u004_icon_button_touch_target_not_shrunk(self):
        for path in UX_FILES:
            for raw in path.read_text(encoding="utf-8").splitlines():
                for match in TOUCH_TARGET_RE.finditer(raw):
                    size = int(match.group(1))
                    self.assertGreaterEqual(
                        size, 48,
                        f"{path.name}:{path.read_text(encoding='utf-8').splitlines().index(raw) + 1} "
                        f"IconButton 命中区域被压到 {size}dp (<48dp 最小触控目标)",
                    )


if __name__ == "__main__":
    unittest.main()
