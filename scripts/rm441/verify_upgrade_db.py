#!/usr/bin/env python3
"""对比 4.4.0→4.4.1 升级前后的真实 Room 数据库：表结构、逐表行数、探针消息保留。"""
from __future__ import annotations
import json, pathlib, shutil, sqlite3, sys, tempfile

PACKAGE = "com.rikkahub.mate"


def inspect(directory: pathlib.Path):
    databases = sorted(p for p in directory.glob("*.db") if p.is_file())
    result = {}
    with tempfile.TemporaryDirectory(prefix="rm441-db-") as tmp:
        for db in databases:
            work = pathlib.Path(tmp) / db.name
            shutil.copy2(db, work)
            for suffix in ("-wal", "-shm"):
                side = pathlib.Path(str(db) + suffix)
                if side.exists():
                    shutil.copy2(side, pathlib.Path(str(work) + suffix))
            conn = sqlite3.connect(work)
            try:
                tables = [r[0] for r in conn.execute(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name"
                )]
                counts = {}
                for table in tables:
                    counts[table] = conn.execute(f'SELECT COUNT(*) FROM "{table}"').fetchone()[0]
                result[db.name] = {
                    "user_version": conn.execute("PRAGMA user_version").fetchone()[0],
                    "tables": tables,
                    "row_counts": counts,
                }
            finally:
                conn.close()
    return result


def main() -> int:
    before_dir, after_dir, probe, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), sys.argv[3], pathlib.Path(sys.argv[4])
    before, after = inspect(before_dir), inspect(after_dir)
    problems = []
    if not before:
        problems.append("升级前未找到任何数据库")
    for name, meta in before.items():
        if name not in after:
            problems.append(f"升级后数据库丢失: {name}")
            continue
        missing = sorted(set(meta["tables"]) - set(after[name]["tables"]))
        if missing:
            problems.append(f"{name} 升级后缺少表: {missing}")
        for table, count in meta["row_counts"].items():
            new = after[name]["row_counts"].get(table)
            if new is not None and new < count:
                problems.append(f"{name}.{table} 行数减少: {count} -> {new}")
    # 探针消息必须存在于升级后的某个数据库的 message 相关表中（消息文本可能序列化为 JSON）。
    probe_found = False
    with tempfile.TemporaryDirectory(prefix="rm441-probe-") as tmp:
        for db in sorted(after_dir.glob("*.db")):
            work = pathlib.Path(tmp) / db.name
            shutil.copy2(db, work)
            for suffix in ("-wal", "-shm"):
                side = pathlib.Path(str(db) + suffix)
                if side.exists():
                    shutil.copy2(side, pathlib.Path(str(work) + suffix))
            conn = sqlite3.connect(work)
            try:
                for table in [r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")]:
                    for row in conn.execute(f'SELECT * FROM "{table}"'):
                        if any(isinstance(value, str) and probe in value for value in row):
                            probe_found = True
                            break
                    if probe_found:
                        break
            finally:
                conn.close()
            if probe_found:
                break
    if not probe_found:
        problems.append("升级后未在数据库中找回 4.4.0 发送的探针消息")
    summary = {
        "format": 1,
        "package": PACKAGE,
        "scope": "真实 4.4.0 Room 数据库（含 WAL/SHM）在 4.4.1 首次启动后的表/行数与探针消息保留；CI API35 x86_64 模拟器",
        "before": before,
        "after": after,
        "probe_found": probe_found,
        "status": "passed" if not problems else "failed",
        "problems": problems,
    }
    out.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"status": summary["status"], "probe_found": probe_found, "problems": problems}, ensure_ascii=False))
    return 0 if not problems else 1


if __name__ == "__main__":
    raise SystemExit(main())
