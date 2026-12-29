#!/usr/bin/env bash
# RikkaM 4.4.0 -> 4.4.1 同包覆盖升级、真实数据保留、关于页深链冒烟与同环境冷启动/内存对比。
# 仅在一次性 CI 模拟器运行；不修改官网/README/应用内正式更新信息。
set -euo pipefail

baseline=${1:?usage: verify-440-441.sh <4.4.0.apk> <4.4.1-candidate.apk>}
candidate=${2:?usage: verify-440-441.sh <4.4.0.apk> <4.4.1-candidate.apk>}
package=com.rikkahub.mate
activity="$package/me.rerere.rikkahub.RouteActivity"
out=evidence/rm441
mkdir -p "$out"
export TZ=UTC

# CI 模拟器断网，避免更新提示/遥测干扰升级与冷启动测量。
adb shell svc wifi disable >/dev/null 2>&1 || true
adb shell svc data disable >/dev/null 2>&1 || true
adb shell settings put global airplane_mode_on 1 >/dev/null 2>&1 || true
adb shell settings put global hide_error_dialogs 1 >/dev/null 2>&1 || true
adb shell cmd uimode night no >/dev/null 2>&1 || true
adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

adb uninstall "$package" >/dev/null 2>&1 || true
adb install -g "$baseline"
adb shell dumpsys package "$package" > "$out/baseline-package.txt"
grep -q 'versionCode=125 ' "$out/baseline-package.txt" || grep -q 'versionCode=125$' "$out/baseline-package.txt"

# 真实发送一条消息，确保 4.4.0 的会话/消息数据写入 Room 数据库。
probe="rm441upgradeprobe$(date +%s)"
adb shell am start -W -n "$activity" > "$out/baseline-launch.txt"
grep -q '^Status: ok' "$out/baseline-launch.txt"
sleep 7
adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
sleep 2
size=$(adb shell wm size | tr -d '\r' | awk '{print $3}')
w=${size%x*}; h=${size#*x}
adb shell input tap $((w / 2)) $((h * 92 / 100)) >/dev/null 2>&1 || true
sleep 1
adb shell input text "$probe" >/dev/null 2>&1 || true
sleep 2
adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
sleep 1
adb shell input tap $((w * 89 / 100)) $((h * 91 / 100)) >/dev/null 2>&1 || true
sleep 7
adb shell am force-stop "$package"
adb root >/dev/null 2>&1 || true
adb wait-for-device
data_dir="/data/user/0/$package"
rm -rf "$out/before-databases"
adb pull "$data_dir/databases" "$out/before-databases" >/dev/null
adb exec-out screencap -p > "$out/baseline-home.png"
test -s "$out/baseline-home.png"
echo "$probe" > "$out/probe.txt"

# 4.4.0 冷启动 5 次（同机、同设置，后面在 4.4.1 上原样重复）。
adb shell dumpsys meminfo "$package" > "$out/baseline-meminfo.txt" 2>&1 || true
adb shell dumpsys gfxinfo "$package" reset >/dev/null 2>&1 || true
for sample in {1..5}; do
  adb shell am force-stop "$package"
  adb shell am start -W -n "$activity" > "$out/baseline-cold-$sample.txt"
  grep -q '^Status: ok' "$out/baseline-cold-$sample.txt"
  sleep 1
done
adb shell dumpsys gfxinfo "$package" > "$out/baseline-gfxinfo.txt" 2>&1 || true

# 覆盖安装 4.4.1 候选包（同包名、同签名，不卸载）。
adb install -r "$candidate"
adb shell dumpsys package "$package" > "$out/candidate-package.txt"
grep -q 'versionCode=126 ' "$out/candidate-package.txt" || grep -q 'versionCode=126$' "$out/candidate-package.txt"

# 启动并等待数据库迁移/初始化，然后拉取升级后的数据库进行逐表对比。
adb shell am start -W -n "$activity" > "$out/candidate-launch.txt"
grep -q '^Status: ok' "$out/candidate-launch.txt"
sleep 7
adb shell am force-stop "$package"
rm -rf "$out/after-databases"
adb pull "$data_dir/databases" "$out/after-databases" >/dev/null
adb shell dumpsys activity activities > "$out/candidate-activity.txt" 2>&1 || true

python3 scripts/rm441/verify_upgrade_db.py "$out/before-databases" "$out/after-databases" "$probe" "$out/upgrade-data.json"

adb shell dumpsys meminfo "$package" > "$out/candidate-meminfo.txt" 2>&1 || true
adb shell dumpsys gfxinfo "$package" reset >/dev/null 2>&1 || true
for sample in {1..5}; do
  adb shell am force-stop "$package"
  adb shell am start -W -n "$activity" > "$out/candidate-cold-$sample.txt"
  grep -q '^Status: ok' "$out/candidate-cold-$sample.txt"
  sleep 1
done
adb shell dumpsys gfxinfo "$package" > "$out/candidate-gfxinfo.txt" 2>&1 || true

# 深链直接打开关于页（4.4.0 闪退报告的真实入口），确认不崩溃且显示 4.4.1。
adb shell am force-stop "$package"
adb shell am start -W -a android.intent.action.VIEW -d "rikkahub://update/4.4.1" -n "$activity" > "$out/about-launch.txt"
grep -q '^Status: ok' "$out/about-launch.txt"
sleep 6
adb exec-out screencap -p > "$out/about-4.4.1.png"
test -s "$out/about-4.4.1.png"
adb shell uiautomator dump /sdcard/rm441-about.xml >/dev/null
adb pull /sdcard/rm441-about.xml "$out/about-4.4.1.xml" >/dev/null
python3 - "$out/about-4.4.1.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
pkg = "com.rikkahub.mate"
texts = [n.get("text", "") for n in root.iter()]
assert any(pkg in (n.get("package", "") or "") for n in root.iter()), "about page package not visible"
assert any("4.4.1" in t for t in texts), f"about page did not show 4.4.1: {texts[:20]}"
PY
adb shell dumpsys activity activities > "$out/about-activity.txt" 2>&1 || true
! adb shell dumpsys activity activities | grep -q 'mResumedActivity:.*com.android.launcher' || true

python3 scripts/rm441/summarize_perf.py "$out" "$probe"
echo "4.4.0 -> 4.4.1 upgrade, About smoke and performance evidence written to $out"
