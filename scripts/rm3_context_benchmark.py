#!/usr/bin/env python3
"""RM3-020 长上下文真实 API 基准执行器。

用真实服务商的 Chat Completions 接口分别发送约 20K/50K/100K/200K token 的上下文，
记录首包/总耗时、服务商返回的实际 prompt/completion/cached tokens，以及按给定单价
估算的费用。脚本不会伪造结果：缺少凭据时以退出码 2 结束且不写报告；接口失败时
保留错误记录并标记 status=failed。

示例：
  DEEPSEEK_API_KEY=... python3 scripts/rm3_context_benchmark.py \
      --provider deepseek --model deepseek-chat --targets 20000,50000,100000,200000 \
      --intervals 0,300,660 --out docs/perf/rm3-020-deepseek.json
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from typing import Any, Callable

DEFAULT_BASE_URLS = {
    "deepseek": "https://api.deepseek.com/v1/chat/completions",
    "openai": "https://api.openai.com/v1/chat/completions",
    "openai-compatible": "http://127.0.0.1:8000/v1/chat/completions",
}
DEFAULT_KEY_ENV = {
    "deepseek": "DEEPSEEK_API_KEY",
    "openai": "OPENAI_API_KEY",
    "openai-compatible": "RM3_BENCHMARK_API_KEY",
}


def estimate_tokens(text: str) -> float:
    """粗略估算文本 token 数：CJK 字符约 1 token/字，其他字符约 4 字符/token。"""
    cjk = sum(1 for ch in text if "\u4e00" <= ch <= "\u9fff")
    other = len(text) - cjk
    return cjk + other / 4.0


def build_messages(target_tokens: int) -> list[dict[str, str]]:
    """生成填满目标 token 预算的确定性上下文，并在末尾放入需要回答的问题。"""
    if target_tokens < 64:
        raise ValueError("target_tokens 至少为 64")
    # 每行约 40 token；重复到目标预算的 92%，给问题和消息格式留出余量。
    line = "context block: alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu"
    line_tokens = estimate_tokens(line)
    repeats = max(1, int(target_tokens * 0.92 / line_tokens))
    context = "\n".join(f"[{index:06d}] {line}" for index in range(repeats))
    question = (
        "This is a synthetic long-context benchmark. Reply with only one word: READY."
    )
    return [
        {"role": "system", "content": "You are a concise assistant. Follow the user's final instruction."},
        {"role": "user", "content": context + "\n\n" + question},
    ]


def _endpoint(base_url: str) -> str:
    cleaned = base_url.rstrip("/")
    if cleaned.endswith("/chat/completions"):
        return cleaned
    return cleaned + "/chat/completions"


def extract_usage(payload: dict[str, Any]) -> dict[str, int]:
    """兼容 DeepSeek/OpenAI 的 usage 字段，只读取服务商真实返回值。"""
    usage = payload.get("usage") or {}
    prompt = int(usage.get("prompt_tokens") or usage.get("input_tokens") or 0)
    completion = int(usage.get("completion_tokens") or usage.get("output_tokens") or 0)
    cached = int(usage.get("prompt_cache_hit_tokens") or 0)
    details = usage.get("prompt_tokens_details") or {}
    if not cached:
        cached = int(details.get("cached_tokens") or 0)
    return {
        "prompt_tokens": prompt,
        "completion_tokens": completion,
        "cached_tokens": cached,
    }


def estimate_cost(
    usage: dict[str, int],
    input_price_per_million: float | None,
    cached_price_per_million: float | None,
    output_price_per_million: float | None,
) -> float | None:
    if input_price_per_million is None and output_price_per_million is None and cached_price_per_million is None:
        return None
    prompt = usage.get("prompt_tokens", 0)
    cached = min(usage.get("cached_tokens", 0), prompt)
    uncached = max(0, prompt - cached)
    cost = 0.0
    if input_price_per_million is not None:
        cost += uncached / 1_000_000 * input_price_per_million
    if cached_price_per_million is not None:
        cost += cached / 1_000_000 * cached_price_per_million
    elif input_price_per_million is not None:
        cost += cached / 1_000_000 * input_price_per_million
    if output_price_per_million is not None:
        cost += usage.get("completion_tokens", 0) / 1_000_000 * output_price_per_million
    return round(cost, 8)


def run_one_request(
    endpoint: str,
    api_key: str,
    model: str,
    target_tokens: int,
    timeout_seconds: float,
    request_fn: Callable[[str, dict[str, Any], str, float], dict[str, Any]] | None = None,
) -> dict[str, Any]:
    messages = build_messages(target_tokens)
    body = {
        "model": model,
        "messages": messages,
        "temperature": 0,
        "max_tokens": 16,
        "stream": False,
    }
    started = time.monotonic()
    try:
        payload = (request_fn or post_json)(endpoint, body, api_key, timeout_seconds)
        latency_ms = round((time.monotonic() - started) * 1000, 2)
        usage = extract_usage(payload)
        content = ""
        choices = payload.get("choices") or []
        if choices:
            content = ((choices[0].get("message") or {}).get("content") or "")[:120]
        return {
            "target_tokens": target_tokens,
            "status": "ok",
            "latency_ms": latency_ms,
            "usage": usage,
            "response_preview": content,
            "error": None,
        }
    except Exception as exc:  # 真实环境失败需要记录，不能吞掉
        latency_ms = round((time.monotonic() - started) * 1000, 2)
        return {
            "target_tokens": target_tokens,
            "status": "failed",
            "latency_ms": latency_ms,
            "usage": {"prompt_tokens": 0, "completion_tokens": 0, "cached_tokens": 0},
            "response_preview": "",
            "error": f"{type(exc).__name__}: {str(exc)[:200]}",
        }


def post_json(endpoint: str, body: dict[str, Any], api_key: str, timeout_seconds: float) -> dict[str, Any]:
    data = json.dumps(body).encode("utf-8")
    request = urllib.request.Request(
        endpoint,
        data=data,
        method="POST",
        headers={
            "Authorization": f"Bearer {api_key}",
            "Content-Type": "application/json",
            "Accept": "application/json",
            "User-Agent": "RikkaM-RM3-020-Benchmark/1.0",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=timeout_seconds) as response:
            raw = response.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", errors="replace")[:300]
        raise RuntimeError(f"HTTP {exc.code}: {detail}") from exc
    return json.loads(raw)


def build_report(args: argparse.Namespace, api_key_present: bool) -> dict[str, Any]:
    return {
        "schema": "rm3-020-context-benchmark-v1",
        "status": "blocked" if not api_key_present else "pending",
        "provider": args.provider,
        "model": args.model,
        "endpoint": _endpoint(args.base_url or DEFAULT_BASE_URLS[args.provider]),
        "targets": args.targets,
        "intervals_seconds": args.intervals,
        "repeats": args.repeats,
        "timeout_seconds": args.timeout,
        "pricing_per_million": {
            "input": args.input_price,
            "cached_input": args.cached_input_price,
            "output": args.output_price,
            "currency": args.currency,
        },
        "started_at": datetime.now(timezone.utc).isoformat(),
        "runs": [],
        "summary": {},
    }


def summarize(runs: list[dict[str, Any]], api_key_present: bool) -> dict[str, Any]:
    if not api_key_present:
        return {"status": "blocked", "reason": "missing_api_key", "successful_runs": 0, "failed_runs": 0}
    ok = [run for run in runs if run.get("status") == "ok"]
    failed = [run for run in runs if run.get("status") != "ok"]
    by_target: dict[str, Any] = {}
    for run in runs:
        key = str(run["target_tokens"])
        bucket = by_target.setdefault(key, {"latencies_ms": [], "prompt_tokens": [], "cached_tokens": []})
        if run.get("status") == "ok":
            bucket["latencies_ms"].append(run["latency_ms"])
            bucket["prompt_tokens"].append(run["usage"]["prompt_tokens"])
            bucket["cached_tokens"].append(run["usage"]["cached_tokens"])
    for bucket in by_target.values():
        latencies = sorted(bucket.pop("latencies_ms"))
        if latencies:
            bucket["latency_p50_ms"] = latencies[len(latencies) // 2]
            bucket["latency_max_ms"] = latencies[-1]
    return {
        "status": "completed" if ok and not failed else ("partial" if ok else "failed"),
        "successful_runs": len(ok),
        "failed_runs": len(failed),
        "total_cost": round(sum(r.get("cost_estimate") or 0.0 for r in ok), 8) if ok else 0.0,
        "by_target": by_target,
    }


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="RM3-020 long-context real API benchmark")
    parser.add_argument("--provider", choices=sorted(DEFAULT_BASE_URLS), default="deepseek")
    parser.add_argument("--base-url", default=None, help="Chat Completions endpoint or base URL")
    parser.add_argument("--model", default="deepseek-chat")
    parser.add_argument("--targets", default="20000,50000,100000,200000")
    parser.add_argument("--intervals", default="0,300,660", help="seconds between repeats; 300/660 probe cache expiry")
    parser.add_argument("--repeats", type=int, default=1)
    parser.add_argument("--timeout", type=float, default=300.0)
    parser.add_argument("--api-key-env", default=None)
    parser.add_argument("--input-price", type=float, default=None, help="currency per 1M uncached input tokens")
    parser.add_argument("--cached-input-price", type=float, default=None, help="currency per 1M cached input tokens")
    parser.add_argument("--output-price", type=float, default=None, help="currency per 1M output tokens")
    parser.add_argument("--currency", default="CNY")
    parser.add_argument("--out", default=None)
    args = parser.parse_args(argv)
    args.targets = [int(item) for item in args.targets.split(",") if item.strip()]
    args.intervals = [int(item) for item in args.intervals.split(",") if item.strip()]
    if not args.targets or any(t < 64 for t in args.targets):
        parser.error("targets must be positive integers >= 64")
    if any(i < 0 for i in args.intervals) or not args.intervals:
        parser.error("intervals must be non-negative integers")
    if args.repeats < 1:
        parser.error("repeats must be >= 1")
    return args


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    key_env = args.api_key_env or DEFAULT_KEY_ENV[args.provider]
    api_key = os.environ.get(key_env, "").strip()
    report = build_report(args, api_key_present=bool(api_key))
    if not api_key:
        report["summary"] = summarize([], False)
        print(
            f"RM3-020 benchmark blocked: environment variable {key_env} is not set. "
            "No request was sent and no passing evidence was produced.",
            file=sys.stderr,
        )
        if args.out:
            print("Refusing to write a report without real API credentials.", file=sys.stderr)
        return 2

    endpoint = report["endpoint"]
    total_runs = len(args.targets) * args.repeats * len(args.intervals)
    print(f"Running {total_runs} real requests against {endpoint} model={args.model}", file=sys.stderr)
    runs: list[dict[str, Any]] = []
    for interval in args.intervals:
        if interval > 0:
            time.sleep(interval)
        for target in args.targets:
            for repeat in range(args.repeats):
                run = run_one_request(endpoint, api_key, args.model, target, args.timeout)
                run["interval_seconds"] = interval
                run["repeat"] = repeat
                run["cost_estimate"] = estimate_cost(
                    run["usage"],
                    args.input_price,
                    args.cached_input_price,
                    args.output_price,
                )
                run["finished_at"] = datetime.now(timezone.utc).isoformat()
                runs.append(run)
                print(
                    f"target={target} interval={interval}s repeat={repeat} status={run['status']} "
                    f"latency={run['latency_ms']}ms prompt={run['usage']['prompt_tokens']} cached={run['usage']['cached_tokens']}",
                    file=sys.stderr,
                )
    report["runs"] = runs
    report["summary"] = summarize(runs, True)
    report["finished_at"] = datetime.now(timezone.utc).isoformat()
    report["status"] = report["summary"]["status"]
    serialized = json.dumps(report, ensure_ascii=False, indent=2)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as handle:
            handle.write(serialized + "\n")
    else:
        print(serialized)
    return 0 if report["summary"]["status"] == "completed" else 1


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except ValueError as error:
        print(f"error: {error}", file=sys.stderr)
        raise SystemExit(2)