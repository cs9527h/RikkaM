# RikkaM 4.1.1 实现说明与本地验证记录

## 设计边界

- 沿用 4.1.0 原生富媒体生产链路：`ChatRequestFactory` 默认注入 → `Rm4RichUiPrompt` → 模型文本 → `Rm4NativeRichMedia` 本地解析/修复/校验 → `Rm4SemanticLayout` → `Rm4RichRenderer`。不新增模型请求、不依赖 Function Calling、不把本地渲染伪装成工具调用。
- 所有新协议字段都经过 `Rm4RichProtocol.validate`；未知/非法字段安全降级，不把模型输出当可信程序。内部计算保持 Double 精度，展示层统一格式。

## 文件改动（提交 `47ba3f1d3`）

| 文件 | 改动 |
|---|---|
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormat.kt` | 重写有效数字 `number`；新增 fixed/percent/percentValue/scientific/engineering/siPrefix/localized/approximate/quantity；保留 `parameterLabel`/`trimNumber` |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemantics.kt` | 新增纯 Kotlin 图表语义：`Rm4ChartAxisSide`、`parseAxis`、`seriesMeta`（语义/表达式/未命名/右轴标注）、`axisTitle/axisUnit/axisLabelWithUnit/valuesForAxis/seriesForAxis/axisRange` |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol.kt` | `y2Label/y2Unit`、`series.axis/unit`、`parameter/variable.id`（末尾追加兼容位置构造）；axis 校验、通用图表系列≤8、ID 正则/去重、`stages`/`stage` 2–8 项与非嵌套校验 |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4SemanticLayout.kt` | `Rm4SemanticControl.id/stateKey`；控制项去重、参数名与自动组按 stateKey |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichUiPrompt.kt` | 4875 字符（≤5000）：客户端数值格式、双轴/单位、语义系列名、参数 ID、stages |
| `app/src/main/java/me/rerere/rikkahub/data/ai/rm4/Rm4NativeRichMedia.kt` | parameters 转 `Rm4ScienceVariable` 透传 `id` |
| `app/src/main/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichRenderer.kt` | 控制器 `stateKeys`；进度 `percentValue`；`RichChart` 双轴图例/范围/缩放/命中/刻度/标题/语义；`RichMathBlock` 轻量复制 chip + 无障碍；`RichStages`；`stages/stage` 分支 |
| `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4DisplayFormatTest.kt` | 新单测 |
| `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4ChartSemanticsTest.kt` | 新单测 |
| `app/src/test/java/me/rerere/rikkahub/data/ai/rm4/Rm4RichProtocol411Test.kt` | 新单测（协议/语义布局/提示词） |
| `app/src/androidTest/java/me/rerere/rikkahub/ui/components/rm4/Rm4RichMedia411AcceptanceTest.kt` | 新生产路径仪器化验收（进度/双轴/stages/公式 chip + 截图） |
| `scripts/test_native_rich_media_411_contracts.py` | 源码级契约守卫 6 项 |
| `.github/workflows/daily-build.yml` | `rm4-surface` 批次加入 `Rm4RichMedia411AcceptanceTest`（类清单 + 期望 FQCN） |

## 本地离线验证（未运行 app Gradle）

- 工具链：Gradle 缓存 `kotlin-compiler-embeddable-2.4.21.jar`、`kotlin-stdlib-2.4.21.jar`、`kotlinx-coroutines-core-jvm-1.10.2.jar`、`kotlinx-serialization-{core,json}-jvm-1.11.0.jar`、`kotlin-serialization-compiler-plugin-embeddable-2.4.21.jar`、`annotations-23.0.0.jar`、JUnit 4.13.2、hamcrest 1.3、`android-37.2/android.jar`；输出 `/tmp/rm411-unit-classes`。
- 编译源：`Rm4RichProtocol/Rm4Interactive/Rm4PlotMath/Rm4ChartSemantics/Rm4DisplayFormat/Rm4SemanticLayout/Rm4RichUiPrompt/Rm4NativeRichMedia/Rm4Science/Rm4ScienceOperations/Rm4Symbolic/Rm4OptionalPack/Rm4ScienceCapabilityRegistry/Rm4SubjectModuleRegistry` + 4 个 JVM 测试类。
- 结果：**36 tests OK，0 失败**（在字段顺序调整与 `id` 透传后复跑；新增常量系列零跨度非 NaN 行为断言）。
- Python 静态/契约门禁：`python3 -m unittest discover -s scripts -p 'test_*.py'` **522 tests OK**；`check_version_consistency.py`（4.1.1/121，updates.json 105 条）、`ci/check_rm4_i18n.py`（108 keys × 8 locales）、`check_brand_consistency.py`、`ci/check_workflow_permissions.py`、`ci/dead_code_scan.py --check-baseline`（基线外新增 0）全部通过。

## 最终验证

### 本地离线 Kotlin（未运行 app Gradle）

- 命令环境：JDK 11 运行 `kotlin-compiler-embeddable 2.4.21`，`-jvm-target 11`，真实依赖 + JUnit 4.13.2；输出 `/tmp/rm411-unit-classes`。
- 结果：`OK (36 tests)` — `Rm4DisplayFormatTest`、`Rm4ChartSemanticsTest`、`Rm4RichProtocol411Test`、`Rm4NativeRichMediaTest`（4.1.1 新增 17 个测试 + 4.1.0 既有 19 个）。
- Compose `Rm4RichRenderer.kt` 与 `Rm4RichMedia411AcceptanceTest.kt` 未在本机编译（遵循“本地禁止运行 app Gradle”约束），依赖 GitHub CI 首次编译与仪器化验证。

### Python 门禁

- `python3 -m unittest discover -s scripts -p 'test_*.py'`：522 tests，OK。
- 其中因 4.1.0 官网同步把 `3.5.0` 挤出 8 条时间线导致 4 个基线测试写死旧版本号失败，本轮将它们改为从当前官网时间线/fixture 动态推导（未改官网文件、未放宽 8 条上限与“缺发布说明必须报错”的门禁；`test_chart_coordinate_fallbacks_avoid_nan_or_zero_span` 适配图表区间收敛到 `Rm4ChartSemantics.axisRange`，并用新增 Kotlin 常量系列行为断言补强零跨度保护）。见提交“修复 4.1.1 版本与契约测试基线适配”。
- `check_version_consistency.py`：`versionName=4.1.1 versionCode=121 updates.json 条目数=105`。
- `ci/check_rm4_i18n.py`：PASS（108 keys × 8 locales）。
- `check_brand_consistency.py`：PASS。
- `ci/dead_code_scan.py --check-baseline`：基线外新增 0。
- `ci/check_workflow_permissions.py`：OK。

### 待 CI / 设备验证（如实记录，不虚报）

- GitHub Actions `CI build`（含 JVM 单测、Android Lint、`rm4-surface` 仪器化与截图）、`RM4 release candidate` 签名候选与覆盖升级、`APK size`：待推送后记录实际 run 链接与结果。
- 4.1.0 vs 4.1.1 性能对照：待 CI/模拟器或真机测量；未测得前不宣称提升。
