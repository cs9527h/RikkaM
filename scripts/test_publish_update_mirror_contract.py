"""镜像发布脚本契约：过渡期双名资产、同内容校验与历史旧名条目保留。"""
import hashlib
import json
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts" / "publish_update_mirror.sh"


class PublishUpdateMirrorContractTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.cwd = pathlib.Path(self.tmp.name)
        (self.cwd / "scripts").mkdir()
        shutil.copy(SCRIPT, self.cwd / "scripts" / "publish_update_mirror.sh")
        (self.cwd / "dist").mkdir()
        (self.cwd / "docs" / "releases").mkdir(parents=True)
        (self.cwd / "docs" / "releases" / "9.9.9.md").write_text("### 新增\n\n- 测试\n", encoding="utf-8")
        (self.cwd / "dist" / "RikkaM-9.9.9.apk").write_bytes(b"canonical apk bytes")
        out = self.cwd / "tools" / "update-mirror" / "out"
        out.mkdir(parents=True)
        # 历史版本只有旧名文件：必须继续保留旧名 URL，而不是被改写成不存在的新名地址
        (out / "Rikkahub-M-0.4.3.apk").write_bytes(b"historical legacy-only apk")

    def run_script(self):
        return subprocess.run(
            ["bash", "scripts/publish_update_mirror.sh", "9.9.9"],
            cwd=self.cwd, capture_output=True, text=True,
        )

    def test_publishes_canonical_and_legacy_names_with_identical_bytes(self):
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
        out = self.cwd / "tools" / "update-mirror" / "out"
        canonical = out / "RikkaM-9.9.9.apk"
        legacy = out / "Rikkahub-M-9.9.9.apk"
        self.assertTrue(canonical.is_file())
        self.assertTrue(legacy.is_file())
        self.assertEqual(canonical.read_bytes(), legacy.read_bytes())
        manifest = json.loads((out / "manifest.json").read_text(encoding="utf-8"))
        by_version = {r["version"]: r for r in manifest["releases"]}
        self.assertEqual(
            "https://8.133.167.195/updates/RikkaM-9.9.9.apk", by_version["9.9.9"]["apkUrl"]
        )
        self.assertEqual(
            "https://8.133.167.195/updates/Rikkahub-M-0.4.3.apk", by_version["0.4.3"]["apkUrl"]
        )
        self.assertEqual(
            "https://github.com/cs9527h/RikkaM/releases/tag/v9.9.9", by_version["9.9.9"]["pageUrl"]
        )
        self.assertEqual(
            hashlib.sha256(b"canonical apk bytes").hexdigest(), by_version["9.9.9"]["sha256"]
        )

    def test_refuses_when_same_version_new_and_legacy_bytes_differ(self):
        out = self.cwd / "tools" / "update-mirror" / "out"
        (out / "Rikkahub-M-9.9.9.apk").write_bytes(b"some other bytes")
        result = self.run_script()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("拒绝覆盖已生成的同版本产物", result.stderr + result.stdout)

    def test_shell_syntax_and_dual_name_checks_are_wired(self):
        text = SCRIPT.read_text(encoding="utf-8")
        self.assertIn('CANONICAL_NAME="RikkaM-${VERSION}.apk"', text)
        self.assertIn('LEGACY_NAME="Rikkahub-M-${VERSION}.apk"', text)
        self.assertIn('ln "$FINAL" "$LEGACY"', text)
        self.assertNotIn("Rikkahub-M-${VERSION}.apk\"; fi", text)
        syntax = subprocess.run(["bash", "-n", str(SCRIPT)], capture_output=True, text=True)
        self.assertEqual(syntax.returncode, 0, syntax.stderr)


if __name__ == "__main__":
    unittest.main()
