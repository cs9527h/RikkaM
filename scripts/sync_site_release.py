#!/usr/bin/env python3
"""把最新正式 Release 同步进官网静态页面（website/）。

官网有两类内容：
  1. 机器可更新字段：通过 `data-sync="…"`（文本）、`data-sync-href="…"`（链接）、
     JSON-LD 与 `SYNC-TIMELINE` 标记定位，发布正式版时自动改版本号、日期、APK 文件名/大小/
     SHA-256/下载链接、versionCode、摘要与更新日志首条；
  2. 稳定内容：功能、截图、隐私、页脚等不随版本变化。

只认已发布的正式版（通过 sync_readme_release.latest_stable 过滤 draft/prerelease 并校验 APK 与
SHA256SUMS 资产）；任何 API/资产失败都保持现有内容不变。英文摘要与要点优先读取
website/assets/release-translations.json，缺失时退回通用英文说明，保证自动同步不依赖手工翻译。
"""
from __future__ import annotations

import argparse
import html
import json
import os
import re
import sys
import textwrap
import urllib.error
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from sync_readme_release import bundled_note, latest_stable, sha256_for, size_label  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
PAGES = (("website/index.html", "zh"), ("website/en/index.html", "en"))
TRANSLATIONS = "website/assets/release-translations.json"
RELEASE_NOTES_BASE = "https://github.com/cs9527h/RikkaM/releases/tag"
REQUIRED_TEXT_KEYS = (
    "version", "vversion", "release_date", "version_code",
    "size_mb", "size_bytes", "apk_name", "sha256", "summary",
)
REQUIRED_HREF_KEYS = ("apk_url", "release_notes_url")
TIMELINE_MARK = re.compile(r"(<!-- SYNC-TIMELINE:BEGIN -->)(.*?)(<!-- SYNC-TIMELINE:END -->)", re.S)
ARTICLE_RE = re.compile(r'<article class="release[^"]*">.*?</article>', re.S)


def load_translations(root: Path) -> dict:
    path = root / TRANSLATIONS
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        if path.exists():
            print(f"读取 {TRANSLATIONS} 失败，英文页面使用自动兜底文案：{error}", file=sys.stderr)
        return {}
    return data if isinstance(data, dict) else {}


def read_version_code(root: Path) -> tuple[int, str]:
    """从 app/build.gradle.kts 读取 versionCode / versionName。"""
    text = (root / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    code = re.search(r"versionCode\s*=\s*(\d+)", text)
    name = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    if not code or not name:
        raise ValueError("app/build.gradle.kts 缺少 versionCode/versionName")
    return int(code.group(1)), name.group(1)


def clean_markdown(text: str) -> str:
    return re.sub(r"\s+", " ", text.replace("**", "").replace("`", "")).strip()


def markdown_bullets(text: str, limit: int = 4) -> list[str]:
    items: list[str] = []
    for raw in text.splitlines():
        line = raw.strip()
        if line.startswith(("- ", "* ")):
            item = clean_markdown(line[2:])
            if item and item not in items:
                items.append(item)
        if len(items) >= limit:
            break
    return items


def strip_summary_prefix(summary: str, version: str) -> str:
    summary = summary.strip()
    for prefix in (f"{version}：", f"{version}:"):
        if summary.startswith(prefix):
            summary = summary[len(prefix):].strip()
    return summary


def release_summary_zh(root: Path, release: dict, version: str, published: str, bullets: list[str]) -> str:
    note = bundled_note(version, root) or {}
    summary = strip_summary_prefix(note.get("summary") or "", version)
    if not summary and bullets:
        summary = bullets[0]
    if not summary:
        summary = f"{version} 正式版已发布，详见完整更新日志。"
    return summary


def release_bullets_zh(root: Path, release: dict, version: str, published: str, limit: int = 4) -> list[str]:
    note = bundled_note(version, root) or {}
    items = markdown_bullets(note.get("body") or "", limit)
    if not items:
        notes = root / "docs" / "releases" / f"{version}.md"
        if notes.is_file():
            items = markdown_bullets(notes.read_text(encoding="utf-8"), limit)
    if not items:
        items = markdown_bullets(release.get("body") or "", limit)
    return items or [f"v{version} 已于 {published} 正式发布，详见完整更新日志。"]


def release_summary_en(translations: dict, version: str, published: str) -> str:
    entry = translations.get(version)
    if isinstance(entry, dict):
        summary = str(entry.get("summary") or "").strip()
        if summary:
            return summary
    return f"Stable release published on {published}. See the release notes for details."


def release_bullets_en(translations: dict, version: str, published: str, limit: int = 4) -> list[str]:
    entry = translations.get(version)
    if isinstance(entry, dict):
        highlights = [str(item).strip() for item in entry.get("highlights") or [] if str(item).strip()]
        if highlights:
            return highlights[:limit]
    return [f"Stable release v{version} published on {published}. See the release notes for details."]


def set_text(page: str, text: str, key: str, value: str) -> tuple[str, int]:
    pattern = re.compile(
        r'(<([A-Za-z][A-Za-z0-9]*)\b[^>]*\bdata-sync="' + re.escape(key) + r'"[^>]*>)(.*?)(</\2>)',
        re.S,
    )
    escaped = html.escape(value, quote=False)
    return pattern.subn(lambda m: m.group(1) + escaped + m.group(4), text)


def set_href(page: str, text: str, key: str, url: str) -> tuple[str, int]:
    pattern = re.compile(r'<[A-Za-z][A-Za-z0-9]*\b[^>]*\bdata-sync-href="' + re.escape(key) + r'"[^>]*>')
    count = 0

    def replace(match: re.Match) -> str:
        nonlocal count
        tag = match.group(0)
        if 'href="' not in tag:
            raise ValueError(f"{page}: data-sync-href=\"{key}\" 所在标签缺少 href")
        count += 1
        return re.sub(r'\bhref="[^"]*"', f'href="{html.escape(url, quote=True)}"', tag, count=1)

    return pattern.sub(replace, text), count


def set_jsonld(page: str, text: str, version: str, published: str, apk_url: str) -> tuple[str, int]:
    blocks = list(re.finditer(r'(<script type="application/ld\+json">)(.*?)(</script>)', text, re.S))
    if len(blocks) != 1:
        raise ValueError(f"{page}: 期望 1 个 JSON-LD 块，实际 {len(blocks)}")
    block = blocks[0]
    payload = block.group(2)
    for key, value in (
        ("softwareVersion", version),
        ("datePublished", published),
        ("downloadUrl", apk_url),
    ):
        payload, count = re.subn(
            r'("' + key + r'"\s*:\s*")[^"]*(")',
            lambda m, v=value: m.group(1) + v.replace('"', '\\"') + m.group(2),
            payload,
            count=1,
        )
        if count != 1:
            raise ValueError(f"{page}: JSON-LD 缺少 {key}")
    return text[:block.start(2)] + payload + text[block.end(2):], 1


def strip_latest_marker(article: str) -> str:
    article = re.sub(r'class="release release-latest reveal"', 'class="release reveal"', article, count=1)
    article = re.sub(r'\n[ \t]*<span class="badge-latest">[^<]*</span>', "", article, count=1)
    return article


def new_article(lang: str, version: str, published: str, highlights: list[str]) -> str:
    badge = "最新正式版" if lang == "zh" else "Latest stable"
    items = "\n".join(
        f"    <li>{html.escape(item, quote=False)}</li>" for item in highlights
    )
    return (
        '<article class="release release-latest reveal">\n'
        '  <div class="release-head">\n'
        f'    <span class="version-tag">v{version}</span>\n'
        f'    <span class="badge-latest">{badge}</span>\n'
        f'    <span class="release-date">{published}</span>\n'
        '  </div>\n'
        '  <ul>\n'
        f'{items}\n'
        '  </ul>\n'
        '</article>'
    )


def normalize_article(article: str) -> str:
    lines = textwrap.dedent(article.strip("\n")).splitlines()
    return "\n".join(("          " + line) if line.strip() else line for line in lines)


def sync_timeline(page: str, text: str, lang: str, version: str, published: str,
                  highlights: list[str], max_items: int) -> tuple[str, int]:
    matches = list(TIMELINE_MARK.finditer(text))
    if len(matches) != 1:
        raise ValueError(f"{page}: 期望 1 个 SYNC-TIMELINE 标记，实际 {len(matches)}")
    marker = matches[0]
    body = marker.group(2)
    articles = ARTICLE_RE.findall(body)
    if not articles:
        raise ValueError(f"{page}: 更新日志时间线为空")
    if f'<span class="version-tag">v{version}</span>' in body:
        return text, 0
    old = [normalize_article(strip_latest_marker(article)) for article in articles]
    fresh = normalize_article(new_article(lang, version, published, highlights))
    rendered = "\n" + "\n".join([fresh, *old][:max_items]) + "\n          "
    return text[:marker.start(2)] + rendered + text[marker.end(2):], 1


def sync_page(root: Path, page: str, lang: str, release: dict, sha: str, version_code: int,
              translations: dict) -> tuple[str, bool]:
    path = root / page
    original = path.read_text(encoding="utf-8")
    text = original
    version = release["tag_name"].lstrip("v")
    published = (release.get("published_at") or "")[:10]
    apk_name = release["_apk"]
    apk_url = release["_apk_url"]
    size_bytes = int(release["_apk_size"])
    if lang == "zh":
        bullets = release_bullets_zh(root, release, version, published)
        summary = release_summary_zh(root, release, version, published, bullets)
    else:
        bullets = release_bullets_en(translations, version, published)
        summary = release_summary_en(translations, version, published)
    values = {
        "version": version,
        "vversion": f"v{version}",
        "release_date": published,
        "version_code": str(version_code),
        "size_mb": size_label(size_bytes),
        "size_bytes": f"{size_bytes:,}",
        "apk_name": apk_name,
        "sha256": sha,
        "summary": summary,
    }
    for key in REQUIRED_TEXT_KEYS:
        text, count = set_text(page, text, key, values[key])
        if count == 0:
            raise ValueError(f'{page}: 缺少同步标记 data-sync="{key}"')
    for key, url in (("apk_url", apk_url), ("release_notes_url", f"{RELEASE_NOTES_BASE}/v{version}")):
        text, count = set_href(page, text, key, url)
        if count == 0:
            raise ValueError(f'{page}: 缺少同步标记 data-sync-href="{key}"')
    text, _ = set_jsonld(page, text, version, published, apk_url)

    timeline_open = re.search(r'<div class="timeline"([^>]*)>', text)
    if not timeline_open:
        raise ValueError(f"{page}: 缺少 timeline 容器")
    attrs = timeline_open.group(1)
    if f'data-sync-timeline="{lang}"' not in attrs:
        raise ValueError(f'{page}: timeline 缺少 data-sync-timeline="{lang}"')
    max_match = re.search(r'data-sync-max="(\d+)"', attrs)
    max_items = int(max_match.group(1)) if max_match else 8
    text, _ = sync_timeline(page, text, lang, version, published, bullets, max_items)

    if text == original:
        return text, False
    path.write_text(text, encoding="utf-8")
    return text, True


def sync_site(root: Path, release: dict, sha: str) -> list[str]:
    """按 Release 数据更新中英文页面，返回有变更的相对路径列表。"""
    version = release["tag_name"].lstrip("v")
    code, gradle_name = read_version_code(root)
    if gradle_name != version:
        raise ValueError(f"app/build.gradle.kts versionName={gradle_name} 与最新正式版 {version} 不一致")
    translations = load_translations(root)
    changed: list[str] = []
    for page, lang in PAGES:
        _, page_changed = sync_page(root, page, lang, release, sha, code, translations)
        if page_changed:
            changed.append(page)
    return changed


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", default=str(ROOT))
    args = parser.parse_args()
    root = Path(args.root).resolve()
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    repo = os.environ.get("GITHUB_REPOSITORY", "cs9527h/RikkaM")
    if not token:
        print("缺少 GH_TOKEN，保留官网现有内容")
        return 0
    try:
        release = latest_stable(repo, token)
        if release is None:
            print("没有找到含 APK 的正式 Release，保留官网现有内容")
            return 0
        sha = sha256_for(release, repo, token)
        if not sha:
            print("SHA256SUMS 无法核对 APK 哈希，保留官网现有内容", file=sys.stderr)
            return 0
        changed = sync_site(root, release, sha)
    except (urllib.error.URLError, TimeoutError, ValueError, OSError) as error:
        print(f"同步官网失败：{error}", file=sys.stderr)
        return 1
    print("website updated: " + (", ".join(changed) if changed else "none"))
    return 0


if __name__ == "__main__":
    sys.exit(main())