# RikkaM 4.4.1 上游差异全面审计

## 范围与口径

- 当前分支：`feat/rm-4.4.1-stability`（基于 4.4.0 正式基线 `3833eb1a6393`），版本 `4.4.1` / `versionCode 126`。
- 对比对象：
  - 上游 RikkaHub 最新 `master`：`f9b7ba02cdb357393828f692c877a581b5ef5e40`（最新稳定 tag `3.4.1`）；
  - 4.4.0 已复核过的上游同步基线：`a8857476b431214f26e055ecfde9572fcd5d987a` 附近（rb31 31 提交审查）；
  - RM 与上游共同祖先：`ce0e3607a8dc8a450abe5309e12d30f727a6c54a`；
  - RM 4.2.2 正式版：`v4.2.2`；当前对比 4.2.2→4.4.0/4.4.1 变更。
- 全文件机器可读清单：`UPSTREAM_DIFF_AUDIT.json`（2671 个差异/变更路径，含每个路径的模块、相对祖先/最新上游状态、4.2.2→当前差异、目的、必要性、上游修复、风险、验证方式、修复提交与测试证据、最终状态）。

## 汇总

| 分类 | 路径数 |
|---|---:|
| RM 文档/品牌/验收证据 | 538 |
| RM/上游测试 | 451 |
| RM 兼容修改/上游差异 | 435 |
| RM 界面/交互与兼容适配 | 326 |
| 按模块归类（待人工逐文件复核） | 326 |
| RM 验收与发布自动化 | 191 |
| RM 独有长期记忆 | 161 |
| RM 独有富媒体/本地工具 | 103 |
| RM 数据/备份兼容 | 62 |
| RM 兼容/i18n 资源 | 55 |
| 人工核验关键路径 | 18 |
| 构建/依赖配置 | 5 |

## 4.4.0 正式包回归与 4.4.1 修复

1. **关于/更新页闪退（P0）**：4.4.0 的 i18n 迁移把下载进度文案中的字面 `%` 写成裸 `%`（应为 `%%`），在 zh / zh-TW / ja / ko / th 五种语言触发 `String.format` 的 `UnknownFormatConversionException`。4.4.1 修正 10 处文案；新增 `S005` 静态门禁与 `StringFormatSafetyTest` 运行期格式化测试；`PageSurfaceCoverageTest` 新增关于页真实渲染。提交 `d74ec089c`。
2. **聊天渐变背景顶栏白色遮挡（P0/P1）**：`ChatPage.TopBar` 在透明 `TopAppBar` 上额外叠加 `background(verticalGradient(background.copy(alpha = 0.98/0.94/0.78)))`，与渐变/图片背景不连续。4.4.1 移除该背景层，恢复透明顶栏，滚动后可读性仍由 `ChatTopBarCapsule` 负责。提交 `d74ec089c`。
3. **网页预览失败文案英文硬编码（P3）**：4.4.0 迁移后残留 `Preview cache unavailable`。改为 `context.getString(R.string.webview_preview_failed)`。提交 `96220746d`。
4. **会话内存 PSS 门禁波动**：发布首次构建中 `ChatSessionMemoryPssTest` 末四轮总 PSS 增量 `-944,+2296,-16,+4KB`、合计仅 +1.3MB，单点共享页噪声超过 2MB 单轮阈值而 Java 存活堆为平；`ConversationSession.trimHistoryToRecent` 同时有 retainedNodeCount/retainedAttachmentCacheCount 所有权断言。4.4.1 将采样改为 5 次 GC 中位数，阈值 2MB/20MB 不放宽。提交 `96220746d`。

## 上游同步分类（a8857476..f9b7ba02）

| 上游提交 | 分类 | 处理 |
|---|---|---|
| `559c1dafc` Google 工具 Schema 白名单过滤 | 已同步 | cherry-pick `7191596bf`，含 GoogleToolSchemaTest/GoogleToolCombinationTest |
| `4768fe365` skill-creator 避免写远程工作区 | 已同步 | cherry-pick `701241515` |
| `26c320077` 流式压缩完整性与错误卡片残留 | 部分同步 | 仅同步 Google Interactions `completed` 与 OpenAI `[DONE]` 解码修复及测试（`d74ec089c`）；RM 使用独立压缩实现，未强行移植冲突的压缩重写 |
| `179cf36be` 压缩上下文卡住修复 | 暂缓 | RM 压缩/错误去重链路已深度改写，需专项移植与回归，不纳入 4.4.1 |
| `7b028a40c` 长对话内存优化 | 暂缓 | 触及 RM 修改过的 ConversationRepository 与多 Provider 请求体，需独立基准后评估 |
| `194e83f1b` 长附件工具按需读取 | 不纳入 | 新功能，4.4.1 不新增功能 |
| `f9b7ba02c` 按内容识别文本 | 不纳入 | 依赖上述新功能链路 |
| `db68fa6d4` 提供商分类筛选 | 不纳入 | 新功能 |
| `051cadede` 新希望提供商 | 不纳入 | 新厂商绑定/推荐，违反不绑定特定厂商与不新增范围约束 |
| `a9295d9fa` / `95a26fa4b` 赞助商文档 | 不适用 | RM 无对应页面 |

## 核验边界（不虚报）

- 18 个关键路径经过人工代码差异审阅与专项验证（见 JSON `人工核验关键路径`）。
- 其余路径按模块归类并给出验证方式，但**没有逐行宣称人工审阅完成**；JSON 中标记为「按模块归类，待人工逐文件复核」。在时间预算有限时拒绝伪造逐文件结论。
- 4.4.1 不改包名、签名、双 ABI、minSdk 26、九语言兼容、历史数据/备份与旧富媒体兼容；不改官网/README/应用内更新正式版信息（仍为 4.4.0）。
