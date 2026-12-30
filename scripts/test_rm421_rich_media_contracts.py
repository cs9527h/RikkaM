#!/usr/bin/env python3
"""RikkaM 4.2.1 原生富媒体精修源码级契约守卫（不替代真实 Compose 渲染/CI 验收）。"""
from __future__ import annotations

import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


class Rm421RichMediaContracts(unittest.TestCase):
    def test_released_version_and_contracts(self):
        gradle = read("app/build.gradle.kts")
        self.assertRegex(gradle, r"versionCode\s*=\s*127\b")
        self.assertRegex(gradle, r'versionName\s*=\s*"4\.4\.4"')
        self.assertIn("VERSION: '4.4.4'", read(".github/workflows/release.yml"))
        updates = json.loads(read("app/src/main/assets/updates.json"))
        latest = updates["releases"][0]
        self.assertEqual("4.4.4", latest["version"])
        self.assertEqual("v4.4.4", latest["tag"])
        self.assertFalse(latest["prerelease"])
        note = read("docs/releases/4.2.1.md")
        self.assertIn("已正式发布", note)
        self.assertNotIn("开发候选，未发布", note)
        baseline = json.loads(read("docs/perf/baseline.json"))
        self.assertEqual("4.4.4", baseline["version"])
        self.assertFalse(baseline["measured"])

    def test_result_layout_and_precision_protection_are_wired(self):
        layout = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ResultLayout.kt")
        self.assertIn("object Rm4ResultLayout", layout)
        self.assertIn("fun plan(", layout)
        self.assertIn("fun columnsFor(", layout)
        self.assertIn("outputNumber(it, output.digits)", layout)
        fmt = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormat.kt")
        self.assertIn("MIN_OUTPUT_SIGNIFICANT_DIGITS = 6", fmt)
        self.assertIn("fun outputNumber(", fmt)
        self.assertIn("fun outputQuantity(", fmt)
        protocol = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol.kt")
        self.assertIn("val primary: Boolean = false", protocol)
        renderer = read("app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt")
        for token in ("Rm4ResultLayout.plan(", "rm42-result-primary", "rm42-result-grid", "rm42-result-cell"):
            self.assertIn(token, renderer)
        # 通用逻辑不得硬编码学科/样例。
        for forbidden in ("欧姆", "Ohm", "Buck", "buck"):
            self.assertNotIn(forbidden, layout)
            self.assertNotIn(forbidden, fmt.split("fun outputNumber")[1][:1500])

    def test_shared_chart_style_gestures_and_viewport_are_wired(self):
        visuals = read("app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm42RichVisuals.kt")
        for token in ("data class Rm4ChartStyle", "rememberRm4ChartStyle", "Rm4FullscreenChartDialog", "rm42ChartPointerInput", "calculateZoom", "calculatePan"):
            self.assertIn(token, visuals)
        viewport = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartViewport.kt")
        self.assertIn("MAX_ZOOM = 4f", viewport)
        self.assertIn("fun transformByGesture(", viewport)
        self.assertIn("fun xRange(", viewport)
        renderer = read("app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt")
        self.assertGreaterEqual(renderer.count("rememberRm4ChartStyle()"), 4)
        self.assertGreaterEqual(renderer.count("Rm4ChartViewport.transformByGesture("), 4)
        self.assertIn("rm4-chart-fullscreen-button", renderer)
        self.assertIn("rm4-table-fullscreen-button", renderer)
        self.assertIn("rm4-function-plot-fullscreen", renderer)
        self.assertIn("drawRm4ChartCanvas(", renderer)

    def test_controls_formula_stages_and_prompt_refinements(self):
        renderer = read("app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt")
        self.assertIn("Rm42ChoiceChip", renderer)
        self.assertIn("SliderState(", renderer)
        self.assertIn("Rm42Design.controlMinTouchTarget", renderer)
        # 4.2.1 滑块在禁用态 Material3 视觉原语下仍必须保持 20dp 主色圆点可见。
        self.assertIn("disabledThumbColor = Rm42Design.sliderThumbBorderColor", renderer)
        self.assertIn("thumbSize = DpSize(Rm42Design.sliderThumbSize, Rm42Design.sliderThumbSize)", renderer)
        self.assertIn("parseParameterInput", renderer)
        self.assertIn("上一阶段", renderer)
        self.assertIn("下一阶段", renderer)
        math = read("app/src/main/java/me/rerere/rikkahub/ui/components/richtext/MathBlock.kt")
        self.assertIn("Rm42Design.panelShape", math)
        self.assertIn("Rm42Design.controlMinTouchTarget", math)
        prompt = read("app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt")
        m = re.search(r'fun build\(\): String = """(.*?)"""\.trimIndent\(\)', prompt, re.S)
        self.assertIsNotNone(m)
        body = m.group(1).strip()
        self.assertLessEqual(len(body), 5000)
        self.assertIn('"primary"', body)
        self.assertIn("primary:true", body)

    def test_ten_scene_screenshots_are_registered(self):
        test_src = read("app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4SurfaceAcceptanceTest.kt")
        for shot in [
            "rm421-01-result-controls-light.png",
            "rm421-02-controls-font200.png",
            "rm421-03-chart-dark.png",
            "rm421-04-function-plot-tablet.png",
            "rm421-05-science-plot-narrow.png",
            "rm421-06-table-font200.png",
            "rm421-07-formula.png",
            "rm421-08-schematic-en.png",
            "rm421-09-stages-landscape.png",
            "rm421-10-reading-surface.png",
        ]:
            self.assertIn(shot, test_src)
        self.assertIn("richMedia421ScenariosRenderAndCaptureTenEvidenceScreenshots", test_src)
        self.assertIn("MediaStore.Images.Media.EXTERNAL_CONTENT_URI", test_src)

    def test_release_guard_keeps_real_gates(self):
        workflow = read(".github/workflows/release.yml")
        self.assertIn("version-code \"$apk\"", workflow.replace('$("$APKANALYZER" manifest ', ''))
        self.assertIn("EXPECTED_CERT_SHA256", workflow)
        self.assertIn("size\" -le 25000000", workflow)


if __name__ == "__main__":
    unittest.main()
