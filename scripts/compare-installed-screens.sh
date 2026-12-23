#!/usr/bin/env bash
# Installs the shipped 0.2.4 build and the candidate build on the same emulator,
# captures both app windows plus cold-start timings, and leaves evidence for review.
# Signed mode additionally verifies same-package data preservation; preview is comparison only.
set -euo pipefail
# CI 模拟器绝不能污染生产统计：起飞前断网，应用启动时的 ping 会自然失败。
adb shell svc wifi disable >/dev/null 2>&1 || true
adb shell svc data disable >/dev/null 2>&1 || true
adb shell settings put global airplane_mode_on 1 >/dev/null 2>&1 || true
adb shell am broadcast -a android.intent.action.AIRPLANE_MODE --ez state true >/dev/null 2>&1 || true
mode=${1:-preview}
case "$mode" in
  preview) candidate_dir=candidate; candidate_package=com.rikkahub.mate.debug ;;
  signed) candidate_dir=dist; candidate_package=com.rikkahub.mate ;;
  *) echo "ERROR: expected preview or signed mode"; exit 2 ;;
esac
mkdir -p evidence
# Emulator system ANR/crash dialogs steal focus and hide the app window from uiautomator.
adb shell settings put global hide_error_dialogs 1 >/dev/null 2>&1 || true

capture() {
  local package=$1 label=$2 theme
  for theme in no yes; do
    adb shell cmd uimode night "$theme" >/dev/null 2>&1 || true
    adb shell am force-stop "$package" >/dev/null 2>&1 || true
    adb shell am start -W -n "$package/me.rerere.rikkahub.RouteActivity" > "evidence/$label-$theme-start.txt" 2>&1 || return 1
    grep -q '^Status: ok' "evidence/$label-$theme-start.txt" || { echo "ERROR: $label failed to start"; return 1; }
    # uiautomator can return a stale dump; retry until the app's own window shows up.
    local ready=0
    for attempt in {1..15}; do
      adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || { sleep 2; continue; }
      adb pull /sdcard/window.xml "evidence/$label-$theme.xml" >/dev/null 2>&1 || { sleep 2; continue; }
      if grep -Fq "package=\"$package\"" "evidence/$label-$theme.xml"; then ready=1; break; fi
      # A system dialog (launcher ANR) may cover the app; the activity is still resumed.
      if adb shell dumpsys window 2>/dev/null | grep -Fq "mCurrentFocus=.*$package/"; then ready=1; break; fi
      # 慢速 runner 上旧版冷启动会弹系统 ANR 对话框，它抢焦点、挡住应用窗口。
      # 点掉「等待」再重试；只是让采集不被系统弹窗挡住，判定标准不变。
      if grep -Fq 'aerr_wait' "evidence/$label-$theme.xml"; then
        tap=$(python3 -c '
import re, sys, xml.etree.ElementTree as ET
for node in ET.parse(sys.argv[1]).iter():
    if node.get("resource-id") == "android:id/aerr_wait":
        match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if match:
            x1, y1, x2, y2 = map(int, match.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
' "evidence/$label-$theme.xml" 2>/dev/null || true)
        if [ -n "${tap:-}" ]; then
          # shellcheck disable=SC2086
          adb shell input tap $tap >/dev/null 2>&1 || true
          sleep 3
          continue
        fi
      fi
      sleep 2
    done
    adb exec-out screencap -p > "evidence/$label-$theme.png"
    test -s "evidence/$label-$theme.png"
    adb shell dumpsys activity activities > "evidence/$label-$theme-activity.txt" 2>&1 || true
    # Retain timing and UI geometry without exporting arbitrary log messages or UI text.
    python3 - "evidence/$label-$theme.xml" <<'PY'
import pathlib, sys, xml.etree.ElementTree as ET
path = pathlib.Path(sys.argv[1])
if path.exists():
    raw = path.read_bytes()
    path.unlink()
    tree = ET.fromstring(raw)
    for node in tree.iter():
        for key in ("text", "content-desc", "hint"):
            node.attrib.pop(key, None)
    ET.ElementTree(tree).write(path, encoding="utf-8")
PY
    if [ "$ready" -ne 1 ]; then
      echo "ERROR: $label($theme) window not confirmed; see startup evidence"
      return 1
    fi
  done
  for sample in {1..5}; do
    adb shell am force-stop "$package" >/dev/null 2>&1 || true
    adb shell am start -W -n "$package/me.rerere.rikkahub.RouteActivity" > "evidence/$label-cold-$sample.txt" 2>&1 || return 1
    grep -q '^Status: ok' "evidence/$label-cold-$sample.txt" || { echo "ERROR: $label cold start failed"; return 1; }
    sleep 1
  done
}

shopt -s nullglob
apks=("$candidate_dir"/*.apk)
candidate_apk=""
if [ "${#apks[@]}" -eq 1 ]; then
  candidate_apk="${apks[0]}"
elif [ "${#apks[@]}" -eq 2 ]; then
  # 3.6.1 过渡期同时发布正式名与旧更新器兼容名；两者必须同字节，升级验证安装正式名。
  canonical_apk=""
  legacy_apk=""
  for apk in "${apks[@]}"; do
    case "$(basename "$apk")" in
      RikkaM-*.apk) canonical_apk="$apk" ;;
      Rikkahub-M-*.apk) legacy_apk="$apk" ;;
    esac
  done
  if [ -n "$canonical_apk" ] && [ -n "$legacy_apk" ] && cmp -s "$canonical_apk" "$legacy_apk"; then
    candidate_apk="$canonical_apk"
  fi
fi
if [ -z "$candidate_apk" ]; then
  echo "ERROR: expected one candidate apk in $candidate_dir (or byte-identical RikkaM/Rikkahub-M pair), found ${#apks[@]}"
  exit 1
fi
test -s baseline.apk || { echo "ERROR: pinned baseline APK is missing"; exit 1; }
collect_perf() {
  local package=$1 label=$2
  # RM3-114 同机模拟器基线：冷启动已由 capture() 采集 5 次；这里补充内存、渲染帧统计与 swipe 交互帧。
  adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
  adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
  adb shell dumpsys meminfo "$package" > "evidence/$label-meminfo.txt" 2>&1 || true
  adb shell dumpsys gfxinfo "$package" reset >/dev/null 2>&1 || true
  for _step in {1..4}; do
    adb shell input swipe 540 1500 540 500 180 >/dev/null 2>&1 || true
    sleep 1
    adb shell input swipe 540 500 540 1500 180 >/dev/null 2>&1 || true
    sleep 1
  done
  adb shell dumpsys gfxinfo "$package" > "evidence/$label-gfxinfo.txt" 2>&1 || true
}

adb install -g baseline.apk || { echo "baseline install failed"; exit 1; }
capture com.rikkahub.mate baseline
collect_perf com.rikkahub.mate baseline
if [ "$mode" = signed ]; then
  python3 scripts/upgrade_data_contract.py prepare
else
  echo "PREVIEW_COMPARE_ONLY: different package; this is NOT an in-place upgrade test"
fi
adb install -r "$candidate_apk" || { echo "candidate install failed"; exit 1; }
capture "$candidate_package" candidate
collect_perf "$candidate_package" candidate
if [ "$mode" = signed ]; then
  # 版本号从构建脚本读取，避免每次改版本都要手改这里的常量。
  expected_code=$(sed -n 's/.*versionCode *= *\([0-9][0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
  test -n "$expected_code" || { echo "ERROR: cannot read versionCode from app/build.gradle.kts"; exit 1; }
  echo "expected version code: $expected_code"
  python3 scripts/upgrade_data_contract.py verify --version-code "$expected_code"
fi
echo "evidence written to $(pwd)/evidence"

python3 - <<'PY'
import pathlib, re, statistics
for label in ("baseline", "candidate"):
    values = []
    for path in sorted(pathlib.Path("evidence").glob(label + "-cold-*.txt")):
        match = re.search(r"^TotalTime:\s*(\d+)", path.read_text(), re.M)
        if match:
            values.append(int(match.group(1)))
    if len(values) != 5 or any(value <= 0 for value in values):
        raise SystemExit(label + " lacks five valid cold-start measurements")
    print(label, "cold start TotalTime ms", values, "median", statistics.median(values))
PY

python3 - <<'METRICS'
import json, pathlib, re, statistics
summary = {"note": "API35 x86_64 模拟器同机基线；仅数值指标，不含界面文本；真机/耗电分布仍未验收", "device": {}}
labels = ("baseline", "candidate")
def parse_cold(label):
    values = []
    for path in sorted(pathlib.Path("evidence").glob(label + "-cold-*.txt")):
        m = re.search(r"^TotalTime:\s*(\d+)", path.read_text(), re.M)
        if m: values.append(int(m.group(1)))
    return values
def parse_meminfo(label):
    p = pathlib.Path(f"evidence/{label}-meminfo.txt")
    if not p.exists(): return {}
    t = p.read_text(errors="ignore")
    out = {}
    m = re.search(r"TOTAL\s+PSS:\s*(\d+)", t)
    if not m:
        m = re.search(r"^\s*TOTAL\s+(\d+)", t, re.M)
    if not m:
        m = re.search(r"Total PSS by process:.*?\n.*?\s(\d+)\s+KB:", t, re.S)
    if m: out["total_pss_kb"] = int(m.group(1))
    mj = re.search(r"Java Heap:\s*(\d+)", t)
    if mj: out["java_heap_kb"] = int(mj.group(1))
    mn = re.search(r"Native Heap:\s*(\d+)", t)
    if mn: out["native_heap_kb"] = int(mn.group(1))
    return out
def parse_gfxinfo(label):
    p = pathlib.Path(f"evidence/{label}-gfxinfo.txt")
    if not p.exists(): return {}
    t = p.read_text(errors="ignore")
    out = {}
    m = re.search(r"Total frames rendered:\s*(\d+)", t)
    if m: out["total_frames_rendered"] = int(m.group(1))
    m = re.search(r"Janky frames:\s*(\d+)", t)
    if m: out["janky_frames"] = int(m.group(1))
    for key, pattern in (("p50_ms", r"50th percentile:\s*(\d+)"), ("p90_ms", r"90th percentile:\s*(\d+)"), ("p95_ms", r"95th percentile:\s*(\d+)"), ("p99_ms", r"99th percentile:\s*(\d+)")):
        m = re.search(pattern, t)
        if m: out[key] = int(m.group(1))
    return out
for label in labels:
    cold = parse_cold(label)
    summary[label] = {
        "cold_start_ms": cold,
        "cold_start_median_ms": statistics.median(cold) if cold else None,
        "memory": parse_meminfo(label),
        "render_frames": parse_gfxinfo(label),
    }
out = pathlib.Path("evidence/perf-summary.json")
out.write_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n")
print("perf summary written to", out)
METRICS
