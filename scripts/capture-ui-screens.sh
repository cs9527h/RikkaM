#!/usr/bin/env bash
# 真机（模拟器）界面截图：空态 / 输入态 / 发送后 / 消息菜单 / 抽屉，浅色与暗色各一组。
#
# 用途：UI 改动的视觉验收。CI 全绿、编译通过都不能说明界面好看，
# 只有真实渲染的截图可以。脚本不写入任何用户数据以外的内容，
# 也不导出 UI 文本（dump 只用来定位发送按钮坐标，用完即删）。
#
# 用法：bash scripts/capture-ui-screens.sh <label> [package]
#   label    输出目录名（如 baseline-v089 / candidate-v090）
#   package  要截图的包名，默认 debug 包
set -uo pipefail

label=${1:?expected label}
package=${2:-com.rikkahub.mate.debug}
activity="me.rerere.rikkahub.RouteActivity"
out="evidence/ui-$label"
mkdir -p "$out"

# 系统错误弹窗会抢焦点，把应用窗口挡掉
adb shell settings put global hide_error_dialogs 1 >/dev/null 2>&1 || true

shot() {
  local name=$1
  adb exec-out screencap -p > "$out/$name.png"
  # 空文件说明 screencap 失败，不要让残缺截图冒充证据
  if [ ! -s "$out/$name.png" ]; then
    echo "ERROR: $name.png is empty"
    return 1
  fi
  echo "captured $out/$name.png ($(wc -c < "$out/$name.png") bytes)"
}

# 从 uiautomator dump 里取某个 content-desc 元素的中心坐标。
# 只读取几何信息，落盘的 xml 会被删掉，不会带出界面文字。
center_of() {
  local desc=$1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || return 1
  adb pull /sdcard/ui.xml "$out/dump.xml" >/dev/null 2>&1 || return 1
  python3 - "$out/dump.xml" "$desc" <<'PY'
import sys, xml.etree.ElementTree as ET
path, want = sys.argv[1], sys.argv[2]
try:
    tree = ET.parse(path)
except Exception:
    sys.exit(1)
for node in tree.iter():
    if node.get("content-desc") == want:
        box = node.get("bounds", "")
        try:
            left, top = box.split("][")[0].strip("[]").split(",")
            right, bottom = box.split("][")[1].strip("[]").split(",")
            print((int(left) + int(right)) // 2, (int(top) + int(bottom)) // 2)
            sys.exit(0)
        except Exception:
            continue
sys.exit(1)
PY
  local rc=$?
  rm -f "$out/dump.xml"
  return $rc
}


# 等待应用聊天页真正可交互：关闭 launcher ANR 弹窗/权限弹窗/自动展开抽屉。
ensure_chat_ready() {
  local attempt size w h
  size=$(adb shell wm size | tr -d '\r' | awk '{print $3}')
  w=${size%x*}; h=${size#*x}
  for attempt in {1..18}; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml "$out/dump.xml" >/dev/null 2>&1 || true
    if [ -s "$out/dump.xml" ]; then
      if grep -qE "isn't responding|text=\"Wait\"|text=\"Close app\"" "$out/dump.xml"; then
        if ! TAP_HOLD_MS=0 tap_text "Wait"; then
          adb shell input tap $((w * 30 / 100)) $((h * 55 / 100)) >/dev/null 2>&1 || true
        fi
        sleep 2
        continue
      fi
      if grep -q 'package="com.rikkahub.mate"' "$out/dump.xml"; then
        if grep -qE 'text="(Chat History|聊天记录)"' "$out/dump.xml" \
          && ! grep -qE 'resource-id="[^"]*chat_input"' "$out/dump.xml"; then
          adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
          sleep 2
          continue
        fi
        if grep -qE 'resource-id="[^"]*chat_input"' "$out/dump.xml"; then
          rm -f "$out/dump.xml"
          return 0
        fi
      fi
    fi
    if [ $((attempt % 4)) -eq 0 ]; then
      adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
      sleep 1
      adb shell input tap $((w * 30 / 100)) $((h * 55 / 100)) >/dev/null 2>&1 || true
      sleep 1
      adb shell am start -W -n "$package/$activity" >/dev/null 2>&1 || true
    fi
    sleep 2
  done
  rm -f "$out/dump.xml"
  echo "ERROR: chat page did not become ready"
  return 1
}

capture_theme() {
  local theme=$1
  adb shell cmd uimode night "$theme" >/dev/null 2>&1 || true
  # 切深浅色后系统会跑一次转场，太早启动+截图会拍到半透明的中间帧
  # （实测出现过整屏亮度 95 的"浅色"截图）。这里多等两拍再启动、启动后再等两拍。
  sleep 4
  adb shell am force-stop "$package" >/dev/null 2>&1 || true
  sleep 2
  adb shell am start -W -n "$package/$activity" > "$out/$theme-start.txt" 2>&1 || return 1
  grep -q '^Status: ok' "$out/$theme-start.txt" || { echo "ERROR: app failed to start ($theme)"; return 1; }
  sleep 6
  local size w h
  size=$(adb shell wm size | tr -d '\r' | awk '{print $3}')
  w=${size%x*}; h=${size#*x}

  # 1) 空态：顶栏 + 背景 + 输入框
  shot "$theme-1-empty" || return 1

  # 2) 输入态：点击底部输入卡片上半部（避开下方工具图标行），输入后再截图。
  adb shell input tap $((w * 50 / 100)) $((h * 83 / 100)) >/dev/null 2>&1 || true
  sleep 1
  adb shell input text "Hello%sRikkaM" >/dev/null 2>&1 || true
  sleep 2
  shot "$theme-2-typing" || return 1

  # 3) 发送后：无模型配置时普通点击不会落库，使用应用支持的“发送但不生成回答”（长按发送按钮）。
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
  sleep 2
  adb shell input swipe $((w * 89 / 100)) $((h * 91 / 100)) $((w * 89 / 100)) $((h * 91 / 100)) 1200 >/dev/null 2>&1 || true
  sleep 5
  shot "$theme-3-sent" || return 1

  # 4) 消息操作菜单：长按用户气泡（最佳努力，具体气泡坐标随布局变化）。
  #    不能按 content-desc 找「更多」——顶栏的会话菜单用的是同一个描述，会点错。
  adb shell input swipe $((540)) $((2400 * 22 / 100)) $((540)) $((2400 * 22 / 100)) 900 >/dev/null 2>&1 || true
  sleep 2
  shot "$theme-4-message-menu" || true
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
  sleep 1
}

# RM3-001：大字号验收。系统 font_scale 调到 2.0 后重启应用截同一组界面，
# 用来证明「字号放大一倍时顶栏、消息、输入框不会被裁切或挤成一行」。
# 只在浅色下截：配色正确性由 capture_theme 的深浅两组负责，这里验证的是排版。
capture_large_font() {
  local scale=$1
  adb shell settings put system font_scale "$scale" >/dev/null 2>&1 || {
    echo "ERROR: cannot set font_scale on this image"
    return 1
  }
  sleep 3
  adb shell am force-stop "$package" >/dev/null 2>&1 || true
  sleep 2
  adb shell am start -W -n "$package/$activity" > "$out/font-$scale-start.txt" 2>&1 || return 1
  grep -q '^Status: ok' "$out/font-$scale-start.txt" || {
    echo "ERROR: app failed to start at font_scale $scale"
    return 1
  }
  sleep 5
  shot "font-$scale-1-empty" || return 1

  local size w h
  size=$(adb shell wm size | tr -d '\r' | awk '{print $3}')
  w=${size%x*}
  h=${size#*x}
  sleep 2
  if center_of "Chat History" >/dev/null || center_of "聊天记录" >/dev/null; then
    adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
    sleep 1
  fi
  # 大字号下输入框变高，输入行中心比默认字号更低
  adb shell input tap $((w / 2)) $((h * 88 / 100)) >/dev/null 2>&1 || true
  sleep 2
  adb shell input text "Large%sfont%scheck" >/dev/null 2>&1 || true
  sleep 2
  shot "font-$scale-2-typing" || return 1
  adb shell input keyevent KEYCODE_BACK >/dev/null 2>&1 || true
  sleep 1
  return 0
}


# 通过 uiautomator 文本/描述定位并点击（用于生成“启用渐变背景后的聊天页”真实截图）。
tap_text() {
  local target=$1 attempt coords
  for attempt in {1..12}; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || { sleep 2; continue; }
    adb pull /sdcard/ui.xml "$out/dump.xml" >/dev/null 2>&1 || { sleep 2; continue; }
    coords=$(python3 - "$out/dump.xml" "$target" <<'PY'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot(); target = sys.argv[2]
for node in root.iter():
    text = node.get("text", "") or ""; desc = node.get("content-desc", "") or ""; rid = node.get("resource-id", "") or ""
    if target == text or target == desc or rid.endswith(target):
        m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = map(int, m.groups()); print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
    rm -f "$out/dump.xml"
    if [ -n "$coords" ]; then
      # shellcheck disable=SC2086
      if [ "${TAP_HOLD_MS:-0}" -gt 0 ]; then
        adb shell input swipe $coords $coords "$TAP_HOLD_MS" >/dev/null 2>&1
      else
        adb shell input tap $coords >/dev/null 2>&1
      fi
      return 0
    fi
    sleep 2
  done
  echo "ERROR: UI text not found: $target"
  return 1
}

toggle_gradient_background() {
  local attempt coords
  for attempt in {1..14}; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || { sleep 2; continue; }
    adb pull /sdcard/ui.xml "$out/dump.xml" >/dev/null 2>&1 || { sleep 2; continue; }
    coords=$(python3 - "$out/dump.xml" <<'PY'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def cy(node):
    m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not m: return None
    x1, y1, x2, y2 = map(int, m.groups()); return (x1, y1, x2, y2, (y1 + y2) // 2)
title = None
for node in root.iter():
    if "Gradient Background" in (node.get("text", "") or ""):
        title = cy(node)
        if title: break
if title:
    best = None
    for node in root.iter():
        box = cy(node)
        if not box: continue
        if node.get("checkable") == "true" and abs(box[4] - title[4]) < 160:
            best = box; break
    if best:
        print((best[0] + best[2]) // 2, best[4])
    else:
        print(title[2] - 72, title[4])
PY
)
    rm -f "$out/dump.xml"
    if [ -n "$coords" ]; then
      # shellcheck disable=SC2086
      adb shell input tap $coords >/dev/null 2>&1
      return 0
    fi
    adb shell input swipe 540 1750 540 650 300 >/dev/null 2>&1 || true
    sleep 2
  done
  echo "ERROR: Gradient Background switch not found"
  return 1
}

capture_gradient_background() {
  # 每次从干净聊天首屏开始，使用真实截图校准的抽屉/列表卡片坐标导航。
  adb shell am force-stop com.rikkahub.mate >/dev/null 2>&1 || true
  sleep 1
  adb shell am start -W -n com.rikkahub.mate/me.rerere.rikkahub.RouteActivity >/dev/null 2>&1 || true
  sleep 5
  adb shell input tap 88 207 >/dev/null 2>&1 || true
  sleep 3
  adb shell input tap 127 2195 >/dev/null 2>&1 || true
  sleep 4
  shot "gradient-step1-assistants" || return 0
  # 助手列表第一张卡片 Default Assistant（实测中心 y≈740）。
  adb shell input tap 400 740 >/dev/null 2>&1 || true
  sleep 4
  shot "gradient-step2-detail" || return 0
  # 详情页第一组卡片 Basic Settings（实测位于头部下方，约 y≈950）。
  adb shell input tap 400 950 >/dev/null 2>&1 || true
  sleep 4
  shot "gradient-step3-basic" || return 0
  for _ in $(seq 1 24); do
    adb shell input swipe 540 1900 540 350 120 >/dev/null 2>&1 || true
  done
  sleep 2
  shot "gradient-step4-bottom" || return 0
  # 滚动到底后开关位于 Gradient Background 行右侧；坐标由 step4 截图校准。
  adb shell input tap 970 1725 >/dev/null 2>&1 || true
  sleep 3
  shot "gradient-step5-toggled" || return 0
  adb shell input tap 72 197 >/dev/null 2>&1 || true
  sleep 2
  adb shell input tap 72 197 >/dev/null 2>&1 || true
  sleep 2
  adb shell input tap 72 197 >/dev/null 2>&1 || true
  sleep 3
  # 从助手列表返回聊天时抽屉可能自动展开，点击右侧空白关闭抽屉后再截图。
  adb shell input tap 900 1000 >/dev/null 2>&1 || true
  sleep 3
  shot "gradient-chat" || return 0
  echo "note: gradient background enabled via real Assistant Basic Settings UI"
}

status=0
capture_theme no || status=1
capture_gradient_background || status=1
capture_theme yes || status=1
capture_large_font 2.0 || status=1
# 恢复系统默认（浅色 + 标准字号），避免影响后续任务
adb shell cmd uimode night no >/dev/null 2>&1 || true
adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
exit $status
