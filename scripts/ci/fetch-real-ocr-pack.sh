#!/usr/bin/env bash
# 下载并校验生产 OCR 资源包到指定目录，供发布前/模拟器真实 WASM 验收使用。
# 任一文件无法通过大小或 SHA-256 校验时以非零退出，调用方不得用残缺包继续。
set -euo pipefail
dest=${1:-/tmp/rm4-real-ocr-pack}
mkdir -p "$dest/tessdata"
fetch_file() {
  local rel=$1 size=$2 sha=$3
  shift 3
  local out="$dest/$rel"
  if [[ -f "$out" ]] && [[ "$(stat -c%s "$out")" == "$size" ]] && [[ "$(sha256sum "$out" | awk '{print $1}')" == "$sha" ]]; then
    echo "cached $rel"
    return 0
  fi
  local url tmp
  tmp="$out.part"
  for url in "$@"; do
    rm -f "$tmp"
    if curl -fsSL --retry 2 --connect-timeout 20 --max-time 180 "$url" -o "$tmp"; then
      if [[ "$(stat -c%s "$tmp")" == "$size" ]] && [[ "$(sha256sum "$tmp" | awk '{print $1}')" == "$sha" ]]; then
        mv -f "$tmp" "$out"
        echo "downloaded $rel"
        return 0
      fi
      echo "WARN hash/size mismatch for $rel from $url" >&2
    else
      echo "WARN download failed for $rel from $url" >&2
    fi
  done
  rm -f "$tmp"
  return 1
}
fetch_file tesseract.min.js 66695 a8e29918d098b2b06e1012bdaeffb4aec0445c5d5654709023e0bd1f442a80e8 \
  https://cdn.jsdelivr.net/npm/tesseract.js@5.1.1/dist/tesseract.min.js \
  https://fastly.jsdelivr.net/npm/tesseract.js@5.1.1/dist/tesseract.min.js \
  https://unpkg.com/tesseract.js@5.1.1/dist/tesseract.min.js
fetch_file worker.min.js 123724 aca1229639fc9907d86f96e825955a2b7c5716d17f3bc3acd71f9c7ab66181fc \
  https://cdn.jsdelivr.net/npm/tesseract.js@5.1.1/dist/worker.min.js \
  https://fastly.jsdelivr.net/npm/tesseract.js@5.1.1/dist/worker.min.js \
  https://unpkg.com/tesseract.js@5.1.1/dist/worker.min.js
fetch_file tesseract-core-simd-lstm.wasm.js 3938657 ce20eda9533cbed1e6c2b4276fbae1e0adc61b6754b5513084be601787b457cf \
  https://cdn.jsdelivr.net/npm/tesseract.js-core@5.1.1/tesseract-core-simd-lstm.wasm.js \
  https://fastly.jsdelivr.net/npm/tesseract.js-core@5.1.1/tesseract-core-simd-lstm.wasm.js \
  https://unpkg.com/tesseract.js-core@5.1.1/tesseract-core-simd-lstm.wasm.js
fetch_file tessdata/chi_sim.traineddata.gz 1730011 3aa140069a09796b8cb8d3ccd0c052e8ed67f20cddb24b70ffa3344b3b94346b \
  https://tessdata.projectnaptha.com/4.0.0_fast/chi_sim.traineddata.gz \
  https://fastly.jsdelivr.net/gh/naptha/tessdata@gh-pages/4.0.0_fast/chi_sim.traineddata.gz \
  https://raw.githubusercontent.com/naptha/tessdata/gh-pages/4.0.0_fast/chi_sim.traineddata.gz
echo "real OCR pack ready: $dest"
