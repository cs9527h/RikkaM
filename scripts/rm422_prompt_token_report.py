#!/usr/bin/env python3
"""RikkaM 4.2.2 富媒体提示词实际 Token 对照（4.2.1 vs 4.2.2）。

使用真实 BPE 分词器 tiktoken（cl100k_base / o200k_base）统计，而不是字符数估算；
不同模型厂商分词器不同，因此分别列出两种编码并明确估算方法。结果写入 docs/rm422/prompt_tokens.json
与 docs/rm422/TOKEN_COMPARISON.md。
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PROMPT_PATH = "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt"
OUT_JSON = ROOT / "docs/rm422/prompt_tokens.json"
OUT_MD = ROOT / "docs/rm422/TOKEN_COMPARISON.md"
PATTERN = re.compile(r'fun build\(\): String = """(.*?)"""\.trimIndent\(\)', re.S)


def extract(source: str) -> str:
    match = PATTERN.search(source)
    if not match:
        raise SystemExit("Rm4RichUiPrompt.build() 未找到")
    return match.group(1).strip()


def git_source(rev: str) -> str:
    return subprocess.check_output(["git", "show", f"{rev}:{PROMPT_PATH}"], cwd=ROOT, text=True)


def measure(text: str) -> dict:
    import tiktoken

    out = {"chars": len(text)}
    for name in ("cl100k_base", "o200k_base"):
        enc = tiktoken.get_encoding(name)
        out[name] = len(enc.encode(text))
    return out


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--before-rev", default="master", help="4.2.1 基线提交（默认 master = 4.2.1 正式发布）")
    args = parser.parse_args()
    before_source = git_source(args.before_rev)
    after_source = (ROOT / PROMPT_PATH).read_text(encoding="utf-8")
    before = extract(before_source)
    after = extract(after_source)
    b = measure(before)
    a = measure(after)
    import tiktoken

    report = {
        "method": "tiktoken 真实 BPE 分词统计；cl100k_base 近似 GPT-4/4o 系列，o200k_base 近似 GPT-4.1/o 系列；其他厂商真实分词会不同，未用字符数冒充 Token",
        "tiktokenVersion": getattr(tiktoken, "__version__", "unknown"),
        "before": {"label": "4.2.1 正式版富媒体提示词", "rev": args.before_rev, **b},
        "after": {"label": "4.2.2 候选富媒体提示词", "rev": "working-tree", **a},
        "reduction": {
            key: {
                "tokens": b[key] - a[key],
                "percent": round((b[key] - a[key]) * 100.0 / b[key], 2),
            }
            for key in ("cl100k_base", "o200k_base")
        },
    }
    OUT_JSON.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    lines = [
        "# RikkaM 4.2.2 富媒体提示词 Token 成本对照（4.2.1 vs 4.2.2）",
        "",
        "> 统计口径：`tiktoken` 真实 BPE 编码（不是字符数估算）。不同模型厂商分词器不同；"
        "`cl100k_base` 近似 GPT-4/4o 系列，`o200k_base` 近似 GPT-4.1/o 系列。",
        f"> 4.2.1 基线：`git show {args.before_rev}:{PROMPT_PATH}`；4.2.2：当前工作树。",
        "",
        "| 指标 | 4.2.1 | 4.2.2 | 变化 |",
        "| --- | ---: | ---: | ---: |",
        f"| 字符数 | {b['chars']} | {a['chars']} | {a['chars'] - b['chars']:+d}（{round((a['chars'] - b['chars']) * 100.0 / b['chars'], 2)}%） |",
        f"| cl100k_base Token | {b['cl100k_base']} | {a['cl100k_base']} | {a['cl100k_base'] - b['cl100k_base']:+d}（-{report['reduction']['cl100k_base']['percent']}%） |",
        f"| o200k_base Token | {b['o200k_base']} | {a['o200k_base']} | {a['o200k_base'] - b['o200k_base']:+d}（-{report['reduction']['o200k_base']['percent']}%） |",
        "",
        "## 说明",
        "",
        "- 优化目标为 30%–50%（非强制门禁）；未为达到比例删减必要协议、安全、语义与兼容规则。",
        "- 提示词仍为稳定常量，放在请求系统消息前缀中，不随轮次变化，保持提示词前缀缓存友好；不新增模型请求次数。",
        "- 历史消息中的 rm4-ui 组件内容仍原样保留（协议兼容与历史还原所需），本次精简的是每轮系统提示词中的协议说明。",
        "- 未配置真实外部模型 API，因此以上为实际分词器的 Token 计数，不是线上服务商账单实测。",
        "",
    ]
    OUT_MD.write_text("\n".join(lines), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
