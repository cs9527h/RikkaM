#!/usr/bin/env python3
"""从交付台账生成 RM3-120 所需的 120 项证据矩阵（Markdown + JSON）。"""
from __future__ import annotations

import argparse
import json
import re
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LEDGER = ROOT / "docs" / "RM3_DELIVERY_LEDGER.md"
VALID_STATES = ("未开发", "开发中", "代码完成", "自动化验证通过", "待真实环境验收", "最终验收完成")
ROW = re.compile(r"^\|\s*(RM3-\d+)\s*\|")


def parse_ledger(text: str) -> list[dict[str, str]]:
    rows: list[dict[str, str]] = []
    for line in text.splitlines():
        if not ROW.match(line):
            continue
        cols = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cols) < 9:
            raise ValueError(f"台账行少于 9 列: {line[:80]}")
        rows.append({
            "id": cols[0],
            "module": cols[1],
            "requirement": cols[2],
            "state": cols[3].replace("*", "").strip(),
            "implementation": cols[4],
            "entry": cols[5],
            "commit": cols[6],
            "evidence": cols[7],
            "gap": cols[8],
        })
    return rows


def validate(rows: list[dict[str, str]]) -> None:
    ids = [r["id"] for r in rows]
    if len(ids) != 120:
        raise ValueError(f"需要 120 项，实际 {len(ids)}")
    expected = [f"RM3-{i:03d}" for i in range(1, 121)]
    if sorted(ids) != expected:
        missing = sorted(set(expected) - set(ids))
        extra = sorted(set(ids) - set(expected))
        raise ValueError(f"编号不完整或重复 missing={missing} extra={extra}")
    for r in rows:
        if r["state"] not in VALID_STATES:
            raise ValueError(f"{r['id']} 状态非法: {r['state']}")


def render(rows: list[dict[str, str]]) -> str:
    counts = Counter(r["state"] for r in rows)
    lines = [
        "# Rikkahub-M RM3 120 项证据矩阵",
        "",
        "> 由 `scripts/rm3_delivery_matrix.py` 从 `docs/RM3_DELIVERY_LEDGER.md` 生成；只反映台账记录，不替代真机/真实凭据验收。",
        "",
        "## 状态分布",
        "",
        "| 状态 | 数量 |",
        "|---|---:|",
    ]
    for state in VALID_STATES:
        lines.append(f"| {state} | {counts.get(state, 0)} |")
    lines += ["| **合计** | **120** |", "", "## 逐项清单", "", "| 编号 | 模块 | 状态 | 用户入口 | 尚存缺口 |", "|---|---|---|---|---|"]
    for r in rows:
        gap = r["gap"].replace("|", "/")
        lines.append(f"| {r['id']} | {r['module']} | {r['state']} | {r['entry']} | {gap} |")
    lines += ["", "## 客观阻塞与未完成项", ""]
    for r in rows:
        if r["state"] in ("未开发", "开发中", "待真实环境验收"):
            lines.append(f"- **{r['id']}（{r['state']}）**：{r['gap']}")
    lines.append("")
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--ledger", type=Path, default=LEDGER)
    parser.add_argument("--markdown", type=Path, default=ROOT / "docs" / "RM3_DELIVERY_MATRIX.md")
    parser.add_argument("--json", dest="json_path", type=Path, default=ROOT / "docs" / "rm3-delivery-matrix.json")
    args = parser.parse_args()
    rows = parse_ledger(args.ledger.read_text(encoding="utf-8"))
    validate(rows)
    args.markdown.write_text(render(rows), encoding="utf-8")
    counts = Counter(r["state"] for r in rows)
    payload = {
        "total": len(rows),
        "counts": {state: counts.get(state, 0) for state in VALID_STATES},
        "items": rows,
    }
    args.json_path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"RM3 矩阵已生成：{len(rows)} 项；{dict(counts)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
