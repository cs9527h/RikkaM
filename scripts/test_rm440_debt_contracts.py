#!/usr/bin/env python3
"""RikkaM 4.4.0 P0 历史技术债务盘点台账契约守卫。

只做静态一致性校验：保证 `docs/rm440/DEBT_CLEANUP.md` 结构完整、未完成/阻塞条目
未被清空、历史台账原文件未被债务盘点工作包改动，以及报告中记录的源码事实
（Rm422LatencyTrace 默认关闭）与仓库现状一致。D-038 接线部分已由诊断/性能工作包收口，
本守卫相应校验既定生产路径上的接线事实与打点隐私口径。

不替代真实 Compose 渲染、仪器化与真机/真实 API 验收。
"""
from __future__ import annotations

import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REPORT = ROOT / "docs" / "rm440" / "DEBT_CLEANUP.md"

# 债务盘点工作包按约束不得改动的历史台账 / 版本 / 发布材料。
PROTECTED_PATHS = [
    "RM_RESUME.md",
    "CHANGELOG_MATE.md",
    "docs/releases/",
    "docs/RM3_DELIVERY_LEDGER.md",
    "docs/RM3_DELIVERY_MATRIX.md",
    "docs/RM3_PROGRAM.md",
    "docs/rm3-delivery-matrix.json",
    "docs/rm4/DEV_LEDGER.md",
    "docs/acceptance/rm85-status-matrix.md",
    "docs/acceptance/rm85-manifest.json",
    "docs/rm422/remaining-issues.md",
    "docs/rm421/remaining-issues.md",
    "app/build.gradle.kts",
    "app/src/main/assets/updates.json",
]

# 报告中必须保留的外部阻塞与尚未解决条目编号（不得为清空台账删除）。
BLOCKED_IDS = [f"D-{n:03d}" for n in range(20, 32)]
UNRESOLVED_IDS = [f"D-{n:03d}" for n in range(32, 63)]

CATEGORY_HEADINGS = [
    "已完成且有证据",
    "本轮实际修复",
    "已有等效实现",
    "确认不再适用",
    "外部环境阻塞",
    "尚未解决",
]


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


def git(*args: str) -> str:
    out = subprocess.run(
        ["git", "-C", str(ROOT), *args],
        check=True,
        capture_output=True,
        text=True,
    )
    return out.stdout


class DebtCleanupReportContracts(unittest.TestCase):
    def test_report_exists_and_non_empty(self):
        self.assertTrue(REPORT.is_file(), "DEBT_CLEANUP.md 必须存在")
        text = REPORT.read_text(encoding="utf-8")
        self.assertGreater(len(text), 2000, "报告内容不得为占位空文")

    def test_report_contains_all_six_categories(self):
        text = REPORT.read_text(encoding="utf-8")
        for heading in CATEGORY_HEADINGS:
            self.assertIn(heading, text, f"报告缺少分类章节：{heading}")

    def test_blocked_and_unresolved_entries_preserved(self):
        text = REPORT.read_text(encoding="utf-8")
        missing = [entry for entry in BLOCKED_IDS + UNRESOLVED_IDS if entry not in text]
        self.assertEqual(
            missing,
            [],
            f"未完成/阻塞条目丢失，不得为清空台账删除：{missing}",
        )

    def test_report_has_inventory_and_count_summary(self):
        text = REPORT.read_text(encoding="utf-8")
        self.assertIn("材料清单与总量", text)
        self.assertIn("分类计数汇总", text)

    def test_protected_history_files_untouched(self):
        status = git("status", "--porcelain", "--untracked-files=all")
        changed = [line[3:].strip() for line in status.splitlines() if line.strip()]
        for path in PROTECTED_PATHS:
            for item in changed:
                self.assertFalse(
                    item.startswith(path),
                    f"债务盘点工作包不得改动受保护历史文件：{item}",
                )

    def test_protected_build_and_version_files_untouched(self):
        # 版本号、更新清单、构建脚本等受保护资产不随本次审计/债务整理改动；
        # 常规生产 Kotlin 修复由对应功能/审计工作包负责，不在此一刀切禁止。
        status = git("status", "--porcelain", "--untracked-files=all")
        changed = [line[3:].strip() for line in status.splitlines() if line.strip()]
        protected = [p for p in PROTECTED_PATHS if p.endswith((".kts", ".json"))]
        for item in changed:
            for path in protected:
                self.assertFalse(item.startswith(path), f"受保护构建/版本文件不得改动：{item}")

    def test_latency_trace_defaults_off_and_wired(self):
        """D-038 接线部分收口：轨迹仍默认关闭，已接入文档记录的生产请求/渲染链路。

        真实 TTFT/Token 账单测量仍受外部凭据阻塞（见 D-021），本守卫只校验接线事实：
        默认关闭、生产调用方位于既定路径、打点不传正文/提示词/URL/Key。
        """
        trace = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm422LatencyTrace.kt"
        self.assertTrue(trace.is_file())
        text = trace.read_text(encoding="utf-8")
        self.assertRegex(text, r"enabled\s*=\s*AtomicBoolean\(false\)", "默认必须关闭")

        main_src = ROOT / "app/src/main"
        callers = []
        for kt in main_src.rglob("*.kt"):
            if kt == trace:
                continue
            if "Rm422LatencyTrace" in kt.read_text(encoding="utf-8", errors="ignore"):
                callers.append(str(kt.relative_to(ROOT)))

        expected = {
            "app/src/main/java/me/rerere/rikkahub/RikkaHubApp.kt",
            "app/src/main/java/me/rerere/rikkahub/service/ChatService.kt",
            "app/src/main/java/me/rerere/rikkahub/data/ai/ChatRequestFactory.kt",
            "app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt",
            "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatVM.kt",
        }
        self.assertTrue(expected.issubset(set(callers)), f"轨迹未接入既定生产路径: {sorted(expected - set(callers))}")

        # 打点调用只允许传 turnId 与阶段枚举；不得把正文/提示词/参数/路径/Key 带进轨迹。
        import re
        mark_call = re.compile(r"Rm422LatencyTrace\.mark\(([^)]*)\)")
        for caller in callers:
            body = (ROOT / caller).read_text(encoding="utf-8", errors="ignore")
            for call in mark_call.finditer(body):
                args = [arg.strip() for arg in call.group(1).split(",") if arg.strip()]
                self.assertEqual(2, len(args), f"{caller} 打点参数个数异常: {call.group(0)}")
                self.assertTrue(
                    args[1].startswith("Rm422LatencyTrace.Stage."),
                    f"{caller} 第二参不是阶段枚举: {call.group(0)}",
                )

    def test_report_matches_latency_trace_fact(self):
        report = REPORT.read_text(encoding="utf-8")
        self.assertIn("Rm422LatencyTrace", report)
        self.assertIn("默认关闭", report)


if __name__ == "__main__":
    unittest.main()
