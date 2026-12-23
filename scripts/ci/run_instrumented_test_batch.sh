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

archive_rm4_screens() {
  [[ "$batch" == "rm4-surface" ]] || return 0
  mkdir -p "$artifact/screenshots"
  if adb shell run-as com.rikkahub.mate.debug test -d files/rm4-screens 2>/dev/null; then
    for shot in $(adb shell run-as com.rikkahub.mate.debug ls files/rm4-screens 2>/dev/null | tr -d '\r'); do
      case "$shot" in
        *.png) adb exec-out run-as com.rikkahub.mate.debug cat "files/rm4-screens/$shot" > "$artifact/screenshots/$shot" ;;
      esac
    done
  fi
}

results=app/build/outputs/androidTest-results
reports=app/build/reports/androidTests
artifact="app/build/instrumented-evidence/$batch"
# Archive each batch before the next Gradle invocation replaces its output.
# Keep reports on failed runs too, but never let them pass the evidence gate.
rm -rf -- "$results" "$reports" "$artifact"
mkdir -p "$artifact"

# RM4 真实 OCR 资源包夹具：必须在 debug 应用安装之后部署到其私有目录（否则 run-as 报 unknown package）。
# 只有在包含 Rm4OfflineOcrEndToEndTest 的批次才部署；测试本身要求夹具存在，不会把跳过当作通过。
deploy_real_ocr_fixture() {
  [[ "$batch" == "rm4-surface" ]] || return 0
  local package_name=com.rikkahub.mate.debug
  if [[ ! -d /tmp/rm4-real-ocr-pack ]]; then
    echo "::error title=真实OCR夹具缺失::/tmp/rm4-real-ocr-pack 不存在，真实 WASM 用例必须失败而非跳过"
    return 1
  fi
  if ! adb shell pm list packages "$package_name" 2>/dev/null | tr -d '\r' | grep -q "^package:${package_name}$"; then
    echo "debug 应用尚未安装，为部署 OCR 私有目录夹具先安装 GithubDebug"
    bash scripts/ci/gradle-retry.sh ./gradlew :app:installGithubDebug --stacktrace --no-daemon || return 1
  fi
  adb shell run-as "$package_name" mkdir -p files/rm4-real-ocr/tessdata || return 1
  # 用 tee 由 run-as 进程直接写文件；不要让远端 shell 做 `>` 重定向，否则重定向会以 shell 用户身份执行而无法写应用私有目录。
  for name in tesseract.min.js worker.min.js tesseract-core-simd-lstm.wasm.js; do
    base64 "/tmp/rm4-real-ocr-pack/$name" | adb shell run-as "$package_name" tee "files/rm4-real-ocr/$name" >/dev/null || return 1
  done
  base64 /tmp/rm4-real-ocr-pack/tessdata/chi_sim.traineddata.gz | adb shell run-as "$package_name" tee "files/rm4-real-ocr/tessdata/chi_sim.traineddata.gz" >/dev/null || return 1
  adb shell run-as "$package_name" ls -l files/rm4-real-ocr files/rm4-real-ocr/tessdata || true
}

if [[ "$selector" == classes ]]; then
  IFS=',' read -r -a class_list <<< "$target"
  gradle_status=0
  for class_name in "${class_list[@]}"; do
    case "$class_name" in
      *Rm4OfflineOcrEndToEndTest)
        if ! deploy_real_ocr_fixture; then
          echo "::error title=真实OCR夹具部署失败::$class_name 将因缺少真实夹具失败"
        fi
        ;;
    esac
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
    archive_rm4_screens
    if ! find "$artifact/screenshots" -name '*.png' -size +0c | grep -q . 2>/dev/null; then
      echo "::warning title=截图证据缺失::失败运行未能从模拟器拉取到 rm4-screens PNG 截图"
    fi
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
  archive_rm4_screens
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
