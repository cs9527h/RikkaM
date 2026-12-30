"""RikkaM 原生智能富媒体架构的源码级契约守卫。

行为级测试见：
- app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4NativeRichMediaTest.kt
- app/src/test/java/me/rerere/rikkahub/data/ai/Rm4NativePromptInjectionTest.kt
- app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4NativeRichMediaAcceptanceTest.kt
"""
from __future__ import annotations

import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
NATIVE = APP / "data/ai/rm4/Rm4NativeRichMedia.kt"
PROTOCOL = APP / "data/ai/rm4/Rm4RichProtocol.kt"
PROMPT = APP / "data/ai/rm4/Rm4RichUiPrompt.kt"
RENDERER = APP / "ui/components/rm4/Rm4RichRenderer.kt"
CHAT_MESSAGE = APP / "ui/components/message/ChatMessage.kt"
CHAT_REQUEST = APP / "data/ai/ChatRequestFactory.kt"
SETTINGS = APP / "data/datastore/Settings.kt"
DISPLAY_FORMAT = APP / "data/ai/rm4/Rm4DisplayFormat.kt"


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


class NativeRichMediaContractTest(unittest.TestCase):
    def test_renderer_uses_independent_local_pipeline_not_protocol_only(self):
        renderer = read(RENDERER)
        # 4.2.2 起渲染入口经流式增量缓存复用已稳定前缀，缓存内部仍委托本地 Rm4NativeRichMedia.prepare。
        if "Rm4IncrementalParseCache.prepare(content, streaming = streaming)" in renderer:
            cache = read(APP / "data/ai/rm4/Rm4IncrementalParseCache.kt")
            self.assertIn("Rm4NativeRichMedia.prepare(", cache)
        else:
            self.assertIn("Rm4NativeRichMedia.prepare(content, streaming = streaming)", renderer)
        self.assertNotIn("Rm4RichProtocol.parse(content)", renderer)
        self.assertIn("Rm4NativeRichMedia.safeFallbackMarkdown(segment.raw)", renderer)

    def test_native_pipeline_reuses_local_engine_and_protocol_validation(self):
        native = read(NATIVE)
        self.assertIn("Rm4RichProtocol.validate(normalized)", native)
        self.assertIn("Rm4Expression.evaluateDetailed", native)
        self.assertIn("deriveScienceOutputs", native)
        self.assertIn("parseFlowchart", native)
        self.assertIn("parseMindmap", native)
        self.assertIn("splitTableRow", native)
        self.assertIn("shouldRenderAsSingleDocument", native)
        self.assertIn("normalizeLatexExpression", native)
        self.assertIn("rm4-calc", native)
        self.assertIn("data_card", native)

    def test_protocol_supports_data_card_and_expression_only_calc_with_shared_validation(self):
        protocol = read(PROTOCOL)
        self.assertIn("fun validate(document: Rm4RichDocument): String?", protocol)
        self.assertIn('"data_card"', protocol)
        self.assertIn('if (block.outputs.isEmpty() && (block.expression.isBlank()', protocol)
        self.assertIn('"math" -> {', protocol)

    def test_prompt_native_default_without_tool_dependency_and_science_compute_optional(self):
        prompt = read(PROMPT)
        self.assertIn("RikkaM 原生富媒体", prompt)
        self.assertIn("不依赖模型供应商、Function Calling 或工具调用", prompt)
        self.assertIn("没有工具的普通文本模型也使用同一协议", prompt)
        self.assertIn("science_compute` 只是可选的高级计算工具", prompt)
        self.assertIn("data_card", prompt)
        self.assertIn("即使省略 outputs", prompt)
        self.assertNotIn("`$...$`", prompt)
        self.assertNotIn("$$...$$", prompt)

    def test_prompt_injection_gated_by_declarative_compat_and_master_switch(self):
        request = read(CHAT_REQUEST)
        self.assertIn("enableRichUi: Boolean = true", request)
        self.assertIn("richMediaDeclarativeCompat: Boolean = false", request)
        self.assertIn(
            "if (enableRichUi && richMediaDeclarativeCompat && ModelType.CHAT == model.type &&\n"
            "        ModelAbility.TOOL !in model.abilities",
            request,
        )
        settings = read(SETTINGS)
        self.assertIn("val enableRichUi: Boolean = true", settings)
        self.assertIn("val richMediaDeclarativeCompat: Boolean = false", settings)

    def test_chat_bubble_keeps_native_documents_together(self):
        message = read(CHAT_MESSAGE)
        self.assertIn("Rm4NativeRichMedia.shouldRenderAsSingleDocument(content)", message)
        self.assertNotIn('content.contains("```rm4-ui") || content.contains("~~~rm4-ui")', message)

    def test_table_cells_and_data_card_use_markdown_and_display_format_shared(self):
        renderer = read(RENDERER)
        self.assertIn("private fun RichTableCell(text: String, modifier: Modifier, header: Boolean)", renderer)
        self.assertIn("RichMarkdown(content = text.replace(RICH_TABLE_BR, \"  \\n\"), modifier = modifier)", renderer)
        self.assertIn('"data_card" -> RichDataCard(block)', renderer)
        self.assertIn("Rm4DisplayFormat.parameterLabel(spec.name)", renderer)
        self.assertIn("Rm4DisplayFormat.number(value)", renderer)
        result_layout = read(ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ResultLayout.kt")
        self.assertIn("Rm4DisplayFormat.outputNumber(it, output.digits)", result_layout)
        self.assertIn("Rm4ResultLayout.plan(", renderer)
        self.assertTrue(DISPLAY_FORMAT.is_file())

    def test_native_pipeline_is_offline_and_does_not_create_extra_model_requests(self):
        native = read(NATIVE)
        for banned in ("okhttp", "HttpURL", "ChatRequest", "AiService", "generateText", "Provider"):
            self.assertNotIn(banned, native)
        renderer = read(RENDERER)
        if "Rm4IncrementalParseCache.prepare(content, streaming = streaming)" in renderer:
            cache = read(APP / "data/ai/rm4/Rm4IncrementalParseCache.kt")
            self.assertIn("Rm4NativeRichMedia.prepare(", cache)
            for banned in ("okhttp", "HttpURL", "ChatRequest", "AiService", "generateText", "Provider"):
                self.assertNotIn(banned, cache)
        else:
            self.assertIn("Rm4NativeRichMedia.prepare(content, streaming = streaming)", renderer)
        self.assertIn("Rm4ScienceOperations.executeEvaluateReal", renderer)
        message = read(CHAT_MESSAGE)
        self.assertIn("streaming = streamingText", message)
        request = read(CHAT_REQUEST)
        self.assertEqual(1, request.count("val system = buildSystemPrompt("))

    def test_renderer_supports_standalone_document_normalization(self):
        renderer = read(RENDERER)
        self.assertIn("val normalized = remember(document) { Rm4NativeRichMedia.normalize(document) }", renderer)


if __name__ == "__main__":
    unittest.main()
