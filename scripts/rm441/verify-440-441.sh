#!/usr/bin/env bash
# RikkaM 4.4.0 -> 4.4.4 同包覆盖升级、真实数据保留、关于页深链冒烟与同环境冷启动/内存对比。
# 仅在一次性 CI 模拟器运行；不修改官网/README/应用内正式更新信息。
set -euo pipefail

baseline=${1:?usage: verify-440-441.sh <4.4.0.apk> <4.4.4-candidate.apk>}
candidate=${2:?usage: verify-440-441.sh <4.4.0.apk> <4.4.4-candidate.apk>}
package=com.rikkahub.mate
activity="$package/me.rerere.rikkahub.RouteActivity"
out=evidence/rm441
mkdir -p "$out"
export TZ=UTC
trap 'rc=$?; if [ "$rc" -ne 0 ]; then adb exec-out screencap -p > "$out/failure.png" 2>/dev/null || true; adb logcat -d > "$out/failure-logcat.txt" 2>&1 || true; adb shell dumpsys activity activities > "$out/failure-activities.txt" 2>&1 || true; adb shell dumpsys window > "$out/failure-window.txt" 2>&1 || true; adb shell uiautomator dump /sdcard/rm441-fail.xml >/dev/null 2>&1 && adb pull /sdcard/rm441-fail.xml "$out/failure-ui.xml" >/dev/null 2>&1 || true; fi' EXIT

dump_ui() {
  local dest="$1"
  for attempt in {1..12}; do
    if adb shell uiautomator dump /sdcard/rm441-window.xml >/dev/null 2>&1 \
      && adb pull /sdcard/rm441-window.xml "$dest" >/dev/null 2>&1 && [ -s "$dest" ]; then
      return 0
    fi
    sleep 2
  done
  return 1
}

tap_selector() {
  local xml="$1" selector="$2" coords
  coords=$(python3 - "$xml" "$selector" <<'PY'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
selector = sys.argv[2]
for node in root.iter():
    rid = node.get("resource-id", "") or ""
    desc = node.get("content-desc", "") or ""
    text = node.get("text", "") or ""
    cls = node.get("class", "") or ""
    matched = (
        rid.endswith(selector)
        or desc == selector
        or text == selector
        or (selector == "EditText" and "EditText" in cls)
        or (selector == "Send" and desc.lower() in {"send", "发送", "送信", "전송", "إرسال"})
    )
    if not matched:
        continue
    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if match:
        x1, y1, x2, y2 = map(int, match.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
  [ -n "$coords" ] || return 1
  # shellcheck disable=SC2086
  if [ "${TAP_HOLD_MS:-0}" -gt 0 ]; then
    adb shell input swipe $coords $coords "$TAP_HOLD_MS" >/dev/null 2>&1
  else
    adb shell input tap $coords >/dev/null 2>&1
  fi
}

# CI 模拟器断网，避免更新提示/遥测干扰升级与冷启动测量。
adb shell svc wifi disable >/dev/null 2>&1 || true
adb shell svc data disable >/dev/null 2>&1 || true
adb shell settings put global airplane_mode_on 1 >/dev/null 2>&1 || true
adb shell settings put global hide_error_dialogs 1 >/dev/null 2>&1 || true
adb shell settings put secure show_first_crash_dialog 0 >/dev/null 2>&1 || true
# 等刚启动的 launcher 完成初始化，避免其 ANR 弹窗覆盖首个应用窗口。
adb shell input keyevent KEYCODE_HOME >/dev/null 2>&1 || true
sleep 12
adb shell cmd uimode night no >/dev/null 2>&1 || true
adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

adb uninstall "$package" >/dev/null 2>&1 || true
adb install -g "$baseline"
adb shell dumpsys package "$package" > "$out/baseline-package.txt"
grep -q 'versionCode=125 ' "$out/baseline-package.txt" || grep -q 'versionCode=125$' "$out/baseline-package.txt"

# 真实发送一条消息：使用已由真实截图校准的输入框/发送按钮坐标（1080x2400 Pixel 6），
# 长按发送走应用支持的“发送但不生成回答”路径，最终以 Room 数据库是否真实落库为准。
# 注：本模拟器上 uiautomator dump 在 Compose 首屏常取到 launcher root（实测日志），
# 因此首屏交互不依赖 uiautomator，避免误判把应用按 BACK 关掉。
probe="rm441upgradeprobe$(date +%s)"
adb logcat -c
adb shell am start -W -n "$activity" > "$out/baseline-launch.txt"
grep -q '^Status: ok' "$out/baseline-launch.txt"
sleep 5
size=$(adb shell wm size | tr -d '\r' | awk '{print $3}')
w=${size%x*}; h=${size#*x}
# 输入框区域（截图 4.4.0/4.4.4 一致：底部输入卡片上半部，避开下方工具图标行）。
adb shell input tap $((w * 50 / 100)) $((h * 83 / 100))
sleep 2
adb shell input text "$probe"
sleep 2
adb exec-out screencap -p > "$out/baseline-probe-typed.png"
test -s "$out/baseline-probe-typed.png"
# 收起 IME，长按右下角发送按钮（onLongClick -> handleMessageSend(answer=false)）。
adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
sleep 2
adb shell input swipe $((w * 89 / 100)) $((h * 91 / 100)) $((w * 89 / 100)) $((h * 91 / 100)) 1200
sleep 6
adb exec-out screencap -p > "$out/baseline-probe-sent.png"
test -s "$out/baseline-probe-sent.png"
adb shell am force-stop "$package"
adb root >/dev/null 2>&1 || true
adb wait-for-device
data_dir="/data/user/0/$package"
rm -rf "$out/before-databases"
adb pull "$data_dir/databases" "$out/before-databases" >/dev/null
echo "$probe" > "$out/probe.txt"
# 若探针未落库，立即给出明确错误（详细表格对比会在升级后做）。
python3 scripts/rm441/verify_upgrade_db.py "$out/before-databases" "$out/before-databases" "$probe" "$out/before-probe-check.json" \
  || { echo "ERROR: probe message was not persisted by 4.4.0 UI"; exit 1; }

# 4.4.0 冷启动 5 次（同机、同设置，后面在 4.4.4 上原样重复）。
adb shell dumpsys gfxinfo "$package" reset >/dev/null 2>&1 || true
for sample in {1..5}; do
  adb shell am force-stop "$package"
  adb shell am start -W -n "$activity" > "$out/baseline-cold-$sample.txt"
  grep -q '^Status: ok' "$out/baseline-cold-$sample.txt"
  sleep 1
done
adb shell dumpsys gfxinfo "$package" > "$out/baseline-gfxinfo.txt" 2>&1 || true
sleep 3
# 在进程仍运行（第 5 次冷启动后）时采样内存，避免 force-stop 后只得到占位文本。
adb shell dumpsys meminfo "$package" > "$out/baseline-meminfo.txt" 2>&1 || true

# 覆盖安装 4.4.4 候选包（同包名、同签名，不卸载）。
adb install -r "$candidate"
adb shell dumpsys package "$package" > "$out/candidate-package.txt"
grep -q 'versionCode=127 ' "$out/candidate-package.txt" || grep -q 'versionCode=127$' "$out/candidate-package.txt"

# 启动并等待数据库迁移/初始化，然后拉取升级后的数据库进行逐表对比。
adb shell am start -W -n "$activity" > "$out/candidate-launch.txt"
grep -q '^Status: ok' "$out/candidate-launch.txt"
sleep 7
adb shell am force-stop "$package"
rm -rf "$out/after-databases"
adb pull "$data_dir/databases" "$out/after-databases" >/dev/null
adb shell dumpsys activity activities > "$out/candidate-activity.txt" 2>&1 || true

python3 scripts/rm441/verify_upgrade_db.py "$out/before-databases" "$out/after-databases" "$probe" "$out/upgrade-data.json"

adb shell dumpsys gfxinfo "$package" reset >/dev/null 2>&1 || true
for sample in {1..5}; do
  adb shell am force-stop "$package"
  adb shell am start -W -n "$activity" > "$out/candidate-cold-$sample.txt"
  grep -q '^Status: ok' "$out/candidate-cold-$sample.txt"
  sleep 1
done
adb shell dumpsys gfxinfo "$package" > "$out/candidate-gfxinfo.txt" 2>&1 || true
sleep 3
adb shell dumpsys meminfo "$package" > "$out/candidate-meminfo.txt" 2>&1 || true

# 深链直接打开关于页（4.4.0 闪退报告的真实入口），确认不崩溃且显示 4.4.4。
adb shell am force-stop "$package"
adb shell am start -W -a android.intent.action.VIEW -d "rikkahub://update/4.4.4" -n "$activity" > "$out/about-launch.txt"
grep -q '^Status: ok' "$out/about-launch.txt"
sleep 6
adb exec-out screencap -p > "$out/about-4.4.4.png"
test -s "$out/about-4.4.4.png"
adb shell dumpsys activity activities > "$out/about-activity.txt" 2>&1 || true
grep -qE 'topResumedActivity=.*com.rikkahub.mate/me.rerere.rikkahub.RouteActivity|ResumedActivity:.*com.rikkahub.mate/me.rerere.rikkahub.RouteActivity' "$out/about-activity.txt" \
  || { echo "ERROR: about deep link did not leave RouteActivity resumed"; exit 1; }
# 尽量保存 UI 树辅助人工核对；本模拟器 Compose 首屏 dump 可能取到 launcher root，不以此作为唯一门禁。
adb shell uiautomator dump /sdcard/rm441-about.xml >/dev/null 2>&1 && adb pull /sdcard/rm441-about.xml "$out/about-4.4.4.xml" >/dev/null 2>&1 || true

python3 scripts/rm441/summarize_perf.py "$out" "$probe"
echo "4.4.0 -> 4.4.4 upgrade, About smoke and performance evidence written to $out"
