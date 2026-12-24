"""官网一致性门禁（scripts/check_site_consistency.py）的回归测试。"""
from __future__ import annotations

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))

import check_site_consistency as gate  # noqa: E402


def make_fixture(tmp: str) -> Path:
    root = Path(tmp)
    shutil.copy(ROOT / "README.md", root / "README.md")
    shutil.copytree(ROOT / "website", root / "website")
    (root / "docs" / "releases").mkdir(parents=True)
    for version in ("4.0.0", "3.6.1", "3.6.0", "3.5.2", "3.5.1", "3.5.0", "3.4.0", "3.3.0", "3.2.0"):
        shutil.copy(ROOT / "docs" / "releases" / f"{version}.md", root / "docs" / "releases" / f"{version}.md")
    (root / ".github" / "workflows").mkdir(parents=True)
    shutil.copy(ROOT / ".github" / "workflows" / "pages.yml", root / ".github" / "workflows" / "pages.yml")
    (root / "scripts" / "ci").mkdir(parents=True)
    shutil.copy(
        ROOT / "scripts" / "ci" / "check_workflow_permissions.py",
        root / "scripts" / "ci" / "check_workflow_permissions.py",
    )
    return root


class SiteGateTest(unittest.TestCase):
    def test_repository_site_passes(self):
        self.assertEqual(gate.check_site(ROOT), [])

    def test_cli_exits_zero_on_repository(self):
        result = subprocess.run(
            [sys.executable, "scripts/check_site_consistency.py"],
            cwd=ROOT, capture_output=True, text=True, check=False,
        )
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("官网一致性检查通过", result.stdout)

    def test_reads_release_fields_from_readme(self):
        release = gate.parse_release_block(ROOT)
        self.assertRegex(release["version"], r"^\d+\.\d+\.\d+$")
        self.assertRegex(release["date"], r"^\d{4}-\d{2}-\d{2}$")
        self.assertEqual(release["apk_name"], f"RikkaM-{release['version']}.apk")
        self.assertTrue(release["apk_url"].startswith("https://github.com/cs9527h/RikkaM/releases/download/"))
        self.assertRegex(release["sha256"], r"^[0-9a-f]{64}$")

    def test_detects_stale_checksum_against_readme(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            readme = (root / "README.md").read_text(encoding="utf-8")
            old_sha = gate.parse_release_block(root)["sha256"]
            (root / "README.md").write_text(readme.replace(old_sha, "0" * 64), encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("sha256" in p for p in problems), problems)

    def test_detects_legacy_brand_and_unreleased_rm4_copy(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            page = root / "website" / "index.html"
            page.write_text(page.read_text(encoding="utf-8") + "\n<!-- Rikkahub-M RM4 已发布 -->\n", encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("旧公开品牌名" in p for p in problems), problems)
            self.assertTrue(any("未发布版本宣传" in p for p in problems), problems)

    def test_allows_current_stable_version_but_rejects_future_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            released = gate.parse_release_block(root)["version"]
            self.assertFalse(gate.unreleased_version_claim(f"RikkaM {released}", released))
            self.assertTrue(gate.unreleased_version_claim("RikkaM 99.0.0", released))
            self.assertTrue(gate.unreleased_version_claim("RM4 preview", released))

    def test_detects_missing_local_asset(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            (root / "website" / "assets" / "screenshots" / "chat.png").unlink()
            problems = gate.check_site(root)
            self.assertTrue(any("chat.png" in p for p in problems), problems)

    def test_detects_missing_release_notes_for_changelog_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            (root / "docs" / "releases" / "3.2.0.md").unlink()
            problems = gate.check_site(root)
            self.assertTrue(any("3.2.0" in p for p in problems), problems)

    def test_detects_missing_viewport_and_language_switch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = make_fixture(tmp)
            page = root / "website" / "en" / "index.html"
            text = page.read_text(encoding="utf-8")
            text = text.replace('<meta name="viewport" content="width=device-width, initial-scale=1">', "")
            text = text.replace("../index.html", "#")
            page.write_text(text, encoding="utf-8")
            problems = gate.check_site(root)
            self.assertTrue(any("viewport" in p for p in problems), problems)
            self.assertTrue(any("语言切换" in p for p in problems), problems)

    def test_workflow_is_registered_in_permission_gate(self):
        source = (ROOT / "scripts" / "ci" / "check_workflow_permissions.py").read_text(encoding="utf-8")
        self.assertIn('"pages.yml": (frozenset({"push", "workflow_dispatch"})', source)

    def test_local_refs_skips_external_links(self):
        html = '<a href="https://example.com">x</a><img src="./a.png"><a href="#top">t</a><a href="mailto:a@b.c">m</a>'
        self.assertEqual(gate.local_refs(html), ["./a.png"])


if __name__ == "__main__":
    unittest.main()