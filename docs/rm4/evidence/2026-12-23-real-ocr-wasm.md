# 真实 OCR 资源包与断网 WASM 识别证据（2026-12-23）

## 范围

使用 `Rm4OcrPackSpec` 中声明的**真实生产资源包**（非测试替身）在 VM 的 headless Chromium 中执行识别，验证：资源下载、文件大小与 SHA-256 完整性、断网后 WASM 识别、含中文文本的 bbox/置信度结果。

- 脚本：`scripts/ci/verify_real_ocr_wasm.py`（外部 CDN 网络依赖，不接入强制 CI）
- 输入图片：`docs/rm4/evidence/2026-12-23-real-ocr-wasm-input.png`（900×240，`离线识别测试 2026`）
- 输出：`docs/rm4/evidence/2026-12-23-real-ocr-wasm-result.json`
- 识别文本：`离线识别测试 2026`，整体置信度 94，行 bbox `[44,91,578,151]`

## 核对到的资源哈希

| 文件 | 大小 | SHA-256 |
|---|---:|---|
| `tesseract.min.js` | 66,695 | `a8e29918d098b2b06e1012bdaeffb4aec0445c5d5654709023e0bd1f442a80e8` |
| `worker.min.js` | 123,724 | `aca1229639fc9907d86f96e825955a2b7c5716d17f3bc3acd71f9c7ab66181fc` |
| `tesseract-core-simd-lstm.wasm.js` | 3,938,657 | `ce20eda9533cbed1e6c2b4276fbae1e0adc61b6754b5513084be601787b457cf` |
| `tessdata/chi_sim.traineddata.gz` | 1,730,011 | `3aa140069a09796b8cb8d3ccd0c052e8ed67f20cddb24b70ffa3344b3b94346b` |

以上大小与哈希与 `Rm4OcrPackSpec.files` 完全一致。浏览器上下文在页面加载前 `set_offline(True)`，所有资源请求只由本地白名单路由处理器返回，未访问外部网络；worker 参数与生产 `Rm4LocalOcrEngine.buildLocalOcrHtml` 对齐（`gzip=true`,`cacheMethod=none`,`workerBlobURL=false`,`blocks/text=true`）。

## 仍存在的边界（不虚报）

- 该证据证明真实 tesseract.js/WASM/中文模型可离线执行并给出正确文本与坐标；
- Android 侧 `Rm4OfflineOcrEndToEndTest` 在模拟器 WebView 内验证了资源包下载安装/校验/篡改恢复/删除重装与断网识别管线，但为稳定无外网 CI 使用的是**同尺寸测试替身脚本**，不是真实 tesseract 模型；
- 尚未在 Android 设备/模拟器 WebView 中对真实资源包完成一次端到端仪器化运行，因此 RM4-026/028 不据此宣称全部真实验收完成，Android 真实模型识别效果留待已装包模拟器/真机人工验收。
