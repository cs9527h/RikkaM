#!/usr/bin/env bash
set -euo pipefail

batch=${1:?batch name required}
target=${2:?test package or class required}
shift 2

case "$batch" in
  memory|dao|schema|fts|files|sync|chat-message|automation) selector=package ;;
  file-catalog|chat-window|chat-anchor|page-leak|feedback-paging) selector=class ;;
  # `classes` 批次传逗号类名列表，脚本逐类各跑一次 connectedAndroidTest。
  # 不能把逗号列表直接塞给 runner 的 class 参数：实测只会执行第一个类（XML 恒为 cases=4，
  # 其余类根本没进门禁，见 run_chat_window_regression.sh 的同类结论）。
  # `a11y-guards|adaptive-guards|draft-guards|ai-tools` 是 2026-12-12 新增的「原本只在
  # pull_request 专属 workflow 里跑」的批次：那条 workflow 只在 PR 改动相关文件时触发，
  # 合进 master 之后这些类再也没有执行过（详见 docs/audit/2026-12-12-pr-only-gates-promotion.md）。
  startup-guards|image-guards|chat-pages|file-guards|media-guards|layout-guards|a11y-guards|adaptive-guards|draft-guards|ai-tools|browser|documents|rm4-surface) selector=classes ;;
  *) echo "Unknown instrumented test batch: $batch" >&2; exit 1 ;;
esac

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact="app/build/instrumented-evidence/$batch"
# Archive each batch before the next Gradle invocation replaces its output.
# Keep reports on failed runs too, but never let them pass the evidence gate.
rm -rf -- "$results" "$reports" "$artifact"
mkdir -p "$artifact"

# RM4 真实 OCR 资源包夹具：仅当宿主存在已校验资源时推送到应用外部私有目录，缺失时测试会跳过而非伪造。
if [[ "$batch" == "rm4-surface" && -d /tmp/rm4-real-ocr-pack ]]; then
  if adb shell run-as com.rikkahub.mate.debug mkdir -p files/rm4-real-ocr/tessdata; then
    for name in tesseract.min.js worker.min.js tesseract-core-simd-lstm.wasm.js; do
      base64 "/tmp/rm4-real-ocr-pack/$name" | adb shell run-as com.rikkahub.mate.debug sh -c "base64 -d > files/rm4-real-ocr/$name" || echo "::warning title=真实OCR夹具推送失败::$name"
    done
    base64 /tmp/rm4-real-ocr-pack/tessdata/chi_sim.traineddata.gz | adb shell run-as com.rikkahub.mate.debug sh -c "base64 -d > files/rm4-real-ocr/tessdata/chi_sim.traineddata.gz" || echo "::warning title=真实OCR夹具推送失败::chi_sim.traineddata.gz"
    adb shell run-as com.rikkahub.mate.debug ls -l files/rm4-real-ocr files/rm4-real-ocr/tessdata || true
  else
    echo "::warning title=真实OCR夹具推送失败::无法创建应用私有目录"
  fi
fi

if [[ "$selector" == classes ]]; then
  IFS=',' read -r -a class_list <<< "$target"
  gradle_status=0
  for class_name in "${class_list[@]}"; do
    rm -rf -- "$results" "$reports"
    run_status=0
    bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
      "-Pandroid.testInstrumentationRunnerArguments.class=$class_name" \
      --stacktrace --no-daemon || run_status=$?
    # 每次调用都会重写 outputs，逐类归档，最后一次性校验每个类都真实跑过。
    for directory in "$results" "$reports"; do
      if [[ -d "$directory" ]]; then
        mkdir -p "$artifact/$(basename "$directory")/$class_name"
        cp -a -- "$directory"/. "$artifact/$(basename "$directory")/$class_name"/
      fi
    done
    if (( run_status != 0 )); then
      gradle_status=$run_status
      echo "::error title=门禁用例失败::$class_name 未通过"
    fi
  done
  if (( gradle_status != 0 )); then
    exit "$gradle_status"
  fi
else
  gradle_status=0
  bash scripts/ci/gradle-retry.sh ./gradlew :app:connectedGithubDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.$selector=$target" \
    --stacktrace --no-daemon || gradle_status=$?

  for directory in "$results" "$reports"; do
    if [[ -d "$directory" ]]; then
      cp -a -- "$directory" "$artifact/"
    fi
  done
  if (( gradle_status != 0 )); then
    exit "$gradle_status"
  fi
fi

# RM4 真实渲染截图：由 Rm4SurfaceAcceptanceTest 写入应用外部文件目录，归档到证据包。
if [[ "$batch" == "rm4-surface" ]]; then
  mkdir -p "$artifact/screenshots"
  if adb shell run-as com.rikkahub.mate.debug test -d files/rm4-screens 2>/dev/null; then
    for shot in $(adb shell run-as com.rikkahub.mate.debug ls files/rm4-screens 2>/dev/null | tr -d '\r'); do
      case "$shot" in
        *.png) adb exec-out run-as com.rikkahub.mate.debug cat "files/rm4-screens/$shot" > "$artifact/screenshots/$shot" ;;
      esac
    done
  fi
  if ! find "$artifact/screenshots" -name '*.png' -size +0c | grep -q .; then
    echo "::warning title=截图证据缺失::未从模拟器拉取到 rm4-screens PNG 截图"
  fi
fi

# 没有显式期望用例时，退回校验传入的类/包本身；避免“过滤条件对了但证据校验没参数”而失败。
if (( $# > 0 )); then
  python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" "$@"
else
  python3 scripts/ci/verify_android_test_results.py "$artifact/androidTest-results" "$target"
fi
