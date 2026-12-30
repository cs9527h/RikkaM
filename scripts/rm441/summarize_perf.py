#!/usr/bin/env python3
"""把 4.4.0 与 4.4.1 同机冷启动/内存/渲染证据汇总为 JSON。"""
from __future__ import annotations
import json, pathlib, re, statistics, sys


def cold(directory: pathlib.Path, label: str):
    vals = []
    for path in sorted(directory.glob(f"{label}-cold-*.txt")):
        m = re.search(r"^TotalTime:\s*(\d+)", path.read_text(errors="ignore"), re.M)
        if m:
            vals.append(int(m.group(1)))
    if len(vals) != 5 or any(v <= 0 for v in vals):
        raise SystemExit(f"{label} 缺少 5 个有效冷启动采样: {vals}")
    return vals


def meminfo(path: pathlib.Path):
    if not path.exists():
        return {}
    text = path.read_text(errors="ignore")
    out = {}
    for key, pattern in {
        "total_pss_kb": r"TOTAL\s+PSS:\s*(\d+)",
        "java_heap_kb": r"Java Heap:\s*(\d+)",
        "native_heap_kb": r"Native Heap:\s*(\d+)",
    }.items():
        m = re.search(pattern, text)
        if m:
            out[key] = int(m.group(1))
    return out


def gfxinfo(path: pathlib.Path):
    if not path.exists():
        return {}
    text = path.read_text(errors="ignore")
    out = {}
    for key, pattern in {
        "total_frames_rendered": r"Total frames rendered:\s*(\d+)",
        "janky_frames": r"Janky frames:\s*(\d+)",
        "p50_ms": r"50th percentile:\s*(\d+)",
        "p90_ms": r"90th percentile:\s*(\d+)",
        "p95_ms": r"95th percentile:\s*(\d+)",
        "p99_ms": r"99th percentile:\s*(\d+)",
    }.items():
        m = re.search(pattern, text)
        if m:
            out[key] = int(m.group(1))
    return out


def main() -> int:
    directory = pathlib.Path(sys.argv[1])
    summary = {
        "note": "同一 API35 x86_64 模拟器先后安装 4.4.0 与 4.4.1；冷启动/n=5、内存/帧统计为环境参考，不等于真机或长期耗电验收",
        "baseline_version": "4.4.0",
        "candidate_version": "4.4.1",
    }
    for version, label in (("4.4.0", "baseline"), ("4.4.1", "candidate")):
        vals = cold(directory, label)
        summary[version] = {
            "cold_start_ms": vals,
            "cold_start_median_ms": statistics.median(vals),
            "memory": meminfo(directory / f"{label}-meminfo.txt"),
            "render_frames": gfxinfo(directory / f"{label}-gfxinfo.txt"),
        }
    b, c = summary["4.4.0"], summary["4.4.1"]
    summary["median_delta_ms"] = c["cold_start_median_ms"] - b["cold_start_median_ms"]
    summary["pss_delta_kb"] = c["memory"].get("total_pss_kb", 0) - b["memory"].get("total_pss_kb", 0)
    out = directory / "perf-comparison-4.4.0-vs-4.4.1.json"
    out.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
