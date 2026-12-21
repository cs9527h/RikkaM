"""Verify a public update mirror against the exact signed release APK."""
import argparse
import hashlib
import json
import pathlib
import re


def verify(version, manifest, signed, downloaded, legacy_downloaded=None):
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise ValueError("expected a stable version")
    entries = manifest["releases"]
    matches = [r for r in entries if r.get("version") == version]
    if len(matches) != 1:
        raise ValueError("mirror version missing or duplicated")
    stable = [r["version"] for r in entries
              if re.fullmatch(r"\d+\.\d+\.\d+", r.get("version", ""))
              and not r.get("prerelease")]
    if not stable or max(stable, key=lambda v: tuple(map(int, v.split(".")))) != version:
        raise ValueError("mirror latest stable version mismatch")
    entry = matches[0]
    # 新版本用 RikkaM-<v>.apk；只有旧名的历史条目继续允许旧前缀，便于老版本镜像复验。
    allowed_urls = {
        f"https://8.133.167.195/updates/RikkaM-{version}.apk",
        f"https://8.133.167.195/updates/Rikkahub-M-{version}.apk",
    }
    if entry.get("tag") != f"v{version}" or entry.get("prerelease") is not False:
        raise ValueError("mirror tag or release channel mismatch")
    if entry.get("apkUrl") not in allowed_urls:
        raise ValueError("mirror APK URL mismatch")
    size = signed.stat().st_size
    digest = hashlib.sha256(signed.read_bytes()).hexdigest()
    if entry.get("apkSize") != size or entry.get("sha256") != digest:
        raise ValueError("mirror manifest size or SHA256 mismatch")
    if downloaded.stat().st_size != size or hashlib.sha256(downloaded.read_bytes()).hexdigest() != digest:
        raise ValueError("public mirror APK differs from signed APK")
    # 过渡期兼容名：镜像上的 Rikkahub-M-<v>.apk 必须与正式名同字节，供 ≤3.6.0 旧更新器下载。
    if legacy_downloaded is not None:
        if legacy_downloaded.stat().st_size != size or hashlib.sha256(legacy_downloaded.read_bytes()).hexdigest() != digest:
            raise ValueError("public mirror legacy-name APK differs from signed APK")
    return size, digest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version")
    parser.add_argument("manifest", type=pathlib.Path)
    parser.add_argument("signed", type=pathlib.Path)
    parser.add_argument("downloaded", type=pathlib.Path)
    parser.add_argument("legacy_downloaded", type=pathlib.Path, nargs="?")
    args = parser.parse_args()
    try:
        size, digest = verify(args.version, json.loads(args.manifest.read_text(encoding="utf-8")),
                              args.signed, args.downloaded, args.legacy_downloaded)
    except (OSError, ValueError, KeyError, TypeError) as exc:
        parser.exit(1, f"mirror verification failed: {exc}\n")
    print(f"mirror verified: {args.version}, {size} B, SHA256 {digest}")


if __name__ == "__main__":
    main()
