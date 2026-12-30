#!/usr/bin/env python3
"""RikkaM 4.4.1 稳定性治理契约守卫（静态；真实运行证据见 docs/rm441/TEST_EVIDENCE.md）。"""
from __future__ import annotations
import json, re, sqlite3, subprocess, sys, tempfile, unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def read(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8")


class Rm441Contracts(unittest.TestCase):
    def test_about_download_percent_is_escaped_in_all_locales(self):
        for loc in ("values", "values-zh", "values-zh-rTW", "values-ja", "values-ko-rKR", "values-th", "values-de", "values-ru", "values-ar"):
            text = read(f"app/src/main/res/{loc}/strings.xml")
            self.assertRegex(text, r'name="about_page_downloading_percent">[^<]*%%</string>', loc)
            self.assertRegex(text, r'name="about_page_download_progress">[^<]*%%</string>', loc)

    def test_about_idle_versioncode_formats_string_buildconfig_version_code(self):
        gradle = read("app/build.gradle.kts")
        self.assertIn('buildConfigField("String", "VERSION_CODE"', gradle)
        page = read("app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingAboutPage.kt")
        self.assertIn("R.string.about_page_idle_versioncode, BuildConfig.VERSION_CODE", page)
        for loc in ("values", "values-zh", "values-zh-rTW", "values-ja", "values-ko-rKR", "values-th", "values-de", "values-ru", "values-ar"):
            text = read(f"app/src/main/res/{loc}/strings.xml")
            self.assertRegex(text, r'name="about_page_idle_versioncode">versionCode %1\$s ', loc)
            self.assertNotRegex(text, r'name="about_page_idle_versioncode">[^<]*%1\$d', loc)

    def test_skill_creator_restricts_writes_to_local_workspace(self):
        text = read("app/src/main/assets/builtin_skills/skill-creator/SKILL.md")
        self.assertIn("mounted only in the local workspace", text)
        self.assertIn("do not write the skill to a remote one", text)
        self.assertIn("## Without a local workspace", text)

    def test_chat_top_bar_has_no_opaque_gradient_layer(self):
        page = read("app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatPage.kt")
        self.assertNotIn("topBarColors(containerColor = Color.Transparent),\n        modifier = Modifier.background(", page)
        self.assertNotIn("Brush.verticalGradient(", page)
        self.assertNotIn("0.98f", page)
        self.assertNotIn("Color.Transparent),\n        modifier = Modifier.background", page)
        self.assertIn("TopAppBar(", page)

    def test_emoji_burst_stops_idle_frame_loop(self):
        text = read("ui/src/main/java/me/rerere/ui/easteregg/EmojiBurst.kt")
        self.assertIn("val burstActive = pendingBursts.isNotEmpty() || particles.isNotEmpty()", text)
        self.assertIn("LaunchedEffect(burstActive)", text)
        self.assertIn("if (!burstActive) return@LaunchedEffect", text)
        self.assertNotIn("while (true)", text)

    def test_webview_preview_failed_uses_resource(self):
        page = read("app/src/main/java/me/rerere/rikkahub/ui/pages/webview/WebViewPage.kt")
        self.assertNotIn('"Preview cache unavailable"', page)
        self.assertIn("R.string.webview_preview_failed", page)

    def test_pss_thresholds_unchanged_and_median_five(self):
        text = read("app/src/androidTest/java/me/rerere/rikkahub/ui/pages/chat/PerfMemoryEvidence.kt")
        self.assertIn("const val MAX_ROUND_DELTA_KB = 2L * 1024", text)
        self.assertIn("const val MAX_TOTAL_DELTA_KB = 20L * 1024", text)
        self.assertIn("repeat(5)", text)
        self.assertIn("reads.size / 2", text)

    def test_release_note_is_published_and_updates_top_is_441(self):
        note = read("docs/releases/4.4.1.md")
        self.assertIn("正式发布", note)
        self.assertNotIn("状态：候选（未发布）", note)
        updates = json.loads(read("app/src/main/assets/updates.json"))
        top = updates["releases"][0]
        self.assertEqual("4.4.1", top["version"])
        self.assertEqual("v4.4.1", top["tag"])
        self.assertFalse(top["prerelease"])
        self.assertEqual("4.4.0", updates["releases"][1]["version"])

    def test_release_workflow_requires_strict_version_and_candidate_workflow_does_not_publish(self):
        release = read(".github/workflows/release.yml")
        self.assertIn("check_version_consistency.py --release", release)
        candidate = read(".github/workflows/rm4-release-candidate.yml")
        self.assertIn("verify-440:", candidate)
        self.assertNotIn("gh release create", candidate)
        self.assertNotIn("gh release upload", candidate)

    def test_audit_json_and_page_matrix_are_machine_readable(self):
        audit = json.loads(read("docs/rm441/UPSTREAM_DIFF_AUDIT.json"))
        self.assertGreaterEqual(len(audit["files"]), 2000)
        self.assertIn("summary_by_classification", audit)
        matrix = json.loads(read("docs/rm441/page-matrix.json"))
        self.assertGreaterEqual(matrix["total_screens"], 70)
        self.assertIn("SettingAbout", matrix["automated_surface_render"])

    def test_verify_upgrade_db_accepts_room_extensionless_database_and_requires_probe_before(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for side, with_probe in (("before", True), ("after", True)):
                d = root / side
                d.mkdir()
                conn = sqlite3.connect(d / "rikka_hub")
                conn.execute("CREATE TABLE message_node (id INTEGER PRIMARY KEY, text TEXT)")
                conn.execute("INSERT INTO message_node VALUES (1, ?)", ("rm441probe123",))
                conn.execute("CREATE VIRTUAL TABLE message_fts USING fts5(text, content='')")
                conn.execute("PRAGMA user_version=47")
                conn.commit()
                conn.close()
            out = root / "result.json"
            rc = subprocess.run(
                [sys.executable, "scripts/rm441/verify_upgrade_db.py", str(root / "before"), str(root / "after"), "rm441probe123", str(out)],
                capture_output=True, text=True,
            )
            self.assertEqual(0, rc.returncode, rc.stdout + rc.stderr)
            data = json.loads(out.read_text())
            self.assertEqual("passed", data["status"])
            self.assertTrue(data["before_probe_found"])
            self.assertTrue(data["probe_found"])
            self.assertIn("rikka_hub", data["before"])
            self.assertEqual(47, data["before"]["rikka_hub"]["user_version"])

    def test_verify_scripts_write_evidence_without_publishing(self):
        script = read("scripts/rm441/verify-440-441.sh")
        self.assertIn("adb install -r \"$candidate\"", script)
        self.assertIn("versionCode=126", script)
        self.assertIn("rikkahub://update/4.4.1", script)
        self.assertNotIn("gh release", script)


if __name__ == "__main__":
    unittest.main()
