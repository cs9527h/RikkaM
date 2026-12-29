# RikkaM 4.4.1 缺陷台账与修复证据

| ID | 级别 | 来源 | 根因 | 修复 | 提交 | 验证 |
|---|---|---|---|---|---|---|
| F-441-001 | P0 | 4.4.0 用户反馈：点设置“关于”立即闪退 | 5 个语言下载进度文案 `%2$d%` / `%3$d%` 裸百分号，`String.format` 抛 `UnknownFormatConversionException`；4.4.0 关于页此前无真实渲染/格式测试 | 10 处改为 `%%`；新增 S005 非法 `%` 门禁、`StringFormatSafetyTest` 九语言真实资源格式化、`PageSurfaceCoverageTest` 关于页渲染 | `d74ec089c` | 本地 S005/单元测试通过；CI `a11y-guards` + 记录最终 run id |
| F-441-002 | P0/P1 | 4.4.0 用户反馈：渐变背景聊天顶栏白色 | `ChatPage.TopBar` 在透明 TopAppBar 上叠了 alpha 0.98/0.94/0.78 的 background 渐变，遮挡动态/图片背景 | 移除背景 modifier 与未用 import，恢复上游透明顶栏；滚动胶囊保留按钮可读性 | `d74ec089c` | 代码差异、编译、Chat window regression、ui-screenshots；真机视觉人工走查仍列阻塞 |
| F-441-003 | P3 | 4.4.0 i18n 复核 | `WebViewPage` 残留英文硬编码 `Preview cache unavailable` | 改用 `R.string.webview_preview_failed` | `96220746d` | `check_strings_parity.py` + 编译 |
| F-441-004 | P1 稳定性 | 4.4.0 发布首次构建 PSS 失败（未发布，重跑通过） | 总 PSS 单点共享页噪声 `-944,+2296,-16,+4KB`；Java 存活堆平；`ConversationSession` 裁剪后节点与附件缓存均为 0，非对象泄漏 | 采样 5 次 GC 取中位数（仍 2MB/20MB 阈值）；加强注释记录证据；不借放宽阈值掩盖 | `96220746d` | `ChatSessionMemoryPssTest` 三用例由 CI 发布/仪器化验证 |
| F-441-005 | P1 | 上游 `559c1dafc` | Google/Vertex 工具参数 Schema 含不支持字段可能被整请求拒绝 | cherry-pick 白名单过滤 + schema 测试 | `7191596bf` | GoogleToolSchemaTest / GoogleToolCombinationTest |
| F-441-006 | P3 | 上游 `4768fe365` | skill-creator 文档指引可能把技能写到远程工作区 | cherry-pick 文档修复 | `701241515` | 文档/契约 |
| F-441-007 | P1 | 上游 `26c320077` | 流式解码完整性：Google Interactions 非 completed 误判完整；OpenAI `[DONE]` 被当失败 | 同步两个解码器修复及测试 | `d74ec089c` | InteractionsApiTest / ChatCompletionsStreamDecoderNullTest |
| F-441-008 | P2 门禁 | 4.4.1 版本候选 | 4.4.1 候选分支需保持应用内 updates/官网/README 为 4.4.0，但原版本门禁强制 versionName == updates 顶部 | 新增候选模式：仅当候选发布说明写明 `状态：候选（未发布）` 且 updates 顶部是已发布 false 时允许领先；release.yml 强制 `--release` 严格一致，并有正反例测试 | `b9e7e14a8` | test_check_version_consistency.py 11 项 |

## 已知未修复/暂缓

- 上游 `179cf36be` 上下文压缩卡住、`7b028a40c` 长对话内存优化：需专项移植，4.4.1 不扩大开发范围，记录在 `SYNCHRONIZATION.md` / `REMAINING_BLOCKERS.md`。
- 4.4.0 首次 Release 构建 PSS 单点噪声已改进采样，但真机长期内存/耗电仍待真机验收。
- 关于页“立即闪退”的用户本机日志未随附；当前以真实代码根因（非法 `%` 格式化）与九语言真实资源 + 关于页渲染/深链冒烟覆盖，不宣称已拿到用户设备日志。
