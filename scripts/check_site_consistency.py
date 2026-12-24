#!/usr/bin/env python3
"""官网（website/）一致性门禁。

官网是 GitHub Pages 静态站点，内容必须与仓库里的最新正式版保持一致，绝不能把未发布版本写成已发布。
检查：
  1. README 的 RELEASE-BLOCK 可解析（版本、日期、APK 文件名/链接/大小/SHA-256）；
  2. 中英文首页都展示同一最新正式版：版本号、日期、APK 链接、文件名、大小与 SHA-256；
  3. 每个首页都有 viewport、lang、hreflang 与语言切换，所有相对资源/链接真实存在；
  4. 官网不使用旧公开品牌名，不宣传未发布版本（内部简称或高于 README 正式版）；
  5. 更新日志里列出的每个版本都有 docs/releases/<版本>.md 正式发布说明；
  6. Pages 工作流存在且使用官方 deploy-pages 流程，website/.nojekyll 存在，404 页存在；
  7. 站点总大小保持在静态托管预算内。

用法：python3 scripts/check_site_consistency.py [--root <repo>]
"""
from __future__ import annotations

import argparse
import json
import pathlib
import re
import sys

LEGACY_TOKENS = ("Rikkahub-M", "RikkaHub-M", "RikkahubMate", "Rikkahub Mate", "RikkaHub Mate")
UNRELEASED_SHORTHAND = re.compile(r"(?i)\bRM\s*4\b")
VERSION_CLAIM = re.compile(r"(?i)\bRikkaM\s+(\d+\.\d+(?:\.\d+)?)\b")
MAX_SITE_BYTES = 5 * 1024 * 1024


def read(root: pathlib.Path, rel: str) -> str:
    return (root / rel).read_text(encoding="utf-8")


def _version_tuple(value: str) -> tuple[int, ...]:
    parts = [int(part) for part in value.split(".")]
    return tuple(parts + [0] * (3 - len(parts)))


def unreleased_version_claim(text: str, released: str) -> bool:
    """站点不得使用未发布的内部简称，也不得宣传高于 README 当前正式版的版本。"""
    if UNRELEASED_SHORTHAND.search(text):
        return True
    current = _version_tuple(released)
    return any(_version_tuple(match.group(1)) > current for match in VERSION_CLAIM.finditer(text))


def parse_release_block(root: pathlib.Path) -> dict[str, str]:
    readme = read(root, "README.md")
    match = re.search(r"<!-- RELEASE-BLOCK:BEGIN -->(.*?)<!-- RELEASE-BLOCK:END -->", readme, re.S)
    if not match:
        raise ValueError("README.md 缺少 RELEASE-BLOCK")
    block = match.group(1)
    version = re.search(r"v(\d+\.\d+\.\d+)", block)
    date = re.search(r"(\d{4}-\d{2}-\d{2})", block)
    apk_url = re.search(r"\((https://github\.com/cs9527h/RikkaM/releases/download/v[^)/]+/RikkaM-[^)/]+\.apk)\)", block)
    apk_name = re.search(r"\[(RikkaM-\d+\.\d+\.\d+\.apk)\]", block)
    size = re.search(r"\b(\d+(?:\.\d+)?\s*MB)\b", block)
    sha = re.search(r"\b([0-9a-f]{64})\b", block)
    fields = {
        "version": version.group(1) if version else "",
        "date": date.group(1) if date else "",
        "apk_url": apk_url.group(1) if apk_url else "",
        "apk_name": apk_name.group(1) if apk_name else "",
        "size_mb": size.group(1).replace(" ", "") if size else "",
        "sha256": sha.group(1) if sha else "",
    }
    missing = [key for key, value in fields.items() if not value]
    if missing:
        raise ValueError(f"RELEASE-BLOCK 解析失败，缺少字段：{missing}")
    if fields["apk_name"] != f"RikkaM-{fields['version']}.apk":
        raise ValueError(f"RELEASE-BLOCK APK 文件名与版本不一致：{fields['apk_name']} vs {fields['version']}")
    return fields


def local_refs(html: str) -> list[str]:
    refs: list[str] = []
    for value in re.findall(r"""(?<![\w-])(?:src|href)="([^"]+)\"""", html):
        if value.startswith(("http://", "https://", "mailto:", "tel:", "#", "data:")):
            continue
        refs.append(value)
    return refs


def check_site(root: pathlib.Path) -> list[str]:
    problems: list[str] = []
    site = root / "website"
    if not site.is_dir():
        return ["缺少 website/ 目录"]

    try:
        release = parse_release_block(root)
    except ValueError as exc:
        return [str(exc)]

    pages = [
        ("website/index.html", "zh-CN", "./en/index.html"),
        ("website/en/index.html", "en", "../index.html"),
    ]
    for rel, lang, other_lang_href in pages:
        path = root / rel
        if not path.is_file():
            problems.append(f"缺少页面：{rel}")
            continue
        html = read(root, rel)
        page_dir = path.parent
        for field in ("version", "date", "apk_url", "apk_name", "sha256"):
            if release[field] not in html:
                problems.append(f"{rel}: 未包含 README 最新正式版的 {field}（{release[field]}）")
        if release["size_mb"] not in html.replace(" ", ""):
            problems.append(f"{rel}: 未包含安装包大小 {release['size_mb']}")
        if f'<html lang="{lang}">' not in html:
            problems.append(f"{rel}: html lang 不是 {lang}")
        if 'name="viewport"' not in html:
            problems.append(f"{rel}: 缺少 viewport，移动端会按桌面宽度渲染")
        if 'rel="canonical"' not in html or 'hreflang="zh-CN"' not in html or 'hreflang="en"' not in html:
            problems.append(f"{rel}: 缺少 canonical / hreflang 双向声明")
        if other_lang_href not in html:
            problems.append(f"{rel}: 缺少语言切换链接 {other_lang_href}")
        for ref in local_refs(html):
            target = (page_dir / ref.split("#", 1)[0]).resolve()
            try:
                target.relative_to(site.resolve())
            except ValueError:
                problems.append(f"{rel}: 本地引用越出 website/：{ref}")
                continue
            if not target.exists():
                problems.append(f"{rel}: 本地引用不存在：{ref}")
        if unreleased_version_claim(html, release["version"]):
            problems.append(f"{rel}: 出现未发布版本宣传（内部简称或高于 README 正式版）")
        for key in ("version", "vversion", "release_date", "version_code", "size_mb",
                    "size_bytes", "apk_name", "sha256", "summary"):
            if f'data-sync="{key}"' not in html:
                problems.append(f'{rel}: 缺少自动同步标记 data-sync="{key}"')
        for key in ("apk_url", "release_notes_url"):
            if f'data-sync-href="{key}"' not in html:
                problems.append(f'{rel}: 缺少自动同步标记 data-sync-href="{key}"')
        page_lang = "zh" if lang == "zh-CN" else "en"
        if f'data-sync-timeline="{page_lang}"' not in html:
            problems.append(f'{rel}: 缺少自动同步标记 data-sync-timeline="{page_lang}"')
        if "<!-- SYNC-TIMELINE:BEGIN -->" not in html or "<!-- SYNC-TIMELINE:END -->" not in html:
            problems.append(f"{rel}: 更新日志时间线缺少 SYNC-TIMELINE 标记")
        for key in ("softwareVersion", "datePublished", "downloadUrl"):
            if f'"{key}"' not in html:
                problems.append(f"{rel}: JSON-LD 缺少 {key}（同步脚本无法更新）")

    # 全站文本不得使用旧公开品牌名
    for path in sorted(site.rglob("*")):
        if not path.is_file() or path.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".woff", ".woff2"}:
            continue
        text = path.read_text(encoding="utf-8", errors="ignore")
        for token in LEGACY_TOKENS:
            if token in text:
                problems.append(f"{path.relative_to(root)}: 含旧公开品牌名 {token}")
        if unreleased_version_claim(text, release["version"]):
            problems.append(f"{path.relative_to(root)}: 出现未发布版本宣传（内部简称或高于 README 正式版）")

    # 更新日志里列出的每个版本都必须有正式发布说明
    for rel in ("website/index.html", "website/en/index.html"):
        path = root / rel
        if not path.is_file():
            continue
        for version in re.findall(r'class="version-tag">v(\d+\.\d+\.\d+)<', read(root, rel)):
            if not (root / "docs" / "releases" / f"{version}.md").is_file():
                problems.append(f"{rel}: 更新日志版本 v{version} 没有 docs/releases/{version}.md 正式发布说明")

    if not (site / ".nojekyll").is_file():
        problems.append("缺少 website/.nojekyll")
    not_found = site / "404.html"
    if not not_found.is_file():
        problems.append("缺少 website/404.html")
    else:
        html = not_found.read_text(encoding="utf-8")
        if "/RikkaM/" not in html:
            problems.append("website/404.html 未指向 /RikkaM/ 项目路径")

    workflow = root / ".github" / "workflows" / "pages.yml"
    if not workflow.is_file():
        problems.append("缺少 .github/workflows/pages.yml")
    else:
        yml = workflow.read_text(encoding="utf-8")
        for needle in (
            "actions/configure-pages@",
            "actions/upload-pages-artifact@",
            "actions/deploy-pages@",
            "path: website",
            "pages: write",
            "id-token: write",
            "name: github-pages",
            "scripts/check_site_consistency.py",
        ):
            if needle not in yml:
                problems.append(f"pages.yml 缺少必要配置：{needle}")
        gitignore_like = ("pull_request:", "pull_request_target:", "workflow_run:")
        for bad in gitignore_like:
            if bad in yml:
                problems.append(f"pages.yml 不应由不可信事件触发：{bad}")

    gate = root / "scripts" / "ci" / "check_workflow_permissions.py"
    if gate.is_file() and '"pages.yml"' not in gate.read_text(encoding="utf-8"):
        problems.append("check_workflow_permissions.py 未登记 pages.yml")

    # 新版本发布后必须能自动同步官网：release 同步工作流要更新页面并派发 Pages 部署
    sync_workflow = root / ".github" / "workflows" / "sync-readme.yml"
    if not sync_workflow.is_file():
        problems.append("缺少 .github/workflows/sync-readme.yml（发布后自动同步官网）")
    else:
        yml = sync_workflow.read_text(encoding="utf-8")
        for needle in ("scripts/sync_site_release.py", "website/index.html", "website/en/index.html",
                       "gh workflow run pages.yml"):
            if needle not in yml:
                problems.append(f"sync-readme.yml 缺少官网自动同步配置：{needle}")
        if not (root / "scripts" / "sync_site_release.py").is_file():
            problems.append("缺少 scripts/sync_site_release.py")

    translations = site / "assets" / "release-translations.json"
    if not translations.is_file():
        problems.append("缺少 website/assets/release-translations.json（英文摘要与要点）")
    else:
        try:
            data = json.loads(translations.read_text(encoding="utf-8"))
            if not isinstance(data, dict):
                problems.append("release-translations.json 顶层必须是对象")
        except ValueError as error:
            problems.append(f"release-translations.json 不是合法 JSON：{error}")

    total = sum(p.stat().st_size for p in site.rglob("*") if p.is_file())
    if total > MAX_SITE_BYTES:
        problems.append(f"website/ 总大小 {total} 字节超过静态托管预算 {MAX_SITE_BYTES}")

    # 页面上的版本切换必须双向可达，且英文页面不得残留中文占位
    en = root / "website/en/index.html"
    if en.is_file() and "跳到主要内容" in read(root, "website/en/index.html"):
        problems.append("website/en/index.html: 残留中文无障碍文案")

    return problems


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=str(pathlib.Path(__file__).resolve().parent.parent))
    args = parser.parse_args()
    root = pathlib.Path(args.root).resolve()
    problems = check_site(root)
    if problems:
        print("官网一致性检查失败：")
        for problem in problems:
            print(f"  - {problem}")
        return 1
    release = parse_release_block(root)
    print(f"官网一致性检查通过：最新正式版 v{release['version']}（{release['date']}），"
          f"APK {release['apk_name']}，{release['size_mb']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())