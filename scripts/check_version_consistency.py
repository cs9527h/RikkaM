#!/usr/bin/env python3
"""跨产物版本一致性门禁。

发布链路历史上出现过版本号只改了一处、其它产物人肉同步遗漏的情况。这个脚本把
版本口径集中核对一遍，任何一处对不上就以非零退出，不依赖人工逐项比对：

- ``app/build.gradle.kts`` 的 versionName / versionCode；
- ``.github/workflows/release.yml`` 里硬编码的 ``VERSION`` 环境变量；
- ``app/src/main/assets/updates.json`` 顶部（最新）条目的 version / tag / prerelease；
- 每条 updates.json 条目的 tag 必须与自身 version 对应；
- ``docs/releases/{version}.md`` 对应说明文件存在。

只做只读核对，不修改任何版本文件。结构校验允许在 CI / 本地直接运行。
"""
from __future__ import annotations

import json
import pathlib
import re
import sys

SEMVER = re.compile(r"^\d+\.\d+\.\d+(-[0-9A-Za-z.]+)?$")
GRADLE_NAME = re.compile(r'versionName\s*=\s*"([^"]+)"')
GRADLE_CODE = re.compile(r"versionCode\s*=\s*(\d+)")
WORKFLOW_VERSION = re.compile(r"^\s*VERSION:\s*'([^']+)'", re.M)


def collect(root: pathlib.Path) -> dict[str, object]:
    gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
    workflow = (root / ".github/workflows/release.yml").read_text(encoding="utf-8")
    updates = json.loads(
        (root / "app/src/main/assets/updates.json").read_text(encoding="utf-8")
    )
    name_match = GRADLE_NAME.search(gradle)
    code_match = GRADLE_CODE.search(gradle)
    wf_match = WORKFLOW_VERSION.search(workflow)
    entries = updates.get("releases", [])
    return {
        "root": root,
        "gradle_version": name_match.group(1) if name_match else None,
        "gradle_code": int(code_match.group(1)) if code_match else None,
        "workflow_version": wf_match.group(1) if wf_match else None,
        "updates_entries": entries,
    }


def check(root: pathlib.Path, *, require_release_match: bool = False) -> list[str]:
    """返回不一致项的描述列表；空列表表示全部通过。

    候选分支允许 ``versionName`` 高于 ``updates.json`` 顶部正式版本：唯一合法条件是
    ``docs/releases/{versionName}.md`` 明确写着 ``状态：候选（未发布）``，且 updates.json
    顶部仍是 prerelease=false 的已发布版本。发布流水线必须以 ``--release`` 运行，强制
    versionName / versionCode / release.yml / updates.json 顶部完全一致。
    """
    problems: list[str] = []
    data = collect(root)
    gradle_version = data["gradle_version"]
    gradle_code = data["gradle_code"]
    workflow_version = data["workflow_version"]
    entries = data["updates_entries"]

    if not gradle_version:
        problems.append("app/build.gradle.kts 缺少 versionName")
        return problems
    if not SEMVER.match(gradle_version):
        problems.append(f"versionName {gradle_version!r} 不是合法三段版本号")
    if gradle_code is None or gradle_code <= 0:
        problems.append("versionCode 缺失或不是正整数")

    if workflow_version != gradle_version:
        problems.append(
            f"release.yml VERSION={workflow_version!r} 与 versionName={gradle_version!r} 不一致"
        )

    if not entries:
        problems.append("updates.json 没有任何 release 条目")
        return problems

    latest = entries[0]
    latest_version = latest.get("version")
    release_note = root / "docs" / "releases" / f"{gradle_version}.md"
    candidate_allowed = False
    if not require_release_match and latest_version != gradle_version and release_note.exists():
        doc = release_note.read_text(encoding="utf-8")
        def _ver(v: str) -> tuple[int, ...]:
            try:
                return tuple(int(part) for part in v.split("-")[0].split("."))
            except ValueError:
                return ()
        candidate_allowed = (
            "状态：候选（未发布）" in doc
            and _ver(gradle_version) > _ver(latest_version)
            and not bool(latest.get("prerelease"))
        )
    if latest_version != gradle_version and not candidate_allowed:
        problems.append(
            f"updates.json 顶部条目 version={latest_version!r} "
            f"与 versionName={gradle_version!r} 不一致"
        )
    if latest.get("tag") != f"v{latest_version}":
        problems.append(
            f"updates.json 顶部条目 tag={latest.get('tag')!r} 应为 v{latest_version}"
        )
    if bool(latest.get("prerelease")):
        problems.append("updates.json 顶部条目标记为 prerelease，与正式 versionName 冲突")

    for entry in entries:
        entry_version = entry.get("version", "")
        if entry.get("tag") != f"v{entry_version}":
            problems.append(
                f"updates.json 条目 {entry_version!r} tag={entry.get('tag')!r} 不对应"
            )

    if not release_note.exists():
        problems.append(f"缺少 docs/releases/{gradle_version}.md 说明文件")

    return problems


def main() -> int:
    args = [arg for arg in sys.argv[1:] if not arg.startswith("--")]
    require_release = "--release" in sys.argv[1:]
    root = pathlib.Path(args[0] if args else pathlib.Path(__file__).resolve().parent.parent)
    problems = check(root, require_release_match=require_release)
    if problems:
        mode = "正式发布模式 --release" if require_release else "候选模式"
        print(f"版本一致性校验失败（{mode}）：", file=sys.stderr)
        for problem in problems:
            print(f"  - {problem}", file=sys.stderr)
        return 1
    data = collect(root)
    print(
        f"版本一致性通过：versionName={data['gradle_version']} "
        f"versionCode={data['gradle_code']} "
        f"updates.json 条目数={len(data['updates_entries'])}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
