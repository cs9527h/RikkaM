# RikkaM 4.2.1 最终验收记录（候选阶段归档，已于 2026-12-28 正式发布）

- 验收源码/测试提交：`4ef809ab3c49280d71706055626824e095c39a78`（分支 `feat/rm-4.2.1-rich-media-refinement`；PR #877 已于 2026-12-28 合并 master，合并提交 `ede1deed1`，v4.2.1 已正式发布）。
- 主 CI：run [`52098971572`](https://github.com/cs9527h/RikkaM/actions/runs/52098971572)，7/7 任务全部 success：`Scope changed paths`、`Commit is still the tip`、`Build, test and lint`、`Instrumented tests`、`Instrumented tests (guards)`、`Instrumented tests (misc)`、`Instrumented tests (pr-only gates)`。
- 签名候选 APK 源码提交：`568c56a7107c57f7ba36689af8b7b32f4c479c11`；`568c56a71..4ef809ab3` 仅修改 `app/src/androidTest/.../Rm4SurfaceAcceptanceTest.kt`（5 行，补测试宿主的 `LocalNavController`/`LocalToaster`/`LocalDarkMode`），生产源码、资源、Gradle 配置与签名完全一致。候选 APK 内嵌 `META-INF/version-control-info.textproto` revision 为 `568c56a71...`，与最终源码生产树等价。
- 正式发布（2026-12-28）：release run `52214192185` 全部 success；正式 `RikkaM-4.2.1.apk` / `Rikkahub-M-4.2.1.apk` **19,672,757 B**、SHA-256 `4ce8b8e4a35a1af683ef0446af55c6b28e91432b988f3d97c8c985130bc23fec`，mapping `15,941,714 B` / `5d68ff79aed13d97286f25152a185a6965f4d69995eff71f2a847951f900c618`；官网中英文、README、国内镜像（86 条）已同步。下面第 1 节保留的是候选阶段签名包证据，不冒充正式包；正式包信息见 `docs/releases/4.2.1.md`。

## 0. 正式发布 APK（2026-12-28）

| 字段 | 值 |
|---|---|
| 发布流水线 | run [`52214192185`](https://github.com/cs9527h/RikkaM/actions/runs/52214192185)（合并提交 `ede1deed1`）四 job 全 success |
| 正式资产 | `RikkaM-4.2.1.apk`、`Rikkahub-M-4.2.1.apk`（同字节）、`mapping-4.2.1.zip`、`SHA256SUMS.txt`、`APK_SIGNING.txt` |
| 大小 / SHA-256 | `19,672,757 B` / `4ce8b8e4a35a1af683ef0446af55c6b28e91432b988f3d97c8c985130bc23fec` |
| 签名 / 升级 | V2 证书 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；0.2.4(v10)→4.2.1(v123) artifact `18018293983` passed（API35 x86_64 模拟器） |
| 正式包性能 | 同机 0.2.4 基线 vs 4.2.1 正式包：冷启动中位 1720→2006 ms、PSS 75,954→78,311 KB、p50 89→85 / p90 117→117 / p95 125→125 / p99 150→150 ms（模拟器，非真机） |

## 1. 候选阶段签名 APK（历史证据，不冒充正式包）

| 字段 | 值 |
|---|---|
| 候选运行 | `RM4 release candidate` run [`52096157166`](https://github.com/cs9527h/RikkaM/actions/runs/52096157166)，job `161086146905` 构建、`161090954810` 覆盖升级，均 success |
| 文件 | `RikkaM-4.2.1.apk` |
| 本地归档 | `/home/user/Doubao/chats/38457721189037826/rm421-evidence/candidate-568c/RM4-release-candidate-apk/RikkaM-4.2.1.apk` |
| 大小 | `19,676,129 B`（上限 25,000,000 B；4.2.0 正式版 19,646,381 B，+29,748 B） |
| SHA-256 | `d7b23ddedadf5ab9a7b6e0033c87dd8259667f61af04b32b574dda6b86fc0e2f` |
| 包名 / 版本 | `com.rikkahub.mate` / `4.2.1` / versionCode `123` |
| SDK / ABI | minSdk `26`，targetSdk `37`，`arm64-v8a` + `x86_64` |
| 签名 | V2 通过，1 signer，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与正式版一致） |
| 覆盖升级 | 0.2.4 (versionCode 10) → 4.2.1 (123) `status=passed`，数据合同校验通过（`RM4-release-candidate-upgrade-screens` artifact `17972851668`） |
| 候选 SHA256SUMS | `docs/acceptance/rm421/APK-SHA256SUMS.txt` |

证据关联说明：候选流水线构建于 `568c56a71`；主 CI 全绿于 `4ef809ab3`。两提交间 `git diff --name-only 568c56a71..4ef809ab3` 仅有 `app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4SurfaceAcceptanceTest.kt`，因此候选 APK 与最终源码生产树一致。最终文档/RM-072 补证提交不修改生产源码，不重建 APK。

## 2. 16 张真实生产场景截图（逐张目视审查）

来源：主 CI run `52098971572` 的 `CI-instrumented-misc` artifact（`17972019173`），`Rm4SurfaceAcceptanceTest.richMedia421ScenariosRenderAndCaptureTenEvidenceScreenshots` 在 API35 x86_64 模拟器真实 Compose 生产路径生成；归档于 `docs/acceptance/rm421/screenshots/`。测试在 misc/rm4-surface 批次 `cases=2 failed=0 errors=0` 通过。

| 文件 | 目视确认内容 | 审查结论 |
|---|---|---|
| `rm421-01-result-controls-light.png` | 轻量 4dp 滑轨 + 20dp 主色圆点、双滑块、精确输入框（24，范围 0–24 V）、主结果 `P = 14.4 W`、次结果 `Q = 28.8 var` | 通过；14.4 未截成 14，圆点可见 |
| `rm421-02-controls-font200.png` | 200% 字号下标题换行、滑块标签与精确输入框自适应，主结果 `P = 14.4 W` 完整（底部受测试宿主系统导航条半透明 scrim 影响偏淡，不是文本截断） | 通过，记录宿主遮罩限制 |
| `rm421-03-chart-dark.png` | 深色主题主结果卡片 + 深色网格/标签/蓝色单系列柱状图 | 通过 |
| `rm421-04-function-plot-tablet.png` | 0.62 density 平板宽度下图表区域、双轴折线与函数波形；因视口变高保留滚动锚点，函数图标题/上沿未完整入镜 | 部分符合；函数波形可见，标题未入镜，记为截图构图限制 |
| `rm421-05-science-plot-narrow.png` | 1.35 density 窄屏下科学绘图、系数滑块（20dp 主色圆点）、图例与操作按钮 | 通过 |
| `rm421-06-table-font200.png` | 200% 字号表格（类别/数值，A/B/C 三行）、表图联动标题在底部；联动柱状图未完整入镜 | 部分符合；表格可读，联动图未入镜，记为截图构图限制 |
| `rm421-07-formula.png` | 长公式普通渲染（分式/根式/积分/求和）与“全屏”入口；同页可见表格/写作区域 | 通过；全屏按钮可点击并由测试断言“公式查看”打开/关闭 |
| `rm421-08-schematic-en.png` | 英文界面下 SVG 示意图（蓝色圆）与 `Full screen view` 按钮 | 通过 |
| `rm421-09-stages-landscape.png` | 320×200 横屏容器实际截到长公式尾部，未截到阶段内容；阶段内容在同批次 11 图中可见，且测试执行“下一阶段/上一阶段”并通过 `P = U I` 断言 | 截图构图不符合命名；阶段功能交互由测试断言覆盖，记为截图待重拍项 |
| `rm421-10-reading-surface.png` | 4.2.1 完整阅读表面顶部：标题、结果主次、参数滑块、精确输入、操作按钮、对照图表入口 | 通过 |
| `rm421-11-progress-stats.png` | 实际可见 SVG 示意图、阶段教学进度/阶段芯片/`U = 12 V, I = 3 A`、公式、上一/下一阶段，以及阅读进度标题与 `48.9%` 开头 | 部分符合；阶段教学有可见证据，阅读统计图表下半未入镜 |
| `rm421-12-normal-distribution.png` | 实际可见阅读进度 `48.9%`/`已读 1195 章`/`已完成 1195 章 · 剩余 1251 章 · 总量 2446 章` 与“每周阅读时长”统计直方图 | 符合“阅读进度与统计”，但文件名与正态分布不符 |
| `rm421-13-step-function.png` | 实际可见正态分布 PDF/CDF 双轴曲线与均值 μ、标准差 σ 滑块 | 符合“正态分布”，文件名与阶跃函数不符 |
| `rm421-14-time-series.png` | 实际可见正态分布尾部 + 阶跃函数 `floor(x)`（不跨点阶梯） | 符合“阶跃函数”，文件名与时间序列不符 |
| `rm421-15-long-answer-code.png` | 实际可见时间序列尾部 + “普通长回答、代码与写作”标题、结论段落、Python 代码块（带复制）、写作草稿与本地草稿提示 | 符合长回答/代码/写作；时间序列仅尾部入镜 |
| `rm421-16-multiturn-rich.png` | 第二轮“参数联动复核”：独立参数 `U2=12 V`、`I2=1.2 A`，主结果 `P2 = 14.4 W` | 通过；第二轮由 `7.2 W` → SetProgress 12 V → `14.4 W` 断言通过 |

总体：16 张 PNG 全部生成且非空；十类场景内容均至少在一张截图中可见，但 04/06/09/11~14 存在“滚动锚点停在目标区块上方、目标偏下或文件名与画面错位”的截图构图问题（测试宿主滚动定位所致，非生产 UI 缺陷，9/11~14 的测试断言均通过）。截图由本 Agent 目视自审，不是独立第三方审查。真实操作录屏 MP4 未生成：现有 CI 仅归档模拟器 PNG，无录屏步骤，记为环境限制。

## 3. 4.2.0 vs 4.2.1 六组并排对照图

4.2.0 基线来自 tag `v4.2.0`（提交 `b7b69b2d1`）的 `CI build` run `52090450184` 全部 success 的 `CI-instrumented-misc` artifact；4.2.1 来自最终 run `52098971572` 同测试夹具截图。归档于 `docs/acceptance/rm421/compare/`：

1. `01-主结果与参数滑块.png`：4.2.0 粗滑轨/竖条 thumb/无 hero 结果 → 4.2.1 4dp 轻量滑轨、20dp 主色圆点、`I = 3 A` hero 结果卡片。
2. `02-浅色200%字号.png`：200% 字号下 4.2.0 与 4.2.1 的控件/结果排版对照。
3. `03-深色界面.png`：深色主题对照。
4. `04-表格与参数联动.png`：表格/结果/滑块区域对照。
5. `05-阶段式教学.png`：阶段进度条、芯片、上一/下一阶段按钮对照（4.2.0 截图底部同样受测试宿主系统导航条 scrim 影响）。
6. `06-长公式与全屏入口.png`：公式面板与按钮对照。

## 4. 正确性、交互与计算联动测试核实

- **48dp 触控与语义**：`Rm4SurfaceAcceptanceTest.richMedia421ScenariosRenderAndCaptureTenEvidenceScreenshots` 断言 `电压 U：` 仅有 1 个语义节点、未裁剪高度 ≥48dp；在 48dp 容器顶部 `y=2px` 真实点击后 `电压 U = 12 V` 消失，证明真实指针命中区覆盖整个 48dp 容器而非仅 20dp 视觉 thumb；随后 `SemanticsActions.SetProgress(12f)` 恢复 12 V。上述测试在主 CI misc 批次 `cases=2 failed=0` 通过。
- **滑块拖动**：生产 `Rm42ParameterSlider` 在 48dp 容器 `pointerInput` 中实现 `awaitEachGesture`：单击按落点取值，移动超过 `touchSlop` 后按 `dx/usableWidth × (max-min)` 连续更新并 `snapRm42SliderValue` 吸附；本轮最新 CI 没有独立的滑动拖拽仪器化断言（验收测试只覆盖边缘点击 + SetProgress），列为测试缺口，未宣称拖拽有专属自动化通过。
- **精确输入**：`Rm4DisplayFormatTest` JVM 5 tests 全部通过（解析 `" 14.4 "`、逗号小数 `"1,2"`、越界 24.01、abc、NaN、Infinity）；截图 01/02 显示精确输入框 24 与 0–24 V 范围。
- **图表交互**：`Rm4ChartViewportTest` 4 tests 全部通过（缩放 1..4、边界居中、平移裁剪、双指手势合成/重置）；仪器化测试点击 `rm4-chart-fullscreen-button` 断言 `rm4-chart-fullscreen` 画布出现并关闭；阶段、公式全屏打开/关闭、英文 `Full screen view` 断言同测试通过。`Rm4ResultLayoutTest` 5 tests 全部通过。
- **计算联动与精度**：同一仪器化测试断言 `P = 14.4 W`、`Q = 28.8 var` 存在且 `P = 14 W`、`P_repeat` 不存在；第二轮切换到独立文档后初始 `P2 = 7.2 W`，`SetProgress(12f)` 后 `P2 = 14.4 W`；`Rm4ScienceEngineTest` 17 tests 全部通过；`Rm42DesignContractTest` 5 tests 全部通过。
- **阶段与公式**：`Rm4RichMedia411AcceptanceTest` 在主 CI 通过，断言阶段 1/2 selected 状态、标题唯一、公式复制后“已复制”；图表全屏、表格/SVG 入口存在。
- 主 CI 其余结果：`Build, test and lint` success（JVM 单测、Android 编译、Lint）；`Instrumented tests` success（含长会话/内存等批次）；`Instrumented tests (guards)` success；`Instrumented tests (pr-only gates)` success；`CI-memory-verification`、`CI-code-block-interaction` 等 artifact 已生成。无任何测试失败/门禁放宽。

## 5. 性能对照（4.2.0 vs 4.2.1，API35 x86_64 模拟器）

数据来源：4.2.0 专用 run [`52099115383`](https://github.com/cs9527h/RikkaM/actions/runs/52099115383) 的 `perf-summary.json`（candidate 字段为 4.2.0 正式树重建包）；4.2.1 run `52096157166` 的 `perf-summary.json`（candidate 字段为 4.2.1 候选）。两份文件的原 `baseline` 字段均为流水线固定的 0.2.4，不作为本表跨版本基线。归档于 `docs/acceptance/rm421/perf/`。

| 指标 | 4.2.0 | 4.2.1 | 差异 |
|---|---|---|---|
| 冷启动中位（5 次 am start -W） | 1951 ms（1755/2105/1720/1951/2144） | 2208 ms（1850/2208/2288/2041/2238） | +257 ms（+13.2%） |
| 启动后总 PSS | 81,284 KB | 79,204 KB | −2,080 KB（−2.56%） |
| Java Heap / Native Heap | 31,692 / 11,744 KB | 33,152 / 11,800 KB | +1,460 / +56 KB |
| 渲染帧数 / janky | 92 / 91 | 87 / 85 | 样本不同，仅参考 |
| 帧耗时 p50 / p90 / p95 / p99 | 85 / 121 / 150 / 500 ms | 89 / 113 / 129 / 150 ms | 模拟器单次 swipe 采样波动大 |

长会话/窗口 PSS 序列（`chat-window-regression` 同配置 API35 x86_64，两个独立 run：4.2.0 `52099112413`，4.2.1 `52099146414`，均 success）：

| 序列 | 4.2.0 平台值/尾值 | 4.2.1 平台值/尾值 | 结论 |
|---|---|---|---|
| `session-rounds`（万节点 12 轮） | 第 6~11 轮 355,854→355,818 KB，尾轮增量 0/-24 KB；峰值 363,057 | 第 6~11 轮 356,054→356,014 KB，尾轮增量 0/0 KB；峰值 361,736 | 均收敛；尾值差 +196 KB（+0.06%） |
| `page-entry-exit`（8 轮开合） | 尾值 347,950 KB | 尾值 349,688 KB | +1,738 KB（+0.50%） |
| `state-machine-pass1/pass2` | 352,746 KB 稳定 | 352,938 KB 稳定 | 极差 40 KB，稳定 |
| `trim-probe` | 平台 355,814 KB | 平台 356,006 KB | +192 KB（+0.05%） |

限制（不得当作真机结论）：以上为 GitHub Actions 上两次独立模拟器 job（同镜像/同 API35 x86_64/同脚本，但不是同一 emulator 实例内严格 A/B），含模拟器调度抖动；缺少真机冷启动/耗电/温升、快速连续拖动滑块帧率、多图表高负载交互与流式生成帧稳定性专项基准；4.2.0 正式发布时曾出现 `ChatSessionMemoryPssTest` 单轮 PSS 增量 3148 KB 超 2048 KB 门禁并原样重试通过的历史，本轮 4.2.0 与 4.2.1 两个 dispatch run 均通过同一门禁、未放宽阈值，但不宣称已证明无内存泄漏或 P99 完全可重复。

## 6. RM-072 历史修复证据审计

本地对 `origin/master..HEAD` 执行 `python3 scripts/ci/audit_fix_coverage.py --strict` 发现 3 个修复型提交缺少同提交测试/豁免：`14f680dff`（滑块语义外置）、`568c56a71`（20dp 圆点可见性）、`9d1e2e40e`（提示词技术详情折叠语义）。已在 `scripts/ci/rm072_exceptions.tsv` 补充真实存在的回归证据映射（`Rm4SurfaceAcceptanceTest.kt`、`scripts/test_rm421_rich_media_contracts.py`、`Rm4RichUiPromptTest.kt`），并在 `scripts/test_rm421_rich_media_contracts.py` 新增源码契约锁定 `disabledThumbColor = Rm42Design.sliderThumbBorderColor` 与 20dp `thumbSize`；未改审计规则、未降门槛。补证后本地 `--strict` 输出：`PASS — 6 个修复型提交均带测试或显式豁免`。

## 7. 剩余问题与未验收项（如实记录）

1. **截图构图**：04/06/09/11~14 的目标区块滚动定位/文件名有错位，9/11~14 画面为相邻场景；测试断言与功能通过，但证据截图建议后续单独重拍（不涉及生产缺陷，本轮未重跑已通过的 CI）。
2. **滑块拖拽专项断言缺失**：本轮有 48dp 高度、单语义节点、顶部边缘点击、SetProgress 与精确输入解析测试；无单独 swipe 拖动仪器化用例。
3. **录屏缺失**：未生成 MP4 操作录屏，CI 仅归档 PNG。
4. **性能局限**：4.2.0/4.2.1 为同配置不同模拟器实例；无真机冷启动/耗电/温升、连续拖动滑块帧率、多图表交互与流式生成专项性能数据；长会话内存仅模拟器证据。
5. **环境未验收**：真机安装/覆盖升级/交互、TalkBack 人工朗读、九语言人工走查、真实弱模型 API 多轮生成、独立第三方审查均未验收；所有截图与审查由本 Agent 自审。
6. **发布状态**：PR #877 已合并，v4.2.1 已于 2026-12-28 正式发布，官网/README/国内镜像已同步；未启动 4.2.2。GitHub Release 正文候选期说明已仅修正文案（资产哈希不变）；APK 内嵌 `updates.json` 与镜像 manifest 保留发布时文案，不重建已发布 APK。