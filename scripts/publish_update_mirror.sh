#!/usr/bin/env bash
# 生成/更新国内备用更新源清单：把 dist 里的 APK + docs/releases/*.md 变成 manifest.json。
#
# 用法：
#   bash scripts/publish_update_mirror.sh 0.8.0                      # 只生成
#   bash scripts/publish_update_mirror.sh 0.8.0 --deploy             # 生成并上传
#   MIRROR_HOST=root@8.133.167.195 bash scripts/publish_update_mirror.sh 0.8.0 dist/x.apk --deploy
#
# 关键约束（2026-11 真实事故）：manifest 里的 apkUrl 必须和 version 对得上。
# 上一版把 0.7.0 指向了 0.6.1 的 apk，客户端因大小/哈希不符全部拒绝。
# 这里按“目录里实际存在的 APK”重建清单，大小和 SHA-256 都现算，不手写。
#
# 3.6.1 品牌迁移：新版本同时以 RikkaM-<v>.apk（正式名）和 Rikkahub-M-<v>.apk（兼容名）
# 两个名字发布。≤3.6.0 的旧更新器只认旧名，所以服务端用硬链接保证两者同 inode 同内容；
# 历史版本镜像里只有旧名文件的条目继续沿用旧名 URL。
set -euo pipefail
VERSION=${1:?usage: publish_update_mirror.sh <version> [apk] [--deploy]}
CANONICAL_NAME="RikkaM-${VERSION}.apk"
LEGACY_NAME="Rikkahub-M-${VERSION}.apk"
APK=${2:-dist/$CANONICAL_NAME}
if [[ "${2:-}" == "--deploy" ]]; then APK="dist/$CANONICAL_NAME"; fi
[[ -f "$APK" ]] || { echo "ERROR: $APK 不存在"; exit 1; }

OUT_DIR=tools/update-mirror/out
mkdir -p "$OUT_DIR"
# 同版本产物只允许幂等重发：本地已有同名文件但内容不同，说明构建产物变了，拒绝覆盖。
for existing in "$OUT_DIR/$CANONICAL_NAME" "$OUT_DIR/$LEGACY_NAME"; do
  if [[ -f "$existing" && "$APK" != "$existing" ]] && ! cmp -s "$APK" "$existing"; then
    echo "ERROR: $existing 已存在且内容不同，拒绝覆盖已生成的同版本产物"
    exit 1
  fi
done
if [[ "$APK" != "$OUT_DIR/$CANONICAL_NAME" ]]; then
  cp "$APK" "$OUT_DIR/$CANONICAL_NAME"
fi
# 兼容名与正式名必须字节一致；本地用同内容副本，远端部署用硬链接。
if [[ "$APK" != "$OUT_DIR/$LEGACY_NAME" ]]; then
  cp "$APK" "$OUT_DIR/$LEGACY_NAME"
fi
cmp "$OUT_DIR/$CANONICAL_NAME" "$OUT_DIR/$LEGACY_NAME"

# 把上一个 manifest 里已有的用户版说明保留下来，避免重建时丢失历史版本的更新日志
if [[ -f "$OUT_DIR/manifest.json" ]]; then
  cp "$OUT_DIR/manifest.json" "$OUT_DIR/manifest.previous.json"
fi

python3 - "$VERSION" "$OUT_DIR" <<'PY'
import datetime, hashlib, json, pathlib, re, sys

version, out_dir = sys.argv[1], pathlib.Path(sys.argv[2])
out = out_dir / "manifest.json"
previous = out_dir / "manifest.previous.json"
old = {}
if previous.exists():
    try:
        old = {r.get("version"): r for r in json.loads(previous.read_text(encoding="utf-8")).get("releases", [])}
    except Exception:
        old = {}

CANONICAL = re.compile(r"^RikkaM-(\d[0-9A-Za-z.+\-]*)\.apk$")
LEGACY = re.compile(r"^Rikkahub-M-(\d[0-9A-Za-z.+\-]*)\.apk$")


def sha256_of(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def sort_key(v):
    parts = v.split(".")
    nums = [int(p) if p.isdigit() else -1 for p in parts]
    while len(nums) < 4:
        nums.append(0)
    return nums


# 按版本归并新旧两个文件名：有正式名就用正式名，只有旧名的历史版本继续沿用旧名 URL。
by_version = {}
for apk in out_dir.glob("*.apk"):
    match = CANONICAL.match(apk.name)
    brand = "canonical"
    if not match:
        match = LEGACY.match(apk.name)
        brand = "legacy"
    if not match:
        continue
    v = match.group(1)
    entry = by_version.setdefault(v, {})
    if brand in entry:
        raise SystemExit(f"镜像目录里出现重复的 {brand} APK：{apk.name}")
    entry[brand] = apk

releases = []
for v in sorted(by_version, key=sort_key):
    pair = by_version[v]
    if "canonical" in pair and "legacy" in pair:
        if sha256_of(pair["canonical"]) != sha256_of(pair["legacy"]):
            raise SystemExit(f"镜像目录里 RikkaM-{v}.apk 与 Rikkahub-M-{v}.apk 内容不一致，拒绝生成清单")
    apk = pair.get("canonical") or pair["legacy"]
    notes = pathlib.Path(f"docs/releases/{v}.md")
    body = notes.read_text(encoding="utf-8") if notes.exists() else old.get(v, {}).get("body", "")
    prev = old.get(v, {})
    releases.append({
        "version": v,
        "tag": f"v{v}",
        "title": prev.get("title") or f"RikkaM {v}",
        "summary": prev.get("summary", ""),
        "body": body,
        "publishedAt": prev.get("publishedAt") or datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "prerelease": "-" in v,
        "source": "mirror",
        "apkUrl": f"https://8.133.167.195/updates/{apk.name}",
        "apkSize": apk.stat().st_size,
        "sha256": sha256_of(apk),
        "pageUrl": f"https://github.com/cs9527h/RikkaM/releases/tag/v{v}",
    })

# 自检：清单里每个条目都必须自带同名 APK（正式名或兼容名），且大小与哈希来自这个文件
for release in releases:
    name = release["apkUrl"].rsplit("/", 1)[-1]
    v = release["version"]
    if name not in (f"RikkaM-{v}.apk", f"Rikkahub-M-{v}.apk"):
        raise SystemExit(f"manifest 自检失败：{v} 指向 {name}")
    if not (out_dir / name).is_file():
        raise SystemExit(f"manifest 自检失败：缺少 {name}")

out.write_text(json.dumps({
    "format": 1,
    "updatedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "releases": releases,
}, ensure_ascii=False, indent=2), encoding="utf-8")
for release in releases:
    print(f"{release['version']:>8}  {release['apkSize']:>10}  {release['sha256'][:16]}  {release['apkUrl'].rsplit('/', 1)[-1]}")
print("manifest written:", out)
PY
rm -f "$OUT_DIR/manifest.previous.json"

cat > "$OUT_DIR/nginx-updates.conf" <<'NGINX'
# 追加到现有 server{} 块；不影响备份网关的 location /。
location /updates/ {
    alias /var/www/updates/;
    types { application/vnd.android.package-archive apk; }
    add_header Cache-Control "public, max-age=300";
    autoindex off;
}
NGINX

if [[ "${3:-}" == "--deploy" || "${2:-}" == "--deploy" ]]; then
  HOST=${MIRROR_HOST:-root@8.133.167.195}
  APK_NAME="$CANONICAL_NAME"
  LOCAL_SHA=$(sha256sum "$OUT_DIR/$APK_NAME" | cut -d' ' -f1)
  LOCAL_SIZE=$(stat -c%s "$OUT_DIR/$APK_NAME")
  echo "本地产物：$APK_NAME  ${LOCAL_SIZE} B  sha256=${LOCAL_SHA}（另发兼容名 $LEGACY_NAME）"

  # 2026-12-15 发布 3.1.0 时远程调用曾在 runner 上静默挂起 25 分钟；所有 ssh/scp 都加硬超时，
  # 超时按失败处理，已上传的临时文件不动，由下一次重试覆盖。
  timeout 60 ssh "$HOST" 'mkdir -p /var/www/updates/notes'
  # 用户版说明（新增/优化/修复/其他）放进 notes/，服务端重建清单时按版本取用
  python3 - "$VERSION" > "$OUT_DIR/notes-$VERSION.md" <<'PYNOTES'
import json, sys, pathlib
version = sys.argv[1]
data = json.loads(pathlib.Path("app/src/main/assets/updates.json").read_text(encoding="utf-8"))
body = next((r.get("body", "") for r in data["releases"] if r.get("version") == version), "")
sys.stdout.write(body)
PYNOTES

  # 1) 先传到临时名（同一文件系统的隐藏文件），校验通过后才原子 mv 到正式名。
  #    直接 scp 覆盖正式路径会有"下载到半个包"的窗口，也会在失败时留下坏包。
  INCOMING=".incoming-${APK_NAME}"
  timeout 300 scp "$OUT_DIR/$APK_NAME" "$HOST:/var/www/updates/$INCOMING"

  timeout 120 ssh "$HOST" "bash -s -- '$INCOMING' '$APK_NAME' '$LEGACY_NAME' '$LOCAL_SHA' '$LOCAL_SIZE' '$VERSION'" <<'PYREMOTE'
set -euo pipefail
INCOMING="$1"; FINAL="$2"; LEGACY="$3"; EXPECT="$4"; EXPECT_SIZE="$5"; VERSION="$6"
cd /var/www/updates
[ -f "$INCOMING" ] || { echo "ERROR: 临时 APK 不存在"; exit 1; }
ACTUAL=$(sha256sum "$INCOMING" | cut -d' ' -f1)
ACTUAL_SIZE=$(stat -c%s "$INCOMING")
if [ "$ACTUAL" != "$EXPECT" ] || [ "$ACTUAL_SIZE" != "$EXPECT_SIZE" ]; then
  rm -f "$INCOMING"
  echo "ERROR: 传输后校验不符 expected $EXPECT_SIZE/$EXPECT actual $ACTUAL_SIZE/$ACTUAL"
  exit 1
fi
if [ -f "$FINAL" ]; then
  EXISTING=$(sha256sum "$FINAL" | cut -d' ' -f1)
  if [ "$EXISTING" = "$ACTUAL" ]; then
    # 同一版本、同一内容：幂等重发，不产生新写入
    rm -f "$INCOMING"
    echo "already-present: $FINAL $EXISTING"
  else
    rm -f "$INCOMING"
    echo "ERROR: $VERSION 已存在且内容不同（已有 ${EXISTING:0:16}，本次 ${ACTUAL:0:16}）——拒绝覆盖已发布的同版本产物"
    exit 1
  fi
else
  chmod 644 "$INCOMING"
  mv -f "$INCOMING" "$FINAL"   # 同目录 rename，原子
  echo "uploaded: $FINAL $ACTUAL"
fi
# 兼容旧更新器的旧文件名：与正式名必须同 inode 同内容（硬链接，不占双倍空间）
if [ -f "$LEGACY" ]; then
  LEGACY_SHA=$(sha256sum "$LEGACY" | cut -d' ' -f1)
  if [ "$LEGACY_SHA" != "$ACTUAL" ]; then
    echo "ERROR: 兼容名 $LEGACY 已存在且内容不同（已有 ${LEGACY_SHA:0:16}，本次 ${ACTUAL:0:16}）——拒绝覆盖"
    exit 1
  fi
  if [ "$(stat -c%i "$FINAL")" != "$(stat -c%i "$LEGACY")" ]; then
    ln -f "$FINAL" "$LEGACY"
    echo "legacy-relinked: $LEGACY -> $FINAL"
  else
    echo "legacy-present: $LEGACY $LEGACY_SHA"
  fi
else
  ln "$FINAL" "$LEGACY"
  echo "legacy-linked: $LEGACY -> $FINAL"
fi
PYREMOTE

  # 2) 说明文件同样"同版本同内容才接受"，避免镜像更新日志和 GitHub 悄悄分叉。
  #    放在 APK 通过之后上传，APK 被拒时不会在服务器留下任何临时文件。
  NOTES_IN=".incoming-notes-$VERSION.md"
  timeout 120 scp "$OUT_DIR/notes-$VERSION.md" "$HOST:/var/www/updates/$NOTES_IN"
  timeout 120 ssh "$HOST" "bash -s -- '$NOTES_IN' 'notes/$VERSION.md'" <<'PYREMOTE'
set -euo pipefail
cd /var/www/updates
IN="$1"; OUT="$2"
if [ -f "$OUT" ] && ! cmp -s "$IN" "$OUT"; then
  rm -f "$IN"
  echo "ERROR: $OUT 已存在且内容不同，拒绝覆盖"
  exit 1
fi
mv -f "$IN" "$OUT" && chmod 644 "$OUT"
echo "notes: $OUT"
PYREMOTE

  # 3) 远端重建清单用独立脚本文件，避免 heredoc 经 ssh 传输时被去引号
  cat > "$OUT_DIR/rebuild-manifest.py" <<'PYREMOTE'
import datetime, hashlib, json, os, pathlib, re, tempfile

base = pathlib.Path('/var/www/updates')
manifest_path = base / 'manifest.json'
old = {}
if manifest_path.exists():
    try:
        old = {r.get('version'): r for r in json.loads(manifest_path.read_text(encoding='utf-8')).get('releases', [])}
    except Exception:
        old = {}

CANONICAL = re.compile(r'^RikkaM-(\d[0-9A-Za-z.+\-]*)\.apk$')
LEGACY = re.compile(r'^Rikkahub-M-(\d[0-9A-Za-z.+\-]*)\.apk$')


def sha256_of(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def sort_key(v):
    parts = v.split('.')
    nums = [int(p) if p.isdigit() else -1 for p in parts]
    while len(nums) < 4:
        nums.append(0)
    return nums


by_version = {}
for apk in base.glob('*.apk'):
    match = CANONICAL.match(apk.name)
    brand = 'canonical'
    if not match:
        match = LEGACY.match(apk.name)
        brand = 'legacy'
    if not match:
        continue
    v = match.group(1)
    entry = by_version.setdefault(v, {})
    if brand in entry:
        raise SystemExit(f'manifest 自检失败：重复的 {brand} APK {apk.name}')
    entry[brand] = apk

releases = []
for v in sorted(by_version, key=sort_key):
    pair = by_version[v]
    if 'canonical' in pair and 'legacy' in pair:
        if sha256_of(pair['canonical']) != sha256_of(pair['legacy']):
            raise SystemExit(f'manifest 自检失败：RikkaM-{v}.apk 与 Rikkahub-M-{v}.apk 内容不一致')
    apk = pair.get('canonical') or pair['legacy']
    notes = base / 'notes' / f'{v}.md'
    prev = old.get(v, {})
    body = notes.read_text(encoding='utf-8') if notes.exists() else prev.get('body', '')
    releases.append({
        'version': v,
        'tag': f'v{v}',
        'title': prev.get('title') or f'RikkaM {v}',
        'summary': prev.get('summary', ''),
        'body': body,
        'publishedAt': prev.get('publishedAt') or datetime.datetime.fromtimestamp(
            apk.stat().st_mtime, datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'),
        'prerelease': '-' in v,
        'source': 'mirror',
        'apkUrl': f'https://8.133.167.195/updates/{apk.name}',
        'apkSize': apk.stat().st_size,
        'sha256': sha256_of(apk),
        'pageUrl': f'https://github.com/cs9527h/RikkaM/releases/tag/v{v}',
    })

for release in releases:
    v = release['version']
    name = release['apkUrl'].rsplit('/', 1)[-1]
    if name not in (f'RikkaM-{v}.apk', f'Rikkahub-M-{v}.apk'):
        raise SystemExit(f"manifest 自检失败：{v} 指向 {name}")
    if not (base / name).is_file():
        raise SystemExit(f'manifest 自检失败：缺少 {name}')
    if name == f'RikkaM-{v}.apk':
        legacy = base / f'Rikkahub-M-{v}.apk'
        if legacy.is_file() and sha256_of(legacy) != release['sha256']:
            raise SystemExit(f'manifest 自检失败：{v} 的兼容名文件内容不一致')

payload = json.dumps({
    'format': 1,
    'updatedAt': datetime.datetime.now(datetime.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'),
    'releases': releases,
}, ensure_ascii=False, indent=2)
# 原子替换：nginx 只可能读到旧清单或新清单，不会读到半截 JSON
fd, tmp = tempfile.mkstemp(dir=str(base), prefix='.manifest-', suffix='.json')
with os.fdopen(fd, 'w', encoding='utf-8') as handle:
    handle.write(payload)
    handle.flush()
    os.fsync(handle.fileno())
os.chmod(tmp, 0o644)
os.replace(tmp, manifest_path)
latest = releases[-1] if releases else {}
print('deployed latest:', latest.get('version'), latest.get('apkSize'), str(latest.get('sha256'))[:16])
PYREMOTE
  timeout 120 scp "$OUT_DIR/rebuild-manifest.py" "$HOST:/tmp/rebuild-manifest.py"
  timeout 180 ssh "$HOST" "python3 /tmp/rebuild-manifest.py && chown www-data:www-data /var/www/updates/manifest.json && chmod 644 /var/www/updates/manifest.json"

  # 4) 把这次发布登记到统计服务，否则新版本客户端的 ping 会被"未登记版本"闸门丢弃
  #    （#817）。令牌只从服务器自己的 .env 读，不进日志、不进仓库。
  if [[ "$VERSION" != *-* ]]; then
    PUBLISHED_AT=$(date -u +%Y-%m-%dT%H:%M:%SZ)
    timeout 120 ssh "$HOST" "set -e; TOKEN=\$(sed -n 's/^TELEMETRY_ADMIN_TOKEN=//p' /opt/rm-telemetry/.env); \
      test -n \"\$TOKEN\" || { echo 'ERROR: 服务器 .env 缺 TELEMETRY_ADMIN_TOKEN'; exit 1; }; \
      curl --fail --silent --show-error --retry 3 -o /dev/null -w 'release-registered %{http_code}\n' \
        -X POST http://127.0.0.1:18080/admin/api/releases \
        -H \"Authorization: Bearer \$TOKEN\" -H 'Content-Type: application/json' \
        -d '{\"version\":\"$VERSION\",\"released_at\":\"$PUBLISHED_AT\"}'"
  fi

  echo "已上传到 $HOST:/var/www/updates 并重建 manifest。"
else
  echo "生成完毕，未部署。部署：bash scripts/publish_update_mirror.sh $VERSION dist/$CANONICAL_NAME --deploy"
fi