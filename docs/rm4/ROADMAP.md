# RikkaM 4.0 开发路线图（真实状态）

口径：详细验收与缺口见 `docs/rm4/DEV_LEDGER.md`（RM4-001～RM4-114）。这里只列阶段目标；`完成` 表示生产代码与自动化测试已落盘，真实 API 缺 Key 的项目保持外部阻塞，4.0 发布门禁未满足。

## 阶段 A：基线与 RM Intelligence 调度（完成）

- 能力注册表、任务识别、五种模式、预算/币种/上下文门禁、回退链、请求合并、成功缓存、费用台账。
- 跨服务商视觉/OCR 默认不越权，生图/改图默认逐次审批，媒体 Usage 仅服务商真实回报 token 时写入。
- 遗留：真实服务失败回退与真实费用对账需 API Key（RM4-017、RM4-093 外部阻塞）。

## 阶段 B：RM Vision 与离线 OCR（生产链路与离线 E2E 自动化完成，真实 Key/真机外验）

- 多图上下文标签、自适应分辨率、长截图重叠分段、高分辨率 `inspect_image_region` 裁剪工具生产挂载。
- 本地 OCR 可选资源包（tesseract.js 5.1.1 + chi_sim fast，约 5.6MB 按需下载、固定 SHA-256、镜像、取消/重试/删除、更新失败回滚旧包、清理 cache/files 残留）与离线 WebView 引擎；WebView 仅响应白名单资源包文件，放行 `data/about/blob` 本地文档 scheme，其它网络请求 403；本地优先、低置信度经授权联合辅助视觉、失败回退。
- 聊天本地图片全屏预览提供 OCR 坐标 overlay（逐行 bbox/置信度）；OCR 缓存键含内容哈希/资源包版本/模型/提示词并做同键单飞去重。
- 遗留：真实远程 OCR/视觉模型效果与费用（无 Key，外部阻塞）；真机 WebView 与 UI 人工确认（模拟器 API35 E2E 已有，外部设备验收）。

## 阶段 C：RM Image 图像生成与编辑（完成，真实厂商待 Key）

- `generate_image` / `edit_image` 接入 `MediaCreationService` 持久任务：进度、取消、重试门禁、历史/版本、重启恢复、预算、审批与 Usage。
- 遗留：真实 OpenAI/Qwen-Image/通义万相等付费调用验收。

## 阶段 D：RM Rich UI 与 RM Interactive（完成，证据可继续补强）

- 版本化 `rm4-ui` 协议、流式容错、限额校验、安全 SVG 清洗、原生 Compose 渲染。
- 函数图像、数学求值、RLC、Buck/Boost/Buck-Boost 电力电子拓扑与波形、学习模拟器、测验、参数滑块、数据对比。
- 已补齐：公式编号/交叉引用、通用化学式、流式未闭合块恢复、多行 `aligned`/`cases` 推导提示、长公式滚动/全屏/复制；`science_calc` 选择器/开关/输入框与参数保存导出；`science_plot` 统计直方图、连续分布、时间序列、几何画板拖动、相量图、2×2 矩阵变换、参数动画播放/暂停、表格数字列联动柱状图；浅/深色×100%/200% 渲染截图、公式布局回归与 40 条富媒体长会话压力/语义测试接入 CI（API35 模拟器）。
- 遗留：真机/平板人工截图与 TalkBack 真人验收、更多拓扑细化。

## 阶段 E：聊天体验、质量与发布（部分完成）

- 三套排版模式含块间距缩放、公告长文折叠、多语言资源、ChatGPT OAuth 历史兼容修复。
- 现有 CI：构建/单测/Lint、Android 8.0 兼容、回归证据、截图/滚动等；每次推送以 GitHub Actions 结果为准。
- 未满足发布门禁：真实 API 验收（无 Key）、独立终审、用户发布批准、4.0 版本号/发布说明/APK/国内镜像同步。在此之前 PR #868 保持 Draft，不发布 4.0。

## 阶段 F：RM Science Engine 通用科学计算（核心与交互已落地，遗留专项见台账）
- 已落地：`science_calc` / `science_plot` 动态协议与原生控件、本地即时计算与结果状态；统一 `Rm4ScienceOperations` v1.0 28 操作协议（含 `symbolic_simplify`）与 `science_compute` 聊天工具、9 语言设置入口；通用计算核心（高精度/复数/矩阵/多项式/数值微积分/ODE/统计/单位量纲/依赖拓扑）；严格表达式优先级/错误语义与六态验证状态；通用绘图采样（function/implicit/parametric/polar/vector_field/contour/surface3d/statistics/distribution/time_series/geometry/phasor/matrix_transform，后台线程超时取消）；结构化 JSON 复制/导出文件与参数保存恢复；正式 `Rm4ScienceCapabilityRegistry` 与五学科 `Rm4SubjectModuleRegistry`；可选声明式符号规则能力包（声明式 JSON、SHA-256、完整生命周期、安全校验、失败回滚，规则抽样一致性只标 `COMPUTED`）；确定性随机性质测试、独立参考值与 Compose 渲染/交互验收；修复并联 RLC、抛体 90°、变量大小写、Boost 节点电压、反激磁化电流、桥式双脉冲纹波、正激占空比上限与拓扑原理图错误。
- 未完成（不得宣称已验收）：非多项式符号积分/任意符号化简后端与严格误差认证；大型计算跨进程取消/内存硬限额；通用学科代码插件型能力包（当前仅声明式规则包）；交互组件真机触控与全领域第三方独立审查。
- 约束：不添加高权限脚本执行；保持基础 APK <=25MB（正式签名的非发布候选 APK 按 25,000,000 B 门禁实测）；无真实 API Key 仅阻塞真实模型验收。
