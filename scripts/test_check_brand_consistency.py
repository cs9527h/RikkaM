"""品牌一致性门禁自测：公开旧名必拦、历史/兼容白名单放行、内部标识盲改必拦。"""
import pathlib
import shutil
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts"))
import check_brand_consistency as gate  # noqa: E402


class BrandConsistencyGateTest(unittest.TestCase):
    def test_public_legacy_brand_is_flagged(self):
        hits = gate.public_brand_leaks("app/src/main/res/values/strings.xml", '<string name="x">Rikkahub-M</string>')
        self.assertEqual(1, len(hits))
        hits = gate.public_brand_leaks("README.md", "见 https://github.com/cs9527h/RikkaHub-M/releases")
        self.assertEqual(1, len(hits))

    def test_historical_evidence_and_allowed_asset_literals_pass(self):
        self.assertEqual([], gate.public_brand_leaks("docs/releases/3.6.0.md", "Rikkahub-M-3.6.0.apk Rikkahub-M"))
        self.assertEqual([], gate.public_brand_leaks("docs/QUALITY_LEDGER.md", "https://github.com/cs9527h/Rikkahub-M/actions/runs/1"))
        self.assertEqual([], gate.public_brand_leaks("README.md", "安装包：Rikkahub-M-3.6.0.apk（历史资产名）"))
        self.assertEqual([], gate.public_brand_leaks("app/src/main/java/me/rerere/rikkahub/data/datastore/Settings.kt", '"Rikkahub-M_backups"'))
        self.assertEqual([], gate.public_brand_leaks("scripts/verify_release_2_3_0.sh", "Rikkahub-M"))

    def test_internal_compatibility_identifiers_survive(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            (root / "app").mkdir(parents=True)
            shutil.copy(ROOT / "app/build.gradle.kts", root / "app/build.gradle.kts")
            shutil.copy(ROOT / "README.md", root / "README.md")
            shutil.copytree(ROOT / "app/src/main", root / "app/src/main")
            self.assertEqual([], gate.internal_compatibility_violations(root))

            gradle = root / "app/build.gradle.kts"
            gradle.write_text(gradle.read_text(encoding="utf-8").replace('com.rikkahub.mate', 'com.rikkam.mate'))
            violations = gate.internal_compatibility_violations(root)
            self.assertTrue(any("applicationId" in v for v in violations), violations)

    def test_real_repository_passes(self):
        self.assertEqual([], gate.scan(ROOT))


if __name__ == "__main__":
    unittest.main()
