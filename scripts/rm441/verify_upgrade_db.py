#!/usr/bin/env python3
"""对比 4.4.0→4.4.1 升级前后的真实 Room 数据库：表结构、逐表行数、探针消息保留。"""
from __future__ import annotations
import json, pathlib, shutil, sqlite3, sys, tempfile

PACKAGE = "com.rikkahub.mate"


def is_sqlite(path: pathlib.Path) -> bool:
    if not path.is_file() or path.name.endswith(("-wal", "-shm", "-journal")):
        return False
    try:
        with path.open("rb") as fh:
            return fh.read(16) == b"SQLite format 3\x00"
    except OSError:
        return False


def inspect(directory: pathlib.Path):
    # Room 数据库文件名是 rikka_hub（无 .db 扩展名），必须按 SQLite 头识别并递归扫描。
    databases = sorted(p for p in directory.rglob("*") if is_sqlite(p))
    result = {}
    with tempfile.TemporaryDirectory(prefix="rm441-db-") as tmp:
        for db in databases:
            rel = str(db.relative_to(directory))
            work = pathlib.Path(tmp) / rel
            work.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(db, work)
            for suffix in ("-wal", "-shm"):
                side = pathlib.Path(str(db) + suffix)
                if side.exists():
                    shutil.copy2(side, pathlib.Path(str(work) + suffix))
            conn = sqlite3.connect(work)
            try:
                table_rows = list(conn.execute(
                    "SELECT name, COALESCE(sql, '') FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name"
                ))
                tables = [r[0] for r in table_rows]
                virtual_tables = {r[0] for r in table_rows if "VIRTUAL TABLE" in r[1].upper()}
                counts = {}
                for table in tables:
                    if table in virtual_tables:
                        # FTS5 虚表依赖 Android SQLite 自定义 tokenizer（如 simple），宿主 Python 无法直接
                        # 打开；其 shadow 表（*_content 等）已逐表统计并做行数不减少校验。
                        counts[table] = None
                        continue
                    try:
                        counts[table] = conn.execute(f'SELECT COUNT(*) FROM "{table}"').fetchone()[0]
                    except sqlite3.OperationalError as exc:
                        if "no such tokenizer" in str(exc):
                            counts[table] = None
                        else:
                            raise
                result[rel] = {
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
        problems.append("升级前未找到任何数据库（应按 SQLite 文件头识别 rikka_hub 及无扩展名数据库）")
    for name, meta in before.items():
        if name not in after:
            problems.append(f"升级后数据库丢失: {name}")
            continue
        missing = sorted(set(meta["tables"]) - set(after[name]["tables"]))
        if missing:
            problems.append(f"{name} 升级后缺少表: {missing}")
        for table, count in meta["row_counts"].items():
            if count is None:
                continue
            new = after[name]["row_counts"].get(table)
            if new is not None and new < count:
                problems.append(f"{name}.{table} 行数减少: {count} -> {new}")
    # 探针消息必须存在于升级后的某个数据库的 message 相关表中（消息文本可能序列化为 JSON）。
    def find_probe(directory: pathlib.Path) -> bool:
        with tempfile.TemporaryDirectory(prefix="rm441-probe-") as tmp:
            for db in sorted(p for p in directory.rglob("*") if is_sqlite(p)):
                rel = str(db.relative_to(directory))
                work = pathlib.Path(tmp) / rel
                work.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(db, work)
                for suffix in ("-wal", "-shm"):
                    side = pathlib.Path(str(db) + suffix)
                    if side.exists():
                        shutil.copy2(side, pathlib.Path(str(work) + suffix))
                conn = sqlite3.connect(work)
                try:
                    table_rows = list(conn.execute("SELECT name, COALESCE(sql, '') FROM sqlite_master WHERE type='table'"))
                    for table, sql in table_rows:
                        if "VIRTUAL TABLE" in sql.upper():
                            continue
                        try:
                            rows = conn.execute(f'SELECT * FROM "{table}"')
                            for row in rows:
                                if any(isinstance(value, str) and probe in value for value in row):
                                    return True
                        except sqlite3.OperationalError as exc:
                            if "no such tokenizer" not in str(exc):
                                raise
                finally:
                    conn.close()
        return False

    before_probe_found = find_probe(before_dir)
    if before and not before_probe_found:
        problems.append("升级前数据库未包含探针消息（UI 发送未真实持久化）")
    probe_found = find_probe(after_dir)
    if not probe_found:
        problems.append("升级后未在数据库中找回 4.4.0 发送的探针消息")
    summary = {
        "format": 1,
        "package": PACKAGE,
        "scope": "真实 4.4.0 Room 数据库（含 WAL/SHM）在 4.4.1 首次启动后的表/行数与探针消息保留；CI API35 x86_64 模拟器",
        "before": before,
        "after": after,
        "before_probe_found": before_probe_found,
        "probe_found": probe_found,
        "status": "passed" if not problems else "failed",
        "problems": problems,
    }
    out.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"status": summary["status"], "before_probe_found": before_probe_found, "probe_found": probe_found, "problems": problems}, ensure_ascii=False))
    return 0 if not problems else 1


if __name__ == "__main__":
    raise SystemExit(main())
