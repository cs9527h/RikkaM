"""RM4 历史修复的源码级回归守卫（覆盖无法在 JVM 直接渲染的 Compose / 编译修复）。

这些断言对应 4.0.0 收尾阶段真实修过、但没有同提交测试文件的缺陷：
一旦把关键构造改回去，静态门禁会先红，随后再由对应的 JVM / 仪器化测试验证行为。
"""
from __future__ import annotations

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RENDERER = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt"
OCR_DIALOG = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/Rm4OcrPackDialog.kt"
PROTOCOL = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol.kt"
PROMPT = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt"
TRANSFORMER = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/transformers/Rm4ImagePrepareTransformer.kt"
EXPORT = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ScienceExport.kt"
IMAGE_TOOL = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/ImageGenerationTool.kt"
PREFERENCES = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingPreferencesUIPage.kt"
SEMANTIC_LAYOUT = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4SemanticLayout.kt"
CHAT_MESSAGE = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/message/ChatMessage.kt"
PLOT_MATH = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4PlotMath.kt"
AUTOMATION_VM = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/automation/AutomationCenterVM.kt"
NATIVE_RICH_MEDIA = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4NativeRichMedia.kt"
PLOT_SERIES = ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4PlotSeries.kt"


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


class Rm4ReleaseRegressionsTest(unittest.TestCase):
    def test_animation_loop_uses_low_power_delay_not_frame_clock(self):
        text = read(RENDERER)
        self.assertNotIn("withFrameNanos", text)
        start = text.index("private fun RichSciencePlot")
        end = text.index("private fun ", start + 20) if "private fun " in text[start + 20:] else len(text)
        section = text[start:end]
        self.assertIn("kotlinx.coroutines.delay(50)", section)
        self.assertIn("System.nanoTime()", section)

    def test_histogram_x_range_keeps_parenthesized_precedence(self):
        text = read(RENDERER)
        self.assertIn("xRange = lo to (hi.takeIf { it > lo } ?: (lo + 1.0))", text)
        self.assertNotIn("xRange = lo to hi.takeIf { it > lo } ?: (lo + 1.0)", text)

    def test_ocr_pack_dialog_uses_configuration_aware_local_resources(self):
        text = read(OCR_DIALOG)
        self.assertIn("import androidx.compose.ui.platform.LocalResources", text)
        self.assertIn("val resources = LocalResources.current", text)
        self.assertNotRegex(text, r"\bcontext\.getString\s*\(")
        self.assertGreaterEqual(text.count("resources.getString("), 5)

    def test_rich_segment_serial_names_and_prompt_text_stay_stable(self):
        protocol = read(PROTOCOL)
        self.assertIn('@SerialName("markdown")', protocol)
        self.assertIn('@SerialName("component")', protocol)
        self.assertIn('@SerialName("invalid")', protocol)
        prompt = read(PROMPT)
        self.assertNotIn("`$...$`", prompt)
        self.assertNotIn("$$...$$", prompt)
        self.assertIn("行内公式或独立公式块", prompt)

    def test_image_prepare_transformer_package_context_and_redacted_logs(self):
        text = read(TRANSFORMER)
        self.assertIn("package me.rerere.rikkahub.data.ai.transformers", text)
        self.assertNotIn("package me.rerere.rikkahub.data.ai.rm4", text)
        self.assertIn("cropToCache(context.context.cacheDir", text)
        self.assertIn("resizeToCache(context.context.cacheDir", text)
        self.assertNotIn("cropToCache(ctx.", text)
        self.assertNotIn("resizeToCache(ctx.", text)
        self.assertEqual(text.count("formatExceptionForLog("), 2)
        self.assertNotIn("prepareImage failed, keep original: ${error.message}", text)
        self.assertNotIn("decodeRegion failed: ${error.message}", text)

    def test_rich_media_surfaces_use_tiny_shape_token(self):
        text = read(RENDERER)
        for name in ("private fun RichSvg", "private fun RichCircuit"):
            start = text.index(name)
            tail = text[start + len(name):]
            next_fun = tail.find("\nprivate fun ")
            section = tail[:next_fun] if next_fun >= 0 else tail
            self.assertIn("RmTheme.shapes.tiny.dp", section, name)
            self.assertNotIn("RmTheme.shapes.small.dp", section, name)

    def test_chart_coordinate_fallbacks_avoid_nan_or_zero_span(self):
        # 4.1.1 将通用图表纵轴范围收敛到 Rm4ChartSemantics.axisRange -> Rm4PlotMath.autoAxisRange，
        # 横轴仍保留零跨度兜底；右轴像素映射保留 span 兜底。行为级零跨度断言见
        # Rm4ChartSemanticsTest.constantSeriesProducesNonZeroFiniteRange。
        text = read(RENDERER)
        semantics = read(ROOT / "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemantics.kt")
        self.assertIn("val xSpan = if (xMax - xMin == 0.0) 1.0 else xMax - xMin", text)
        self.assertIn("val xMin: Double = xs.minOrNull() ?: 0.0", text)
        self.assertIn("val xMax: Double = xs.maxOrNull() ?: 1.0", text)
        self.assertIn("Rm4ChartSemantics.axisRange(block, Rm4ChartAxisSide.LEFT, kind)", text)
        self.assertIn("Rm4PlotMath.autoAxisRange(", semantics)
        self.assertIn("fallbackMin = 0.0", semantics)
        self.assertIn("fallbackMax = 1.0", semantics)
        self.assertIn("(displayRight.second - displayRight.first).takeIf { it > 1e-12 } ?: 1.0", text)

    def test_science_export_keeps_json_put_extension_import(self):
        self.assertIn("import kotlinx.serialization.json.put", read(EXPORT))

    def test_image_tool_schema_dsl_parameters_are_not_wrapped_in_lambda_type(self):
        text = read(IMAGE_TOOL)
        self.assertIn("val parameters = {\n        InputSchema.Obj(", text)
        self.assertNotIn("val parameters: () -> JsonObject = {", text)

    def test_setting_preferences_mode_hint_uses_form_item_slot(self):
        text = read(PREFERENCES)
        self.assertIn("formItem(\n                            headlineContent = {", text)
        self.assertIn("R.string.setting_chat_layout_compact_desc", text)
        self.assertNotIn("简洁模式：助手消息不显示气泡", text)
        self.assertNotIn("舒适模式：助手消息不显示气泡", text)

    def test_4_0_2_semantic_layout_and_chart_contracts_stay_compile_safe(self):
        layout = read(SEMANTIC_LAYOUT)
        self.assertIn("val shared: Boolean get() = blocks.size > 1 && controls.isNotEmpty()\n}", layout)
        message = read(CHAT_MESSAGE)
        self.assertIn("displayMode = settings.displaySetting.richMediaDisplayMode", message)
        self.assertNotIn("displayMode = settings.richMediaDisplayMode", message)
        text = read(RENDERER)
        self.assertIn("import me.rerere.rikkahub.data.ai.rm4.Rm4MarkdownTechnicalSplit", text)
        self.assertIn("stateSaver = listSaver<Map<String, Double>, String>(", text)
        self.assertIn("flat.chunked(2).filter { it.size == 2 }", text)
        self.assertIn("val nearest = value.toInt()", text)
        self.assertIn("kotlin.math.abs(value - nearest) < 1e-6 && nearest in block.labels.indices", text)

    def test_4_0_1_slider_label_and_formula_metadata_wrap_for_large_fonts(self):
        text = read(RENDERER)
        # 4.2 removes the fixed-width / ellipsis approach instead of merely widening it.
        slider = text[text.index("private fun Rm42ParameterSlider"):text.index("private fun formatRm4Number")]
        self.assertIn("Column(", slider)
        self.assertGreaterEqual(slider.count("Modifier.fillMaxWidth()"), 3)
        self.assertIn('append("$formattedValue$unit")', slider)
        self.assertIn('contentDescription = "$label：$formattedValue$unit"', slider)
        self.assertNotIn("TextOverflow.Ellipsis", slider)
        self.assertNotIn("maxLines = 1", slider)
        self.assertNotIn("Modifier.width(", slider)
        science = text[text.index("private fun RichScienceControl"):text.index("private data class Rm4PlotData")]
        compact = text[text.index("private fun CompactParameterRow"):text.index("private fun Rm42ParameterSlider")]
        self.assertIn("Rm42ParameterSlider(", science)
        self.assertIn("Rm42ParameterSlider(", compact)
        start = text.index("private fun RichMathBlock")
        tail = text[start:]
        next_fun = tail.find("\nprivate fun ", len("private fun RichMathBlock"))
        section = tail[:next_fun] if next_fun >= 0 else tail
        self.assertIn("FlowRow(", section)
        self.assertIn("verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value / 2)", section)

    def test_4_2_formula_reader_hides_raw_source_and_keeps_width(self):
        math = read(ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MathBlock.kt")
        self.assertIn("var showSource by rememberSaveable(latex) { mutableStateOf(false) }", math)
        self.assertIn("showSource = false; expanded = true", math)
        self.assertIn("if (showSource) {", math)
        self.assertIn('Modifier.testTag("rm42-formula-source")', math)
        self.assertIn("FlowRow(", math)
        self.assertNotIn("fontSize = MaterialTheme.typography.titleLarge.fontSize", math)
        self.assertNotIn(".horizontalScroll(", math)

    def test_4_0_1_plot_renderer_imports_theme_tokens_and_drops_unused_helper(self):
        text = read(RENDERER)
        self.assertIn("import androidx.compose.foundation.layout.fillMaxSize", text)
        self.assertIn("import me.rerere.rikkahub.data.ai.rm4.Rm4PlotViewport", text)
        self.assertIn("val flowColor = scheme.", text)
        self.assertNotIn("val flowColor = Color(0xFF20A464)", text)
        self.assertNotIn("internal fun squaredDistance", read(PLOT_MATH))

    def test_4_1_0_automation_vm_does_not_retain_context_field(self):
        text = read(AUTOMATION_VM)
        self.assertNotIn("private val context: Context", text)
        self.assertIn("context: Context,", text)
        self.assertIn("private val appContext: Context = context.applicationContext ?: context", text)

    def test_4_1_0_flow_regexes_escape_icu_closing_delimiters(self):
        text = read(NATIVE_RICH_MEDIA)
        self.assertIn(r'Regex("^[A-Za-z0-9_\\-]*\\[(.+?)\\]$")', text)
        self.assertIn(r'Regex("^[A-Za-z0-9_\\-]*\\{(.+?)\\}$")', text)
        self.assertNotIn(r'Regex("^[A-Za-z0-9_\\-]*\\[(.+?)]$")', text)
        self.assertNotIn(r'Regex("^[A-Za-z0-9_\\-]*\\{(.+?)}$")', text)

    def test_4_2_0_plot_series_pure_helpers_expose_segment_sort_tick_logic(self):
        series = read(PLOT_SERIES)
        for symbol in ("splitFiniteSegments", "sortByXStable", "alignIndexed", "cleanAxisTicks"):
            self.assertIn(symbol, series)

    def test_4_2_0_renderer_wires_shared_segments_clean_ticks_and_ordered_points(self):
        text = read(RENDERER)
        self.assertIn("import me.rerere.rikkahub.data.ai.rm4.Rm4PlotSeries", text)
        self.assertIn("import me.rerere.rikkahub.data.ai.rm4.Rm4AlignedPoint", text)
        # 分段折线（NaN/缺失点不跨点连线）至少覆盖：科学曲线、矩阵变换填充、分布填充、通用折线、波形
        self.assertGreaterEqual(text.count("Rm4PlotSeries.splitFiniteSegments"), 4)
        self.assertIn("Rm4PlotSeries.cleanAxisTicks", text)
        self.assertIn("Rm4PlotSeries.alignIndexed", text)

    def test_4_2_0_legend_toggle_is_available_on_science_and_common_charts(self):
        text = read(RENDERER)
        self.assertIn("var showLegend by rememberSaveable(block)", text)
        self.assertIn('rm4UiText("隐藏图例", "Hide legend")', text)
        self.assertIn('rm4UiText("显示图例", "Show legend")', text)

    def test_4_2_0_stages_chips_are_compact_horizontally_scrollable(self):
        text = read(RENDERER)
        start = text.index("private fun RichStages")
        end = text.index("\nprivate fun ", start + 20)
        stages = text[start:end]
        self.assertIn("horizontalScroll(rememberScrollState())", stages)
        self.assertIn("maxLines = 1", stages)
        self.assertIn("RichMarkdown(stage.text)", stages)
        self.assertIn("MathBlock(latex = stage.expression", stages)

    def test_4_2_0_science_plot_fullscreen_dialog_present(self):
        text = read(RENDERER)
        self.assertIn("import androidx.compose.ui.window.Dialog", text)
        self.assertIn("import androidx.compose.ui.window.DialogProperties", text)
        self.assertIn("fullscreen = true", text)
        self.assertIn("DialogProperties(usePlatformDefaultWidth = false)", text)

    def test_4_2_formula_reader_zoom_steps_and_table_column_widths(self):
        math = read(ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MathBlock.kt")
        # 全屏查看器保留源码默认折叠契约，并提供档位缩放入口。
        self.assertIn("var showSource by rememberSaveable(latex) { mutableStateOf(false) }", math)
        self.assertIn("FormulaZoomSteps = listOf(1f, 1.25f, 1.5f, 1.75f, 2f)", math)
        self.assertIn("HugeIcons.ZoomIn", math)
        self.assertIn("HugeIcons.ZoomOut", math)
        self.assertIn("textSize * zoom", math)
        # 横向滚动仍只由 LatexBlock 持有，外层不叠加横向滚动。
        self.assertNotIn(".horizontalScroll(", math)

        material = read(ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MaterialMarkdown.kt")
        # 旧的固定 80/200dp 列宽被按内容估算的 RichTable 取代。
        self.assertNotIn("List(columnCount) { 80.dp }", material)
        self.assertNotIn("List(columnCount) { 200.dp }", material)
        self.assertIn("RichTable(", material)

        rich_table = read(ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/richtext/RichTable.kt")
        self.assertIn("val minWidth = 72.dp", rich_table)
        self.assertIn("columnMinWidths", rich_table)
        self.assertIn("columnMaxWidths", rich_table)
        self.assertIn("MarkdownInlineContent", rich_table)

        markdown = read(ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/richtext/Markdown.kt")
        # 表格轻量全屏入口与共用渲染接入；卡片不再套厚边框/容器背景。
        self.assertIn("HugeIcons.Fullscreen", markdown)
        self.assertIn("tableFullscreen", markdown)
        self.assertIn("RichTable(", markdown)
        self.assertNotIn("surfaceContainerHighest", markdown)
        self.assertNotIn(".border(BorderStroke", markdown)


if __name__ == "__main__":
    unittest.main()
