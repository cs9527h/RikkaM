#!/usr/bin/env python3
"""RikkaM 品牌一致性门禁。

区分四类：
1. 公开品牌必须是 RikkaM（旧品牌名出现即失败，白名单历史证据与允许的字面量除外）；
2. 内部兼容标识必须保留（applicationId、包名、数据库、DataStore、authority、Intent action、OAuth scheme、
   备份字段、WorkManager unique 名、WebDavConfig 默认目录、RikkaHubApp/RikkahubTheme/RikkaHubOptions）；
3. 上游 RikkaHub 署名必须保留；
4. 历史证据文件原样保留（由 brand_whitelist.py 维护白名单）。

用法：python3 scripts/check_brand_consistency.py [--root <repo>]
"""
from __future__ import annotations

import argparse
import pathlib
import re
import subprocess
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import brand_whitelist as wl  # noqa: E402

LEGACY_TOKENS = ("Rikkahub-M", "RikkaHub-M", "RikkahubMate", "Rikkahub Mate", "RikkaHub Mate")
BINARY_SUFFIXES = {
    ".apk", ".zip", ".jar", ".aab", ".dex", ".so", ".png", ".jpg", ".jpeg", ".webp", ".gif",
    ".ttf", ".otf", ".woff", ".woff2", ".ico", ".bin", ".keystore", ".jks", ".p12", ".pdf",
}
SKIP_PREFIXES = ("app/src/main/generated/", "app/build/", "build/", ".gradle/")
ROOT_OVERRIDES: list[str] = []


def strip_allowed_literals(text: str) -> str:
    for pattern in wl.ALLOWED_LITERAL_PATTERNS:
        text = re.sub(pattern, "", text)
    return text


def public_brand_leaks(path: str, text: str) -> list[str]:
    """返回该文件里的公开旧品牌名命中（行号 + 词）；白名单文件返回空。"""
    if wl.is_whitelisted(path):
        return []
    cleaned = strip_allowed_literals(text)
    hits: list[str] = []
    for line_no, line in enumerate(cleaned.splitlines(), 1):
        for token in LEGACY_TOKENS:
            if token in line:
                hits.append(f"{path}:{line_no}: {token}")
    return hits


def load_repo_text_files(root: pathlib.Path) -> dict[str, str]:
    try:
        out = subprocess.run(
            ["git", "ls-files"], cwd=root, capture_output=True, text=True, check=True
        ).stdout
        files = [p for p in out.splitlines() if p]
    except Exception:
        files = []
        for p in root.rglob("*"):
            if p.is_file() and ".git" not in p.parts:
                files.append(str(p.relative_to(root)))
    result: dict[str, str] = {}
    for rel in files:
        if rel.startswith(SKIP_PREFIXES) or pathlib.Path(rel).suffix.lower() in BINARY_SUFFIXES:
            continue
        path = root / rel
        if not path.is_file() or path.stat().st_size > 2_000_000:
            continue
        try:
            result[rel] = path.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            continue
    return result


def read(root: pathlib.Path, rel: str) -> str:
    return (root / rel).read_text(encoding="utf-8")


def internal_compatibility_violations(root: pathlib.Path) -> list[str]:
    """内部兼容标识 / 上游署名 / 公开新名要同时满足，防止全局盲改把兼容层一起改掉。"""
    violations: list[str] = []
    checks: list[tuple[str, str, str]] = [
        ("applicationId", "app/build.gradle.kts", 'applicationId = "com.rikkahub.mate"'),
        ("namespace/包名", "app/build.gradle.kts", 'namespace = "me.rerere.rikkahub"'),
        ("DataStore 名", "app/src/main/java/me/rerere/rikkahub/data/datastore/PreferencesStore.kt", 'SETTINGS_STORE_NAME = "settings"'),
        ("WebDavConfig 默认目录", "app/src/main/java/me/rerere/rikkahub/data/datastore/Settings.kt", '"Rikkahub-M_backups"'),
        ("上游署名 README", "README.md", "github.com/rikkahub/rikkahub"),
        ("上游署名 README(AGPL 说明)", "README.md", "保留上游 RikkaHub 版权与署名"),
        ("主题样式 Theme.Rikkahub", "app/src/main/AndroidManifest.xml", "Theme.Rikkahub"),
    ]
    for label, rel, needle in checks:
        try:
            if needle not in read(root, rel):
                violations.append(f"内部兼容/署名缺失：{label}（{rel} 不含 {needle!r}）")
        except OSError:
            violations.append(f"缺少文件：{rel}")
    # 跨文件的正向约束
    db_files = list((root / "app/src/main/java").rglob("*.kt"))
    corpus = {}
    for p in db_files:
        try:
            corpus[str(p.relative_to(root))] = p.read_text(encoding="utf-8")
        except OSError:
            continue
    joined = "\n".join(corpus.values())
    for label, needle in [
        ("数据库文件名 rikka_hub.db", "rikka_hub.db"),
        ("WorkManager unique 名 rikkahub_mate_", "rikkahub_mate_"),
        ("RikkaHubApp", "RikkaHubApp"),
        ("RikkahubTheme", "RikkahubTheme"),
        ("RikkaHubOptions", "RikkaHubOptions"),
    ]:
        if needle not in joined:
            violations.append(f"内部兼容标识丢失：{label}")
    # 上游备份导入文案（基础语言资源）
    strings = read(root, "app/src/main/res/values/strings.xml")
    if "Import original RikkaHub backup" not in strings:
        violations.append("上游署名文案丢失：backup_page_import_upstream 不再提到 RikkaHub")
    up = read(root, "app/src/main/java/me/rerere/rikkahub/utils/UpdateParsing.kt")
    if 'fun apkName(version: String): String = "RikkaM-' not in up:
        violations.append("UpdateParsing.apkName 未指向 RikkaM")
    if 'fun legacyApkName(version: String): String = "Rikkahub-M-' not in up:
        violations.append("UpdateParsing.legacyApkName 过渡兼容名丢失")
    about = read(root, "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingAboutPage.kt")
    if "github.com/cs9527h/Rikkahub-M" in about or "github.com/cs9527h/RikkaM" not in about:
        violations.append("关于页仓库链接不是 RikkaM")
    return violations


def scan(root: pathlib.Path) -> list[str]:
    violations: list[str] = []
    for rel, text in load_repo_text_files(root).items():
        violations.extend(public_brand_leaks(rel, text))
    violations.extend(internal_compatibility_violations(root))
    return violations


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=pathlib.Path, default=pathlib.Path(__file__).resolve().parent.parent)
    args = parser.parse_args()
    violations = scan(args.root)
    if violations:
        print(f"品牌一致性检查失败：{len(violations)} 处", file=sys.stderr)
        for item in violations[:80]:
            print(" -", item, file=sys.stderr)
        return 1
    print("品牌一致性检查通过：公开品牌为 RikkaM，内部兼容标识与历史证据保留。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
