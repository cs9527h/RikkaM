"""RM 4.4.0 P0「UI、国际化及移动端体验」源码级契约守卫。

覆盖本次工作包实际落地的修复（文件预览对话框/ PDF 页签 i18n），并防止回归：

  U001 预览对话框与 PDF 页签的可见界面槽位不得再出现硬编码中文；
        允许保留的仅为内部异常/require 消息与 Markdown 占位兜底（非界面文案）。
  U002 Kotlin 引用到的 `R.string.file_preview_*` 必须在全部 9 个语言目录齐备。
  U003 `file_preview_*` 各语言占位符（%1$s / %1$d …）类型与基准语言一致。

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

LOCALES = (
    "values", "values-zh", "values-zh-rTW", "values-ar", "values-de",
    "values-ja", "values-ko-rKR", "values-ru", "values-th",
)

CJK_RE = re.compile(r"[\u4e00-\u9fff]")
LITERAL_RE = re.compile(r'"([^"]*)"')
PLACEHOLDER_RE = re.compile(r"%(?:\d+\$)?([a-zA-Z])")

# 允许保留在这两个文件里的中文文案：均为非界面槽位（内部异常/require 消息、
# Markdown 图片占位兜底标签）。若新增可见中文必须先入资源，不得挂在这里。
ALLOWED_CJK_LITERALS = {
    "预览解析被取消，可导出原文件。",
    "PDF 没有可预览的页面",
    "PDF 页面尺寸无效",
    "[图片] ${image.alt.orEmpty()}",
}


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


class Rm440UiContractsTest(unittest.TestCase):
    def test_u001_preview_visible_slots_have_no_hardcoded_chinese(self):
        for path in (PREVIEW_DIALOG, PREVIEW_PDF):
            for literal in _cjk_literals(path):
                self.assertIn(
                    literal,
                    ALLOWED_CJK_LITERALS,
                    f"{path.name} 出现未入资源的可见中文文案: {literal!r}",
                )

    def test_u002_preview_strings_exist_in_all_locales(self):
        refs: set[str] = set()
        for path in (PREVIEW_DIALOG, PREVIEW_PDF):
            refs.update(re.findall(r"R\.string\.(file_preview_\w+)", path.read_text(encoding="utf-8")))
        self.assertTrue(refs, "应至少引用一个 file_preview_* 资源键")
        for locale in LOCALES:
            keys = _resource_keys(locale)
            missing = sorted(refs - keys.keys())
            self.assertFalse(missing, f"{locale} 缺少预览文案资源: {missing}")

    def test_u003_preview_placeholder_parity(self):
        baseline = _resource_keys("values")
        baseline_keys = {k: v for k, v in baseline.items() if k.startswith("file_preview_")}
        self.assertTrue(baseline_keys, "基准语言缺少 file_preview_* 资源")
        for locale in LOCALES[1:]:
            keys = _resource_keys(locale)
            for name, base_value in baseline_keys.items():
                self.assertIn(name, keys, f"{locale} 缺少 {name}")
                self.assertEqual(
                    PLACEHOLDER_RE.findall(base_value),
                    PLACEHOLDER_RE.findall(keys[name]),
                    f"{locale}/{name} 占位符与基准语言不一致",
                )


if __name__ == "__main__":
    unittest.main()
