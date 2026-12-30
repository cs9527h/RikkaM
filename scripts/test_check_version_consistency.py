"""`check_version_consistency.py` 的契约测试：用临时目录构造产物树，
证明每一处版本口径分叉都会被门禁拦下，而不是只在真实发版时人肉发现。"""
from __future__ import annotations

import json
import pathlib
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))

import check_version_consistency as checker  # noqa: E402


GRADLE = """
android {{
    defaultConfig {{
        versionCode = {code}
        versionName = "{name}"
    }}
}}
"""

WORKFLOW = "env:\n  VERSION: '{version}'\n"

UPDATES = {
    "format": 1,
    "releases": [
        {
            "version": "{name}",
            "tag": "v{name}",
            "prerelease": False,
            "title": "fixture",
            "body": "### 其他\n\n- fixture",
        },
        {
            "version": "2.2.3",
            "tag": "v2.2.3",
            "prerelease": False,
            "title": "older",
            "body": "### 其他\n\n- older",
        },
    ],
}


def build_tree(root: pathlib.Path, *, name: str = "2.2.4", code: int = 98,
               workflow_version: str | None = None, updates: dict | None = None,
               note: bool = True) -> None:
    (root / "app/src/main/assets").mkdir(parents=True, exist_ok=True)
    (root / ".github/workflows").mkdir(parents=True, exist_ok=True)
    (root / "docs/releases").mkdir(parents=True, exist_ok=True)
    (root / "app/build.gradle.kts").write_text(
        GRADLE.format(name=name, code=code), encoding="utf-8"
    )
    (root / ".github/workflows/release.yml").write_text(
        WORKFLOW.format(version=workflow_version or name), encoding="utf-8"
    )
    payload = updates or UPDATES
    if isinstance(payload, dict):
        payload = json.loads(json.dumps(payload).replace("{name}", name))
    (root / "app/src/main/assets/updates.json").write_text(
        json.dumps(payload, ensure_ascii=False), encoding="utf-8"
    )
    if note:
        (root / "docs/releases" / f"{name}.md").write_text("# fixture\n", encoding="utf-8")


class ConsistencyCheckTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = pathlib.Path(self.tmp.name)

    def test_consistent_tree_passes(self):
        build_tree(self.root)
        self.assertEqual(checker.check(self.root), [])

    def test_workflow_version_mismatch_is_flagged(self):
        build_tree(self.root, workflow_version="2.2.3")
        problems = checker.check(self.root)
        self.assertTrue(any("release.yml VERSION" in p for p in problems), problems)

    def test_updates_top_version_mismatch_is_flagged(self):
        updates = json.loads(json.dumps(UPDATES))
        updates["releases"][0]["version"] = "2.2.5"
        build_tree(self.root, updates=updates)
        problems = checker.check(self.root)
        self.assertTrue(any("updates.json 顶部条目 version" in p for p in problems), problems)

    def test_updates_tag_mismatch_is_flagged(self):
        updates = json.loads(json.dumps(UPDATES))
        updates["releases"][0]["tag"] = "v2.2.3"
        build_tree(self.root, updates=updates)
        problems = checker.check(self.root)
        self.assertTrue(any("tag" in p and "v2.2.4" in p for p in problems), problems)

    def test_prerelease_top_entry_conflicts_with_stable_name(self):
        updates = json.loads(json.dumps(UPDATES))
        updates["releases"][0]["prerelease"] = True
        build_tree(self.root, updates=updates)
        problems = checker.check(self.root)
        self.assertTrue(any("prerelease" in p for p in problems), problems)

    def test_missing_release_note_is_flagged(self):
        build_tree(self.root, note=False)
        problems = checker.check(self.root)
        self.assertTrue(any("docs/releases/2.2.4.md" in p for p in problems), problems)

    def test_older_entry_tag_mismatch_is_flagged(self):
        updates = json.loads(json.dumps(UPDATES))
        updates["releases"][1]["tag"] = "v2.2.2"
        build_tree(self.root, updates=updates)
        problems = checker.check(self.root)
        self.assertTrue(any("2.2.3" in p and "v2.2.2" in p for p in problems), problems)

    def test_marked_candidate_version_may_lead_released_updates_without_release_flag(self):
        # 4.4.1 候选分支：gradle/工作流已是 4.4.1，但应用内 updates.json 顶部仍是已发布 4.4.0。
        updates = json.loads(json.dumps(UPDATES))
        updates["releases"][0]["version"] = "2.2.3"
        updates["releases"][0]["tag"] = "v2.2.3"
        build_tree(self.root, updates=updates)
        (self.root / "docs/releases/2.2.4.md").write_text("状态：候选（未发布）\n", encoding="utf-8")
        self.assertEqual(checker.check(self.root), [])
        self.assertEqual(checker.check(self.root, require_release_match=True)[0][:8], "updates.")

    def test_candidate_marker_does_not_bypass_release_mode(self):
        updates = json.loads(json.dumps(UPDATES))
        updates["releases"][0]["version"] = "2.2.3"
        updates["releases"][0]["tag"] = "v2.2.3"
        build_tree(self.root, updates=updates)
        (self.root / "docs/releases/2.2.4.md").write_text("状态：候选（未发布）\n", encoding="utf-8")
        problems = checker.check(self.root, require_release_match=True)
        self.assertTrue(any("updates.json 顶部条目 version" in p for p in problems), problems)

    def test_release_workflow_uses_strict_release_mode(self):
        self.assertIn("check_version_consistency.py --release", (ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8"))

    def test_bad_version_code_is_flagged(self):
        build_tree(self.root, code=0)
        problems = checker.check(self.root)
        self.assertTrue(any("versionCode" in p for p in problems), problems)


if __name__ == "__main__":
    unittest.main()
