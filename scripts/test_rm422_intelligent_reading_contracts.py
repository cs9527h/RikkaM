#!/usr/bin/env python3
"""RikkaM 4.2.2 轻量化原生富媒体与智能阅读体验升级 源码级契约守卫。

不替代真实 Compose 渲染、仪器化与真机/真实 API 验收；只防止 4.2.2 的关键改动在后续提交中被意外回退。
"""
from __future__ import annotations

import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


class Rm422IntelligentReadingContracts(unittest.TestCase):
    def test_candidate_version_is_4_2_2_and_unreleased(self):
        gradle = read("app/build.gradle.kts")
        self.assertRegex(gradle, r"versionCode\s*=\s*124\b")
        self.assertRegex(gradle, r'versionName\s*=\s*"4\.2\.2"')
        self.assertIn("VERSION: '4.2.2'", read(".github/workflows/release.yml"))
        updates = json.loads(read("app/src/main/assets/updates.json"))
        latest = updates["releases"][0]
        self.assertEqual("4.2.2", latest["version"])
        self.assertEqual("v4.2.2", latest["tag"])
        self.assertFalse(latest["prerelease"])
        self.assertIn("开发候选", latest["body"])
        self.assertIn("不发布", latest["body"])
        note = read("docs/releases/4.2.2.md")
        self.assertIn("开发候选", note)
        self.assertNotIn("已正式发布稳定版", note)
        # 4.2.1 正式发布说明与资产完成状态不被 4.2.2 候选改写。
        released = read("docs/releases/4.2.1.md")
        self.assertIn("已正式发布", released)
        self.assertNotIn("开发候选，未发布", released)
        baseline = json.loads(read("docs/perf/baseline.json"))
        self.assertEqual("4.2.2", baseline["version"])
        self.assertFalse(baseline["measured"])
        self.assertIn("unmeasured_for_4.2.2", baseline["physicalDeviceStatus"])

    def test_prompt_slimming_and_lightweight_aliases(self):
        prompt_src = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt")
        match = re.search(r'fun build\(\): String = """(.*?)"""\.trimIndent\(\)', prompt_src, re.S)
        self.assertIsNotNone(match)
        body = match.group(1).strip()
        # 精简目标：字符数与真实分词 Token 均下降 30%–50%，保留必要协议/安全/兼容规则。
        self.assertLessEqual(len(body), 3600)
        self.assertGreaterEqual(len(body), 2500)
        for token in (
            "```rm4-ui", '"version":1', "calc=science_calc", "plot=science_plot", "func=function_plot",
            "sim=simulator", "wave=waveform", "expr=expression", "params=parameters", "vars=variables",
            "outs=outputs", "lbl=label", "一次回复最多 3 个交互组件", "不要用付费生图模型猜测",
            "没有工具的普通文本模型也使用同一协议", "即使省略 outputs",
            "数学、物理、化学、电气、计算机、经济", "\\begin{aligned}", "\\begin{cases}",
            "xLabel", "yUnit", "y2Label", '"axis":"left|right"', '"primary"', "primary:true",
            "stage", "阶段式教学", "科学", "不要编造", "COMPUTED", "技术详情",
        ):
            self.assertIn(token, body, f"提示词缺少必要规则: {token}")
        self.assertNotIn("$$", body)
        report = json.loads(read("docs/rm422/prompt_tokens.json"))
        self.assertEqual(len(body), report["after"]["chars"])
        self.assertIn("tiktoken", report["method"].lower())
        for key in ("cl100k_base", "o200k_base"):
            self.assertGreaterEqual(report["reduction"][key]["percent"], 30.0)
            self.assertLessEqual(report["reduction"][key]["percent"], 50.0)
            self.assertLess(report["after"][key], report["before"][key])
            self.assertGreater(report["before"][key], 0)

    def test_protocol_aliases_and_incremental_parse_are_wired(self):
        native = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4NativeRichMedia.kt")
        for token in (
            "typeAliases", "fieldAliases", "normalizeAliasElement", '"calc" to "science_calc"',
            '"plot" to "science_plot"', '"func" to "function_plot"', '"sim" to "simulator"',
            '"wave" to "waveform"', '"expr" to "expression"', '"params" to "parameters"',
            '"vars" to "variables"', '"outs" to "outputs"', '"lbl" to "label"',
            "normalizeAliasElement(element)", "normalizeRichElement(aliasedElement",
        ):
            self.assertIn(token, native)
        cache = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4IncrementalParseCache.kt")
        for token in ("object Rm4IncrementalParseCache", "fun prepare(content: String", "fun clear()", "MAX_ENTRIES", "synchronized(lock)", "Rm4NativeRichMedia.prepare(split.tail"):
            self.assertIn(token, cache)
        renderer = read("app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt")
        self.assertIn("Rm4IncrementalParseCache.prepare(content, streaming = streaming)", renderer)
        self.assertNotIn("remember(content, streaming) { Rm4NativeRichMedia.prepare", renderer)

    def test_streaming_render_reuse_and_semantic_gaps(self):
        renderer = read("app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt")
        self.assertIn("if (streaming) {\n            emptyList<Rm4ConsistencyIssue>()", renderer)
        self.assertIn("parsed.segments.map { segment ->", renderer)
        self.assertIn("remember(segment, hasRichDocument)", renderer)
        self.assertIn("remember(segment) { Rm4SemanticLayout.organize(segment.document) }", renderer)
        self.assertIn("4.2.2 语义间距", renderer)
        self.assertIn("Spacer(Modifier.height(gap))", renderer)
        test_files = [
            "app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol422Test.kt",
            "app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4IncrementalParseCacheTest.kt",
        ]
        for rel in test_files:
            self.assertTrue((ROOT / rel).is_file(), rel)

    def test_math_integration_and_smart_number_format(self):
        math = read("app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MathBlock.kt")
        # 普通公式不再使用厚重卡片 Surface；保留长公式全屏与查看器能力。
        self.assertNotIn("MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.62f)", math)
        self.assertIn("FormulaReaderDialog", math)
        self.assertIn("combinedClickable(", math)
        self.assertIn("onLongClick = openReader", math)
        self.assertIn("isLongFormula", math)
        self.assertIn("rm4UiText(\"全屏\", \"Full screen\")", math)
        self.assertIn("Rm42Design.panelShape", math)
        fmt = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormat.kt")
        for token in (
            "DEFAULT_OUTPUT_SIGNIFICANT_DIGITS = 4", "FULL_OUTPUT_SIGNIFICANT_DIGITS = 12",
            "fun fullOutputNumber(", "fun fullOutputQuantity(", "siPrefixableUnits",
            "outputNumber(value, digits)", "siPrefix(value, trimmedUnit, effectiveDigits)",
        ):
            self.assertIn(token, fmt)
        self.assertIn("maxOf(digits.coerceIn(1, 12), DEFAULT_OUTPUT_SIGNIFICANT_DIGITS)", fmt)
        # 通用逻辑不得硬编码具体学科样例。
        for forbidden in ("7.0588", "节点电压法", "欧姆定律"):
            self.assertNotIn(forbidden, fmt)
        for rel in (
            "app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm422DisplayFormatTest.kt",
            "docs/rm422/TOKEN_COMPARISON.md",
        ):
            self.assertTrue((ROOT / rel).is_file(), rel)

    def test_latency_trace_model_and_audit(self):
        trace = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm422LatencyTrace.kt")
        for token in (
            "object Rm422LatencyTrace", "enum class Stage", "SEND_TAP", "CONTEXT_ASSEMBLY",
            "SYSTEM_PROMPT", "REQUEST_SENT", "FIRST_REASONING_TOKEN", "FIRST_CONTENT_TOKEN",
            "FIRST_VISIBLE_RENDER", "REASONING_DONE", "CONTENT_DONE", "RICH_PARSE", "RENDER_FRAME",
            "COMPLETED", "fun setEnabled(", "fun begin(", "fun mark(", "fun finish(",
            "fun snapshot(", "fun clear()", "MAX_TURNS", "SHA-256",
        ):
            self.assertIn(token, trace)
        # 隐私约束：不得持有正文/Key/URL 字段。
        for forbidden in ("messageText", "apiKey", "http://", "https://"):
            self.assertNotIn(forbidden, trace)
        self.assertTrue((ROOT / "app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm422LatencyTraceTest.kt").is_file())
        audit = read("docs/rm422/LATENCY_ANALYSIS.md")
        for token in ("未测量", "已证实", "服务端", "上下文", "重新解析", "主线程", "真实模型 API"):
            self.assertIn(token, audit)

    def test_natural_question_fixed_output_acceptance(self):
        corpus = json.loads(read("scripts/rm422_natural_questions.json"))
        questions = corpus["questions"]
        self.assertEqual(12, len(questions))
        expected = [
            "教我节点电压法", "从零开始教我一阶微分方程", "解释正态分布", "帮我理解供给与需求",
            "比较几种常见排序算法", "解释光合作用", "帮我制定一个月的学习计划", "什么是复利？",
            "帮我分析这组数据", "帮我写一封请假邮件", "解释电容的作用", "你好",
        ]
        self.assertEqual(expected, [q["question"] for q in questions])
        for q in questions:
            self.assertIn("fixedModelOutput", q)
            self.assertIn("expectedPresentation", q)
            self.assertIn("protocolUsed", q)
            for block in re.findall(r"```rm4-ui\n(.*?)\n```", q["fixedModelOutput"], re.S):
                parsed = json.loads(block)
                self.assertEqual(1, parsed["version"])
                self.assertTrue(parsed.get("blocks"))
        plain = [q for q in questions if not q["protocolUsed"]]
        self.assertEqual(2, len(plain))
        for q in plain:
            self.assertNotIn("rm4-ui", q["fixedModelOutput"])
        test_src = read("app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm422NaturalQuestionAcceptanceTest.kt")
        for token in (
            "class Rm422NaturalQuestionAcceptanceTest",
            "naturalQuestionsRenderThroughProductionPipelineWithoutPromptHints",
            "Rm4NativeRichMedia.prepare", "Rm4MessageContent(", "MediaStore.Images.Media.EXTERNAL_CONTENT_URI",
            "rm422-natural-", "固定输出", "真实模型",
        ):
            self.assertIn(token, test_src)
        # Compose 测试规则每个测试只允许一次 setContent。
        self.assertEqual(1, test_src.count("compose.setContent {"))
        workflow = read(".github/workflows/daily-build.yml")
        self.assertIn("me.rerere.rikkahub.ui.components.rm4.Rm422NaturalQuestionAcceptanceTest", workflow)
        docs = read("docs/rm422/NATURAL_QUESTIONS.md")
        for token in ("固定输出", "真实模型", "未完成", "阻塞"):
            self.assertIn(token, docs)
        # 生产代码不得硬编码任何自然提问样例题面/专用分支。
        renderer = read("app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt")
        for forbidden in ("节点电压法", "复利", "光合作用", "排序算法"):
            self.assertNotIn(forbidden, renderer)

    def test_candidate_workflow_covers_branch_without_weakening_guards(self):
        candidate = read(".github/workflows/rm4-release-candidate.yml")
        self.assertIn("feat/rm-4.2.2-intelligent-reading", candidate)
        self.assertIn("not published", candidate)
        self.assertNotIn("gh release", candidate)
        release = read(".github/workflows/release.yml")
        self.assertIn("EXPECTED_CERT_SHA256", release)
        self.assertIn("size\" -le 25000000", release)
        self.assertIn("version-code \"$apk\"", release.replace('$("$APKANALYZER" manifest ', ''))
        # 4.2.2 不自动合并/发布：工作流不新增 push 自动发布触发。
        for workflow in ("daily-build.yml", "rm4-release-candidate.yml"):
            text = read(f".github/workflows/{workflow}")
            self.assertNotIn("push:\n    tags:", text)


if __name__ == "__main__":
    unittest.main()
