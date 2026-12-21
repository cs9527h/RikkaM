"""RM-072 修复覆盖审计的纯函数用例（不依赖 git 仓库）。"""

import tempfile
import unittest
from pathlib import Path

import scripts.ci.audit_fix_coverage as audit


def commit(subject, files, body=""):
    return audit.Commit("a" * 40, subject, body, files)


class FixClassificationTest(unittest.TestCase):
    def test_fix_subjects_are_fix_type(self):
        for subject in ("fix(memory): x", "fix: x", "Fix(ci): x", "bugfix: x", "hotfix: x"):
            self.assertTrue(commit(subject, []).is_fix, subject)

    def test_non_fix_subjects_are_ignored(self):
        for subject in ("feat(rm038): x", "docs(memory): x", "test(ime): x", "chore: x", "修复召回"):
            self.assertTrue(commit(subject, []).is_fix == ("修复召回" == subject), subject)

    def test_cjk_fix_prefix(self):
        self.assertTrue(commit("修复抽屉删除确认", []).is_fix)
        self.assertFalse(commit("修正文档措辞", []).is_fix)


class EvaluateTest(unittest.TestCase):
    def test_fix_without_production_change_is_not_applicable(self):
        verdict = audit.evaluate([commit("fix(docs): 文案", ["docs/a.md"])])
        self.assertTrue(verdict.ok)
        self.assertEqual(0, verdict.fixes)

    def test_fix_with_test_passes(self):
        verdict = audit.evaluate(
            [
                commit(
                    "fix(rm014): 删除确认",
                    [
                        "app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawer.kt",
                        "app/src/test/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawerTest.kt",
                    ],
                )
            ]
        )
        self.assertTrue(verdict.ok)
        self.assertEqual(1, verdict.fixes)

    def test_fix_with_production_only_fails(self):
        verdict = audit.evaluate(
            [commit("fix(rm014): 删除确认", ["app/src/main/java/me/rerere/rikkahub/ui/pages/chat/ChatDrawer.kt"])]
        )
        self.assertFalse(verdict.ok)
        self.assertEqual(1, len(verdict.violations))

    def test_no_test_waiver_with_long_reason_passes(self):
        verdict = audit.evaluate(
            [
                commit(
                    "fix(logging): 脱敏",
                    ["app/src/main/java/me/rerere/rikkahub/utils/ImageUtils.kt"],
                    "[no-test] 只替换调用点为已由 ExceptionDiagnosticsTest 覆盖的脱敏函数，行为不变",
                )
            ]
        )
        self.assertTrue(verdict.ok)
        self.assertEqual(1, len(verdict.exemptions))

    def test_no_test_waiver_with_short_reason_fails(self):
        verdict = audit.evaluate(
            [
                commit(
                    "fix(logging): 脱敏",
                    ["app/src/main/java/me/rerere/rikkahub/utils/ImageUtils.kt"],
                    "[no-test] 不用测",
                )
            ]
        )
        self.assertFalse(verdict.ok)

    def test_reviewed_exception_by_short_sha(self):
        sha = "b" * 40
        verdict = audit.evaluate(
            [audit.Commit(sha, "fix(rm014): 删除确认", "", ["app/src/main/java/x/ChatDrawer.kt"])],
            {"b" * 9: "行为由既有用例覆盖，已在台账复核"},
        )
        self.assertTrue(verdict.ok)
        self.assertEqual([sha], verdict.exemptions)


class ExceptionsFileTest(unittest.TestCase):
    def _write(self, root: Path, content: str) -> Path:
        path = root / "exceptions.tsv"
        path.write_text(content, encoding="utf-8")
        return path

    def test_evidence_column_requires_existing_test_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            test_file = root / "app/src/test/java/x/RealTest.kt"
            test_file.parent.mkdir(parents=True)
            test_file.write_text("class RealTest", encoding="utf-8")
            sha = "c" * 9
            path = self._write(
                root,
                f"{sha}\t2026-12-21\t行为由后补回归测试覆盖，修复提交先于测试落地，测试文件与用例已复核\tapp/src/test/java/x/RealTest.kt\n",
            )
            loaded = audit.load_exceptions(str(path), str(root))
            self.assertIn(sha, loaded)

    def test_missing_or_non_test_evidence_invalidates_waiver(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            sha = "d" * 9
            path = self._write(
                root,
                f"{sha}\t2026-12-21\t声称有后补测试但证据文件不存在，属于不可采信的历史豁免理由，应继续判违规\tapp/src/test/java/x/MissingTest.kt\n",
            )
            self.assertEqual({}, audit.load_exceptions(str(path), str(root)))

            production = root / "app/src/main/java/x/Prod.kt"
            production.parent.mkdir(parents=True)
            production.write_text("class Prod", encoding="utf-8")
            path = self._write(
                root,
                f"{sha}\t2026-12-21\t证据指向生产源码而不是测试文件，不满足后补回归测试的可核对要求，必须拒绝\tapp/src/main/java/x/Prod.kt\n",
            )
            self.assertEqual({}, audit.load_exceptions(str(path), str(root)))

    def test_python_contract_test_can_be_evidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            test_file = root / "scripts/test_brand_contract.py"
            test_file.parent.mkdir(parents=True)
            test_file.write_text("", encoding="utf-8")
            sha = "e" * 9
            path = self._write(
                root,
                f"{sha}\t2026-12-21\t品牌文案契约测试已同步更新并断言禁止旧名称回归，且该测试文件真实存在于当前工作树中\tscripts/test_brand_contract.py\n",
            )
            self.assertIn(sha, audit.load_exceptions(str(path), str(root)))


if __name__ == "__main__":
    unittest.main()
