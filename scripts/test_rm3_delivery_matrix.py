import tempfile
import unittest
from pathlib import Path

import rm3_delivery_matrix as matrix


def row(i: int, state: str) -> str:
    return f"| RM3-{i:03d} | 模块 | 需求{i} | **{state}** | 实现 | 入口 | — | — | 缺口 |"


class Rm3DeliveryMatrixTest(unittest.TestCase):
    def test_parses_all_120_rows_and_renders_counts(self):
        text = "\n".join(row(i, "代码完成") for i in range(1, 121))
        rows = matrix.parse_ledger(text)
        matrix.validate(rows)
        rendered = matrix.render(rows)
        self.assertIn("**合计** | **120**", rendered)
        self.assertIn("| 代码完成 | 120 |", rendered)

    def test_rejects_missing_or_duplicate_ids(self):
        rows = [{"id": "RM3-001", "module": "m", "requirement": "r", "state": "代码完成",
                 "implementation": "", "entry": "", "commit": "", "evidence": "", "gap": ""}]
        with self.assertRaises(ValueError):
            matrix.validate(rows)

    def test_cli_writes_markdown_and_json(self):
        lines = []
        for i in range(1, 121):
            state = "开发中" if i == 46 else "自动化验证通过" if i % 2 else "代码完成"
            lines.append(row(i, state))
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            ledger = root / "ledger.md"
            ledger.write_text("\n".join(lines), encoding="utf-8")
            md = root / "matrix.md"
            js = root / "matrix.json"
            import sys
            old = sys.argv
            try:
                sys.argv = ["rm3_delivery_matrix.py", "--ledger", str(ledger),
                            "--markdown", str(md), "--json", str(js)]
                self.assertEqual(matrix.main(), 0)
            finally:
                sys.argv = old
            self.assertIn("RM3-046", md.read_text(encoding="utf-8"))
            data = __import__("json").loads(js.read_text(encoding="utf-8"))
            self.assertEqual(data["total"], 120)
            self.assertEqual(sum(data["counts"].values()), 120)


if __name__ == "__main__":
    unittest.main()
