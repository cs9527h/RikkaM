# RikkaM 4.0 开发路线图（真实状态）

口径：详细验收与缺口见 `docs/rm4/DEV_LEDGER.md`（RM4-001～RM4-104）。这里只列阶段目标；`完成` 表示生产代码与自动化测试已落盘，真实 API 缺 Key 的项目保持外部阻塞，4.0 发布门禁未满足。

## 阶段 A：基线与 RM Intelligence 调度（完成）

- 能力注册表、任务识别、五种模式、预算/币种/上下文门禁、回退链、请求合并、成功缓存、费用台账。
- 跨服务商视觉/OCR 默认不越权，生图/改图默认逐次审批，媒体 Usage 仅服务商真实回报 token 时写入。
- 遗留：真实服务失败回退与真实费用对账需 API Key（RM4-017、RM4-093 外部阻塞）。

## 阶段 B：RM Vision 与离线 OCR（生产链路完成，真实识别待 Key）

- 多图上下文标签、自适应分辨率、长截图重叠分段、高分辨率 `inspect_image_region` 裁剪工具生产挂载。
- 本地 OCR 可选资源包（tesseract.js 5.1.1 + chi_sim fast，约 5.6MB 按需下载、SHA-256、镜像、取消/重试/删除）与离线 WebView 引擎；本地优先、失败回退远程。
- 遗留：OCR 坐标 overlay/逐行定位与 OCR+辅助视觉二次融合（部分）；真实图片识别效果与真机 WebView 运行待验收。

## 阶段 C：RM Image 图像生成与编辑（完成，真实厂商待 Key）

- `generate_image` / `edit_image` 接入 `MediaCreationService` 持久任务：进度、取消、重试门禁、历史/版本、重启恢复、预算、审批与 Usage。
- 遗留：真实 OpenAI/Qwen-Image/通义万相等付费调用验收。

## 阶段 D：RM Rich UI 与 RM Interactive（完成，证据可继续补强）

- 版本化 `rm4-ui` 协议、流式容错、限额校验、安全 SVG 清洗、原生 Compose 渲染。
- 函数图像、数学求值、RLC、Buck/Boost/Buck-Boost 电力电子拓扑与波形、学习模拟器、测验、参数滑块、数据对比。
- 遗留：更多拓扑细化、选择器/文本框参数、RM4 新组件截图基线与无障碍/长会话压力证据。

## 阶段 E：聊天体验、质量与发布（部分完成）

- 三套排版模式含块间距缩放、公告长文折叠、多语言资源、ChatGPT OAuth 历史兼容修复。
- 现有 CI：构建/单测/Lint、Android 8.0 兼容、回归证据、截图/滚动等；每次推送以 GitHub Actions 结果为准。
- 未满足发布门禁：真实 API 验收（无 Key）、独立终审、用户发布批准、4.0 版本号/发布说明/APK/国内镜像同步。在此之前 PR #868 保持 Draft，不发布 4.0。
