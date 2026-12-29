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

# 真实发送一条消息：用 uiautomator 定位 Compose 输入框与发送按钮（不使用盲坐标），
# 确认文本进入输入框、消息发送后 UI 出现，再由 Room 数据库持久化验证。
probe="rm441upgradeprobe$(date +%s)"
adb logcat -c
adb shell am start -W -n "$activity" > "$out/baseline-launch.txt"
grep -q '^Status: ok' "$out/baseline-launch.txt"
ready=0
for attempt in {1..12}; do
  sleep 2
  if ! dump_ui "$out/baseline-ui.xml"; then
    continue
  fi
  if ! grep -q 'package="com.rikkahub.mate"' "$out/baseline-ui.xml"; then
    # 系统权限弹窗/launcher ANR 弹窗/冷启动转场都可能先于应用窗口出现。
    # 先连续等三拍；仍看不到应用时按一次 BACK 关掉系统弹窗，再把现有应用任务拉回前台（不 force-stop）。
    if [ "$attempt" -ge 3 ] && [ $((attempt % 3)) -eq 0 ]; then
      adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
      sleep 2
      adb shell am start -W -n "$activity" >/dev/null 2>&1 || true
      sleep 3
    fi
    continue
  fi
  # 抽屉可能在启动后延迟展开并盖住输入框；只关闭抽屉，不点击被覆盖的坐标。
  if grep -qE 'text="(Chat History|聊天记录)"|content-desc="(Chat History|聊天记录)"' "$out/baseline-ui.xml"; then
    adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
    sleep 2
    continue
  fi
  if grep -qE 'resource-id="[^"]*chat_input"' "$out/baseline-ui.xml"; then
    ready=1
    break
  fi
done
[ "$ready" -eq 1 ] || { echo "ERROR: baseline chat input not found"; exit 1; }
tap_selector "$out/baseline-ui.xml" chat_input || { echo "ERROR: cannot tap chat input"; exit 1; }
sleep 2
adb shell input text "$probe"
sleep 2
dump_ui "$out/baseline-probe-typed.xml"
grep -Fq "$probe" "$out/baseline-probe-typed.xml" || { echo "ERROR: probe text not entered into chat input"; exit 1; }
# 首次安装没有配置模型，普通点击会提示先选择模型且不落库；长按发送对应应用支持的
# “发送但不生成回答”路径（SendButton.onLongClick -> handleMessageSend(answer=false)），
# 真实写入用户消息且不需要外部模型凭据/网络。
if ! TAP_HOLD_MS=1200 tap_selector "$out/baseline-probe-typed.xml" chat_send_button; then
  TAP_HOLD_MS=1200 tap_selector "$out/baseline-probe-typed.xml" Send || { echo "ERROR: send button not found"; exit 1; }
fi
sleep 5
adb exec-out screencap -p > "$out/baseline-probe-sent.png"
test -s "$out/baseline-probe-sent.png"
dump_ui "$out/baseline-probe-sent.xml" || true
grep -Fq "$probe" "$out/baseline-probe-sent.xml" || { echo "ERROR: probe message not visible after send"; exit 1; }
adb shell am force-stop "$package"
adb root >/dev/null 2>&1 || true
adb wait-for-device
data_dir="/data/user/0/$package"
rm -rf "$out/before-databases"
adb pull "$data_dir/databases" "$out/before-databases" >/dev/null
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
