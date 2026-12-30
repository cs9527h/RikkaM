# RikkaM 4.4.1 缺陷台账与修复证据

| ID | 级别 | 来源 | 根因 | 修复 | 提交 | 验证 |
|---|---|---|---|---|---|---|
| F-441-001 | P0 | 4.4.0 用户反馈：点设置“关于”立即闪退 | 5 个语言下载进度文案 `%2$d%` / `%3$d%` 裸百分号，`String.format` 抛 `UnknownFormatConversionException`；4.4.0 关于页此前无真实渲染/格式测试 | 10 处改为 `%%`；新增 S005 非法 `%` 门禁、`StringFormatSafetyTest` 九语言真实资源格式化、`PageSurfaceCoverageTest` 关于页渲染 | `d74ec089c` | 本地 S005/单元测试通过；CI `a11y-guards` + 记录最终 run id |
| F-441-002 | P0/P1 | 4.4.0 用户反馈：渐变背景聊天顶栏白色 | `ChatPage.TopBar` 在透明 TopAppBar 上叠了 alpha 0.98/0.94/0.78 的 background 渐变，遮挡动态/图片背景 | 移除背景 modifier 与未用 import，恢复上游透明顶栏；滚动胶囊保留按钮可读性 | `d74ec089c` | 代码差异、编译、Chat window regression、`gradient-toggle-on.png`/`gradient-chat.png` 真实启用渐变并返回聊天页截图（顶栏透明）；真机视觉人工走查仍列阻塞 |
| F-441-003 | P3 | 4.4.0 i18n 复核 | `WebViewPage` 残留英文硬编码 `Preview cache unavailable` | 改用 `R.string.webview_preview_failed`；后续改为配置感知 `LocalResources.current.getString` | `96220746d`, `71aa2b569` | `check_strings_parity.py` + lint 通过 |
| F-441-004 | P1 稳定性 | 4.4.0 发布首次构建 PSS 失败（未发布，重跑通过） | 总 PSS 单点共享页噪声 `-944,+2296,-16,+4KB`；Java 存活堆平；`ConversationSession` 裁剪后节点与附件缓存均为 0，非对象泄漏 | 采样 5 次 GC 取中位数（仍 2MB/20MB 阈值）；加强注释记录证据；不借放宽阈值掩盖 | `96220746d` | `ChatSessionMemoryPssTest` 三用例由 CI 发布/仪器化验证 |
| F-441-005 | P1 | 上游 `559c1dafc` | Google/Vertex 工具参数 Schema 含不支持字段可能被整请求拒绝 | cherry-pick 白名单过滤 + schema 测试 | `7191596bf` | GoogleToolSchemaTest / GoogleToolCombinationTest |
| F-441-006 | P3 | 上游 `4768fe365` | skill-creator 文档指引可能把技能写到远程工作区 | cherry-pick 文档修复 | `701241515` | 文档/契约 |
| F-441-007 | P1 | 上游 `26c320077` | 流式解码完整性：Google Interactions 非 completed 误判完整；OpenAI `[DONE]` 被当失败 | 同步两个解码器修复及测试 | `d74ec089c` | InteractionsApiTest / ChatCompletionsStreamDecoderNullTest |
| F-441-008 | P2 门禁 | 4.4.1 版本候选 | 4.4.1 候选分支需保持应用内 updates/官网/README 为 4.4.0，但原版本门禁强制 versionName == updates 顶部 | 新增候选模式：仅当候选发布说明写明 `状态：候选（未发布）` 且 updates 顶部是已发布 false 时允许领先；release.yml 强制 `--release` 严格一致，并有正反例测试 | `b9e7e14a8` | test_check_version_consistency.py 11 项 |
| F-441-009 | P0 | 关于页真实渲染测试（PageSurfaceCoverageTest） | 4.4.0/4.4.1 关于页空闲态 `about_page_idle_versioncode` 仍声明 `%1$d`，但 `BuildConfig.VERSION_CODE` 由 Gradle 显式定义为 `String`，`Resources.getString` 在空闲状态抛 `IllegalFormatConversionException: d != java.lang.String`；这是 % 修复后暴露的第二条关于页闪退路径 | 九语言改为 `%1$s`；`StringFormatSafetyTest` 用 `BuildConfig.VERSION_CODE` 真实格式化全部九语言；`test_rm441_contracts` 锁定资源与调用点 | `3ea08b03f`, `8a044049f`, `3f7a83368` | PageSurfaceCoverageTest/pr-only gates、StringFormatSafetyTest/a11y-guards、本地 618 Python 契约通过 |
| F-441-010 | P1 | PageSurfaceCoverageTest 超时 | `EmojiBurstHost` 空场仍使用无条件 `while(true)+withFrameNanos`，关于页常驻 60fps 帧循环，Compose 测试永不空闲且真实设备持续耗电 | 仅在 `pendingBursts/particles` 非空时启动帧循环，空场退出 | `71aa2b569` | pr-only gates 关于页渲染通过；UiAutomation 截图显示关于页可交互 |
| F-441-011 | P2 | CI Android lint | WebView 在 Composable 中用 `LocalContext.current.getString` 触发 `LocalContextGetResourceValueCall` | 改用 `LocalResources.current.getString` | `71aa2b569` | Build, test and lint 全绿（12 个 PR 工作流） |
| F-441-012 | P1 证据脚本 | 4.4.0→4.4.1 覆盖升级首次失败 | Room 数据库文件为无 `.db` 扩展名的 `rikka_hub`，脚本按 `*.db` 扫描不到；首次安装无模型时普通点击不落库，需长按发送；模拟器 launcher ANR 弹窗与 `uiautomator dump` 首屏取到 launcher root 导致误按 BACK 关闭应用 | 按 SQLite 文件头递归识别数据库；改长按发送（应用真实“发送但不生成回答”路径）；以真实截图校准输入框/发送按钮坐标，数据库逐表校验探针升级前后存在 | `a838870da`, `e66fd29ad`, `f5168eff2`, `83e1738d3`, `c467cd0b9`, `ac48d6c79` | run `52512058823` 4.4.0→4.4.1 job `162461508782` success：`upgrade-data.json status=passed`、探针前后均存在、关于页深链截图 4.4.1/126（见 TEST_EVIDENCE） |
| F-441-013 | P1 证据脚本 | 4.4.0→4.4.1 DB 校验在 GitHub runner Python SQLite 报 `no such tokenizer: simple` | Room FTS5 虚表 `message_fts` 使用 Android 自定义 tokenizer，宿主 Python 无法直接 `COUNT`/`SELECT *`；其 shadow 表 `message_fts_content` 已逐表统计 | `verify_upgrade_db.py` 跳过 `VIRTUAL TABLE` 统计/探针扫描（仅统计 shadow 表并做行数/探针校验）；`test_rm441_contracts.py` 增加 FTS5 虚表回归用例 | `ec4bb4981` | 本地 `test_rm441_contracts` 12 tests OK；run `52512058823` 4.4.0→4.4.1 job `162461508782` success |
| F-441-014 | P1 发布门禁 | 4.4.1 正式发布首次构建 run `52661052553`：`ChatSessionMemoryPssTest.trimmedSessionsReleaseTheirNodesAcrossRounds` 末四轮出现单轮 +3200KB | 日志显示第 8 轮 `nativePss` 83299→86495KB 后恒定，`dalvikPss`/`javaCapacity`/`javaLive` 全程不变（Java 存活堆 32565KB 平），`ConversationSession` 状态 120 节点与附件缓存 0 所有权断言通过；为 ART/JIT 与 native 分配器一次性水位，不是对象泄漏 | 保留 5 次 GC 中位数与 2MB/20MB 阈值、12 轮记录窗口不变；采样前增加同路径预热轮（trimmed 8 轮；state-machine/trim-probe 各 4 轮）消化一次性水位，预热轮同样执行全部所有权断言 | 本次提交 | 本地 `test_rm441_contracts`/全量 Python 契约通过；由正式发布 run 仪器化全量验证 |

## 已知未修复/暂缓

- 上游 `179cf36be` 上下文压缩卡住、`7b028a40c` 长对话内存优化：需专项移植，4.4.1 不扩大开发范围，记录在 `SYNCHRONIZATION.md` / `REMAINING_BLOCKERS.md`。
- 4.4.0 首次 Release 构建 PSS 单点噪声已改进采样，但真机长期内存/耗电仍待真机验收。
- 关于页“立即闪退”的用户本机日志未随附；当前以真实代码根因（非法 `%` 格式化）与九语言真实资源 + 关于页渲染/深链冒烟覆盖，不宣称已拿到用户设备日志。
