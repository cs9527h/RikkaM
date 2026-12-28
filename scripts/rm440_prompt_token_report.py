#!/usr/bin/env python3
"""RikkaM 4.4.0 提示词 / 请求 Token 对照（4.2.2 旧协议段 → 4.4.0 按需工具定义）。

口径：
- 使用真实 BPE 分词器 tiktoken（cl100k_base / o200k_base）统计，不做字符数估算；
- 4.2.2 基线富媒体协议段取自 `git show 9cfdf2554:.../Rm4RichUiPrompt.kt` 的 `build()` 常量；
- 4.4.0 默认普通聊天不再注入该协议段（0 Token）；声明式兼容模式开启时才注入同一常量（opt-in）；
- 仅当模型具备 TOOL 能力且工具被装配时，`rich_media` 工具定义（description + parameters JSON Schema）
  才随工具列表下发；普通聊天 / 无 TOOL 能力模型不承担这部分 Token。

输出：docs/rm440/prompt_tokens.json 与 docs/rm440/TOKEN_COMPARISON.md。
本脚本不调用任何外部模型、不产生真实账单；数值为本地分词器计数，服务商真实分词与计费可能不同。
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LEGACY_PROMPT_PATH = (
    "app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt"
)
RICH_TOOL_PATH = (
    "app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/Rm4RichMediaTool.kt"
)
OUT_JSON = ROOT / "docs/rm440/prompt_tokens.json"
OUT_MD = ROOT / "docs/rm440/TOKEN_COMPARISON.md"

LEGACY_PROMPT_PATTERN = re.compile(r'fun build\(\): String = """(.*?)"""\.trimIndent\(\)', re.S)
TOOL_DESC_PATTERN = re.compile(r'description = """(.*?)"""\.trimIndent\(\)\.replace', re.S)

# 4.4.0 `rich_media` 工具 parameters JSON Schema，与 Rm4RichMediaTool.kt 的 buildJsonObject 结构一致。
# 脚本在运行时用源码关键字段做交叉核对，避免手写 schema 与源码漂移。
RICH_MEDIA_SCHEMA = {
    "type": "object",
    "properties": {
        "title": {
            "type": "string",
            "description": "Optional document title shown above the components.",
        },
        "blocks": {
            "type": "array",
            "description": "One or more rich-media blocks; each block has a `type` plus the "
            "type-specific fields listed in the tool description.",
            "items": {
                "type": "object",
                "properties": {
                    "type": {
                        "type": "string",
                        "description": "Block type, e.g. math, chart, function_plot, science_calc, "
                        "science_plot, circuit, waveform, stages, flow, mindmap, data_card, table, "
                        "quiz, comparison, timeline, details, svg.",
                    }
                }
            },
        },
    },
    "required": ["blocks"],
}


def git_source(rev: str, path: str) -> str:
    return subprocess.check_output(
        ["git", "show", f"{rev}:{path}"], cwd=ROOT, text=True
    )


def trim_indent(text: str) -> str:
    """近似 Kotlin `trimIndent()`：去掉各非空行共同前缀空白，再去掉首尾空行。"""
    lines = text.splitlines()
    non_blank = [ln for ln in lines if ln.strip()]
    if not non_blank:
        return ""
    indent = min(len(ln) - len(ln.lstrip()) for ln in non_blank)
    dedented = [ln[indent:] if ln.strip() else "" for ln in lines]
    return "\n".join(dedented).strip()


def extract_legacy_prompt(source: str) -> str:
    match = LEGACY_PROMPT_PATTERN.search(source)
    if not match:
        raise SystemExit("4.2.2 Rm4RichUiPrompt.build() 未找到")
    return trim_indent(match.group(1))


def extract_tool_description(source: str) -> str:
    match = TOOL_DESC_PATTERN.search(source)
    if not match:
        raise SystemExit("4.4.0 rich_media 工具 description 未找到")
    # Kotlin 侧：trimIndent().replace("\n", " ")
    return trim_indent(match.group(1)).replace("\n", " ")


def cross_check_schema(source: str) -> None:
    """手写 schema 与源码结构交叉核对：关键字段 / 必选参数 / 描述锚点不得漂移。"""
    for anchor in ('put("title"', 'put("blocks"', 'required = listOf("blocks")'):
        assert anchor in source, f"工具源码缺少 schema 锚点: {anchor}"
    assert "Render a native interactive rich-media component" in source
    assert "title" in RICH_MEDIA_SCHEMA["properties"]
    assert "blocks" in RICH_MEDIA_SCHEMA["properties"]


def measure(text: str, encoders: dict[str, object]) -> dict:
    out = {"chars": len(text)}
    for name, enc in encoders.items():
        out[name] = len(enc.encode(text))  # type: ignore[union-attr]
    return out


def tool_definition(description: str) -> dict:
    """OpenAI 风格 function 工具定义；其他厂商包装字段顺序/命名可能不同。"""
    return {
        "type": "function",
        "function": {
            "name": "rich_media",
            "description": description,
            "parameters": RICH_MEDIA_SCHEMA,
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--legacy-rev",
        default="9cfdf2554",
        help="4.2.2 基线提交（默认 9cfdf2554）",
    )
    args = parser.parse_args()

    import tiktoken

    encoders = {
        "cl100k_base": tiktoken.get_encoding("cl100k_base"),
        "o200k_base": tiktoken.get_encoding("o200k_base"),
    }

    legacy_source = git_source(args.legacy_rev, LEGACY_PROMPT_PATH)
    legacy_prompt = extract_legacy_prompt(legacy_source)

    tool_source = (ROOT / RICH_TOOL_PATH).read_text(encoding="utf-8")
    cross_check_schema(tool_source)
    tool_description = extract_tool_description(tool_source)

    tool_wrapper = json.dumps(tool_definition(tool_description), ensure_ascii=False)
    tool_parameters = json.dumps(RICH_MEDIA_SCHEMA, ensure_ascii=False)

    scenarios = {
        # 4.2.2 默认 CHAT：每轮系统提示词注入完整协议段。
        "legacy_protocol_segment_422": {
            "label": "4.2.2 默认 CHAT 富媒体协议段（Rm4RichUiPrompt.build()）",
            "text": legacy_prompt,
            **measure(legacy_prompt, encoders),
        },
        # 4.4.0 默认：不注入协议段，也不追加工具说明散文。
        "default_440_no_injection": {
            "label": "4.4.0 默认普通聊天（协议段不注入，0 Token）",
            "text": "",
            **measure("", encoders),
        },
        # 4.4.0 声明式兼容 opt-in：注入同一历史常量，token 与 4.2.2 相同。
        "declarative_compat_opt_in_440": {
            "label": "4.4.0 声明式兼容模式开启（opt-in，同 4.2.2 常量）",
            "text": legacy_prompt,
            **measure(legacy_prompt, encoders),
        },
    }

    tool_breakdown = {
        "description": {
            "label": "rich_media 工具 description",
            **measure(tool_description, encoders),
        },
        "parameters_schema_json": {
            "label": "rich_media 工具 parameters JSON Schema（序列化后）",
            **measure(tool_parameters, encoders),
        },
        "full_function_wrapper": {
            "label": "rich_media 完整 function 工具定义（OpenAI 风格包装）",
            **measure(tool_wrapper, encoders),
        },
    }

    legacy = scenarios["legacy_protocol_segment_422"]
    default_zero = scenarios["default_440_no_injection"]
    tool_total = tool_breakdown["full_function_wrapper"]

    def delta(legacy_key: str, new: dict) -> dict:
        return {
            "tokens": new[legacy_key] - legacy[legacy_key],
            "percent": round(
                (new[legacy_key] - legacy[legacy_key]) * 100.0 / legacy[legacy_key], 2
            )
            if legacy[legacy_key]
            else None,
        }

    comparison = {
        "plain_chat_prefix_saving": {
            "label": "普通聊天（工具关闭 / 无 TOOL 能力模型）每轮系统前缀净节省",
            "cl100k_base": {
                "legacy": legacy["cl100k_base"],
                "440_default": default_zero["cl100k_base"],
                "saved": legacy["cl100k_base"] - default_zero["cl100k_base"],
            },
            "o200k_base": {
                "legacy": legacy["o200k_base"],
                "440_default": default_zero["o200k_base"],
                "saved": legacy["o200k_base"] - default_zero["o200k_base"],
            },
        },
        "tool_model_vs_legacy": {
            "label": "具备 TOOL 能力且装配 rich_media 时，工具定义相对旧协议段的净变化",
            "cl100k_base": delta("cl100k_base", tool_total),
            "o200k_base": delta("o200k_base", tool_total),
        },
    }

    report = {
        "method": (
            "tiktoken 真实 BPE 分词统计；cl100k_base 近似 GPT-4/4o 系列，o200k_base 近似 "
            "GPT-4.1/o 系列；其他厂商真实分词会不同，未用字符数冒充 Token"
        ),
        "tiktokenVersion": getattr(tiktoken, "__version__", "unknown"),
        "legacyRevision": args.legacy_rev,
        "notes": [
            "工具定义 Token 仅在模型具备 TOOL 能力且工具被装配时计入请求；普通聊天、无 TOOL "
            "能力模型、工具被用户关闭时不承担该部分。",
            "工具结果回传的上下文字节仅在模型实际发起工具调用时发生，不属于固定前缀。",
            "工具包装字段按 OpenAI function 风格序列化；Anthropic / Gemini 等厂商包装结构不同，"
            "包装层 Token 会有差异。",
            "未配置真实外部模型 API，以上为本地分词器计数，不是线上服务商账单实测。",
        ],
        "scenarios": scenarios,
        "toolDefinitionBreakdown": tool_breakdown,
        "comparison": comparison,
    }

    OUT_JSON.write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )

    def row(label: str, item: dict) -> str:
        return (
            f"| {label} | {item['chars']} | {item['cl100k_base']} | {item['o200k_base']} |"
        )

    saved = comparison["plain_chat_prefix_saving"]
    tool_delta = comparison["tool_model_vs_legacy"]
    lines = [
        "# RikkaM 4.4.0 提示词 / 请求 Token 对照（4.2.2 → 4.4.0）",
        "",
        "> 统计口径：`tiktoken` 真实 BPE 编码（不是字符数估算）。`cl100k_base` 近似 GPT-4/4o 系列，"
        "`o200k_base` 近似 GPT-4.1/o 系列；其他厂商真实分词与计费可能不同。",
        f"> 4.2.2 基线：`git show {args.legacy_rev}:{LEGACY_PROMPT_PATH}`；4.4.0：当前工作树。",
        "",
        "## 场景 Token 对照",
        "",
        "| 场景 | 字符数 | cl100k_base | o200k_base |",
        "| --- | ---: | ---: | ---: |",
        row("4.2.2 默认 CHAT 协议段", legacy),
        row("4.4.0 默认普通聊天（不注入）", default_zero),
        row("4.4.0 声明式兼容开启（opt-in）", scenarios["declarative_compat_opt_in_440"]),
        "",
        "## `rich_media` 工具定义拆分（仅 TOOL 能力模型装配时计入）",
        "",
        "| 组成 | 字符数 | cl100k_base | o200k_base |",
        "| --- | ---: | ---: | ---: |",
        row("description", tool_breakdown["description"]),
        row("parameters JSON Schema", tool_breakdown["parameters_schema_json"]),
        row("完整 function 包装", tool_breakdown["full_function_wrapper"]),
        "",
        "## 净变化",
        "",
        f"- **普通聊天前缀节省**：每轮系统前缀减少 "
        f"{saved['cl100k_base']['saved']}（cl100k_base）/ {saved['o200k_base']['saved']}"
        "（o200k_base）Token；旧协议段不再随默认请求下发。",
        f"- **TOOL 能力模型**：完整工具定义相对旧协议段净变化 "
        f"{tool_delta['cl100k_base']['tokens']:+d}（cl100k_base，"
        f"{tool_delta['cl100k_base']['percent']}%）/ "
        f"{tool_delta['o200k_base']['tokens']:+d}（o200k_base，"
        f"{tool_delta['o200k_base']['percent']}%）Token。",
        "",
        "## 口径与局限",
        "",
        "- 工具定义 Token 只在模型具备 TOOL 能力、且工具被装配时计入；无 TOOL 能力模型或工具关闭时，"
        "请求不含工具定义。",
        "- 工具调用结果回传的上下文字节仅在实际发起调用时发生，属于按需增量，不是固定前缀。",
        "- 工具包装按 OpenAI function 风格序列化；其他厂商包装结构不同，包装层 Token 会有差异。",
        "- 未配置真实外部模型 API，以上为本地分词器计数，不是线上服务商账单实测；不得据此宣称线上 "
        "TTFT / 成本收益。",
        "",
    ]
    OUT_MD.write_text("\n".join(lines), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
