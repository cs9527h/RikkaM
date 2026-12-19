#!/usr/bin/env python3
"""安装包精简守卫：重复脚本不得回流，共享资源必须存在且被正确接线。"""
from __future__ import annotations

from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
SHARED_MERMAID = ROOT / "web/src/main/resources/static/assets/mermaid-GHXKKRXX-CTeY7BWm.js"
DUPLICATE_MERMAID = ROOT / "app/src/main/assets/html/mermaid.min.js"
INTERCEPTOR = ROOT / "ui/src/main/java/me/rerere/ui/webview/WebViewLocalAssets.kt"
NATIVE_MERMAID = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/richtext/Mermaid.kt"


class PackageSlimmingTest(unittest.TestCase):
    def test_mermaid_is_packaged_once_through_shared_web_chunk(self):
        # static/ 是 web-ui 构建产物（gitignored）；CI 静态门禁阶段可能尚未生成。
        # 生成后必须来自 Web UI 的共享脚本且体积达标，生成前由 Kotlin 单测在做完后校验。
        if SHARED_MERMAID.exists():
            self.assertGreater(SHARED_MERMAID.stat().st_size, 1_000_000)
        self.assertFalse(DUPLICATE_MERMAID.exists(), "重复的 assets/html/mermaid.min.js 不得回流")
        interceptor = INTERCEPTOR.read_text(encoding="utf-8")
        self.assertIn('MERMAID_ASSET_PATH = "html/mermaid.min.js"', interceptor)
        self.assertIn(
            'SHARED_MERMAID_RESOURCE = "static/assets/mermaid-GHXKKRXX-CTeY7BWm.js"',
            interceptor,
        )
        self.assertIn("getResourceAsStream(SHARED_MERMAID_RESOURCE)", interceptor)
        self.assertIn("/html/mermaid.min.js", NATIVE_MERMAID.read_text(encoding="utf-8"))

    def test_large_provider_png_assets_are_quantized(self):
        icons = ROOT / "app/src/main/assets/icons"
        for name, ceiling in (("sta1n.png", 20_000), ("juhenext.png", 12_000)):
            path = icons / name
            self.assertTrue(path.is_file())
            self.assertLessEqual(path.stat().st_size, ceiling, f"{name} 应保持压缩后的图标体积")

    def test_removed_floatingx_dependency_stays_out(self):
        versions = (ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8")
        self.assertNotIn("floatingx", versions)
        for path in ROOT.glob("*/build.gradle.kts"):
            self.assertNotIn("floatingx", path.read_text(encoding="utf-8"), str(path))


if __name__ == "__main__":
    unittest.main()
