# RikkaM 4.1.0 原生智能富媒体截图验收目录（候选，未发布）

- 源码提交：`6911f23c71755cc82d6f68822e0483ca188898d1`（分支 `feat/native-rich-media`，Draft PR #873）。
- 证据来源：GitHub Actions `CI build` run **`51752212787`**，`Instrumented tests (misc)` job **`159987591752`**，artifact `CI-instrumented-misc`（artifact ID **`17836456013`**，1,458,405 B），归档路径 `rm4-surface/screenshots/`。
- 执行用例：`Rm4NativeRichMediaAcceptanceTest` 4/4 通过：
  - `toolDisabledPlainTextModelRendersNativeRichMediaAndLocalCalculation`
  - `mixedSubjectsEnglishStreamingWeakModelAndMarkdownFallbackRenderInChat`
  - `nativeRichMediaAdaptsToFoldableTabletLandscapeAndDoubleFontScale`
  - `chartPaletteCustomColorsProgressAndCategoryAxisRenderNatively`
- 同 job 汇总：21 个测试批次共 **70 个仪器化用例通过、0 失败、0 错误、0 assumption skip**；失败过的 `chartPaletteCustomColorsProgressAndCategoryAxisRenderNatively` 本次已实际通过（`INSTRUMENTED_TEST_PASSED`）。
- 图片规格：14 张均为 API35 模拟器测试窗口输出的 320×640 / 320×374 / 320×240 / 320×160 PNG；生成后逐张目视审查（不是仅检查文件存在）。
- 审查性质：由同一 Agent 在同一环境完成，**不构成独立第三方视觉审查，也不等同于真机/平板/折叠屏人工走查**。

## 逐张审查记录

| 截图 | 场景与测试覆盖 | 实际观察 | 结论 |
|---|---|---|---|
| [rm4-native-410-plain-model-top.png](rm4-native-410-plain-model-top.png) | 关闭全部工具能力的纯文本模型输出；普通 Markdown 表格、同组 `science_calc` + `science_plot` 共享参数 | 首屏正文与公式表格完整；`本地自动计算` 内 `电压 = 12 V`、`电阻 = 4 Ω` 两个共享滑块、公式 `I = U/R`、结果 `I = 3` 依次排列；滑块视觉高度比早期紧凑但仍可操作；页面无 JSON/`blocks`/采样日志。 | 通过 |
| [rm4-native-410-parameter-linked.png](rm4-native-410-parameter-linked.png) | 同一组共享参数修改：电阻从 4 Ω 调到 8 Ω | 电阻滑块与标签更新为 `8 Ω`，本地结果同步变为 `I = 1.5`，图表纵轴刻度由 6 降为 3；仍只出现一组滑块，无重复标题/重复图表。 | 通过 |
| [rm4-native-410-flow-table.png](rm4-native-410-flow-table.png) | 普通 Markdown Mermaid 流程图与键值数据卡片 | 流程图转原生三步卡片 `1. 输入 12 V` → `2. 电阻 4 Ω` → `3. 输出 3 A`，箭头与间距清晰；下方数据卡片显示 `输入电压 12 V`、`电阻 4 Ω`；底部 `结果` 文字落在测试宿主系统导航栏 scrim 区域而发淡（同文档下一张卡片/表格在滚动区下方，该帧未完整显示），无重叠或崩溃。 | 通过（记录底部系统栏遮罩） |
| [rm4-native-410-streaming-pending.png](rm4-native-410-streaming-pending.png) | 流式输出中未闭合 `rm4-ui` 围栏的普通文本回退 | 正文 `Reading notes / 阅读示例` 与 `A 12 V supply across a 4 Ω resistor gives 3 A.` 正常显示，下方仅显示 `正在生成交互内容...`，未泄漏半截 JSON；页面空白区域为流式尚未结束的正常状态。 | 通过 |
| [rm4-native-410-english-subjects-top.png](rm4-native-410-english-subjects-top.png) | 英文多学科 + 弱模型容错：公式编号、共享交互参数、函数图 | `E = mc²` 公式与 `eq-energy` 编号、`Mixed subjects` 组内 `Voltage = 12 V` / `Resistance = 4 Ω` 滑块、公式 `I = U/R` 与结果 `I = 3` 完整；英文轴标题与曲线正常；记录轻微既有本地化限制：公式下方编号前缀仍显示中文 `编号:`。 | 通过（记录轻微本地化限制） |
| [rm4-native-410-english-chart.png](rm4-native-410-english-chart.png) | 英文函数图、化学式与通用分类柱状图 | 函数图 `Current (A)` / `Voltage (V)` 轴标题与图例 `x/R` 正常；化学式 `2H₂ + O₂ → 2H₂O` 原生渲染；`Lab results` 柱状图使用模型/调色板蓝色、轴 `Score (pts)`、分组 A/B，无无意义数字横轴；底部 `Group` 位于系统导航栏 scrim 下略淡，无重叠。 | 通过 |
| [rm4-native-410-foldable-dark.png](rm4-native-410-foldable-dark.png) | 折叠屏外屏宽度约 444dp + 深色主题（`Density(0.72f)`，320×374 像素） | 深色背景下正文、标题、两个滑块、公式、结果与操作行对比度正常，无横向裁切或重叠；图表区域显示 `采样计算中...` 占位，说明该帧截取时后台采样尚未完成，不能据此宣称已观察到折叠屏深色最终曲线；占位容器本身无破版。 | 通过（记录异步占位限制） |
| [rm4-native-410-tablet-light.png](rm4-native-410-tablet-light.png) | 平板宽度 640dp + 浅色主题（`Density(0.5f)`，320×240 像素） | 滑块、公式、结果与操作行随宽度横向拉伸，浅色方案文字/控件对比度正常，无黑字或横向裁切；下方函数图可见轴与曲线；测试窗口像素较小，仅证明 640dp 约束布局，不等同真实平板人工走查。 | 通过（自动化宽屏约束） |
| [rm4-native-410-landscape-light.png](rm4-native-410-landscape-light.png) | 横屏 640×320dp 浅色约束（`Density(0.5f)`，320×160 像素） | 正文、标题、共享滑块、公式、结果与三枚操作按钮在 320dp 高窗口内紧凑排布，未出现文字/公式/按钮重叠或横向溢出；图表需向下滚动，不在该帧。 | 通过 |
| [rm4-native-410-200font-dark.png](rm4-native-410-200font-dark.png) | 普通手机宽度 + 深色 + 200% 字号 | 正文自然换行，标题、两个滑块标签（`电压 = 12 V`、`电阻 = 4 Ω`）、公式与 `I = 3` 清晰可读，操作按钮自动换行无重叠；下方函数图可见；底部灰白带为测试宿主系统导航栏 scrim，不是布局缺陷。 | 通过（记录系统栏遮罩） |
| [rm4-native-410-chart-pie-colors.png](rm4-native-410-chart-pie-colors.png) | 饼图模型指定三色 `#1D4ED8/#B91C1C/#047857` | 饼图三块扇区颜色区分明显且与图例（研发/市场/运营）一致，没有退化为单色圆；标题与图例紧凑，无重复图表；下方环形图开头正常。 | 通过 |
| [rm4-native-410-chart-donut-multiseries.png](rm4-native-410-chart-donut-multiseries.png) | 环形图多系列数据（阅读/运动/睡眠）各自指定颜色 | 环形图三色扇区与 `100 合计` 中心文案正确，图例三色区分清楚；下方下一张环形进度图 `75% 进行中` 完整可见；底部下一块文字落入系统导航栏 scrim 区域发淡，属测试视口边界。 | 通过 |
| [rm4-native-410-chart-progress.png](rm4-native-410-chart-progress.png) | 环形进度图 + 线性进度条 + 分类柱状图；本轮根因修复重点 | 环形进度 `75% 进行中`，说明 `已完成 3 项 · 剩余 1 项 · 总量 4 项`；线性进度条 `课程学习 / 接近完成 / 75%` 完整居中显示，填充条为饱和 `#B45309` 且未被底部系统导航栏 scrim 洗淡，`已完成 18 课时 · 剩余 6 课时 · 总量 24 课时` 清晰；下方 `月度销量` 柱状图使用紫色并显示一月/二月/三月与 `类别` 轴，没有数字横轴；页面无 `COMPUTED`/`采样计算中`/`blocks`。底部 `局部放大` 位于系统栏 scrim 下略淡。 | 通过（本轮根因修复验证图） |
| [rm4-native-410-chart-categorical.png](rm4-native-410-chart-categorical.png) | 分类柱状图与分类折线图（非数值标签） | 柱状图底部可见一月/二月/三月与 `类别`；折线图 `季度趋势` 使用模型指定青色 `#0E7490`，横轴 Q1/Q2/Q3 与 `类别` 标签完整，纵轴 `指数`，无无意义数字横坐标；两张图均带“局部放大”，无重复标题/组件。 | 通过 |

## 横向结论与限制

- **本轮根因修复**：`chartPaletteCustomColorsProgressAndCategoryAxisRenderNatively` 原先失败并非颜色解析/调色板映射错误，而是测试用 `performScrollTo()` 把线性进度条留在视口底部约 48px 的系统导航栏 scrim 下，导致截图合成像素被洗淡、匹配不到 `#B45309`。现已用根视图 `ScrollBy` 将待采样节点显式滚动到测试视口中心并断言处于安全采样带，同时为最后一张图增加底部滚动余量；像素断言标准（RGB 容差 12、`minPixels=20`）保持不变，修复后截图与断言均实际通过。
- **共享参数/去重**：纯文本模型与英文场景均只出现一组 `电阻/Resistance` 滑块，同组计算与绘图联动；修改参数后结果与曲线刻度同步更新。
- **配色与图表选择**：饼图/环形图/柱状图/折线图模型指定颜色均清晰可辨且不单色化；环形/线性进度、分类轴、单位与状态文案均按意图渲染，未堆叠重复大型图表。
- **内部技术信息**：截图中未出现 JSON、`COMPUTED`、日志或采样状态（流式占位 `正在生成交互内容...` 与折叠屏异步占位 `采样计算中...` 为用户可见进度提示，不是协议/日志泄漏）。
- **已知限制（不虚报）**：
  - 全部为 API35 模拟器自动化截图；无真实外部模型 API 调用截图（模拟生产提示词注入与普通文本模型回复），无真机/平板/折叠屏人工走查或独立第三方视觉审查。
  - `foldable-dark` 帧中图表处于异步采样占位，未展示折叠屏深色最终曲线；`flow-table` 帧中表格未进入当前滚动视口；`english-subjects-top` 出现既有 `编号:` 中文前缀；`tablet-light`/`landscape-light` 由 `Density(0.5f)` 构造且像素字体较小；多张图底部可见测试宿主系统导航栏 scrim（浅淡文字/按钮），均非内容重叠或裁切缺陷。
  - 真实设备性能/耗电、TalkBack 真人朗读、真实 API Key 与独立第三方审查仍按既有口径保留为未验收。
- **状态**：4.1.0 仍为候选，PR #873 保持 Draft；未经用户批准不得合并 master、不得创建 Release、不得修改国内更新源/官网/应用内更新正式版本或覆盖历史 Release。

## 候选与升级证据索引

- 候选 artifact：`RM4-release-candidate-apk`（artifact ID `17836068156`），run **`51752205038`**，build job **`159987473780`** success。
- 覆盖升级 artifact：`RM4-release-candidate-upgrade-screens`（artifact ID `17836790492`），run `51752205038`，upgrade job **`159993331118`** success。
- 候选 APK：`RikkaM-4.1.0.apk` **19,621,477 B（19.6 MB，<25,000,000 B）**，SHA-256 **`409b05b2c39aad836e46fc97d0cb292905bbc4c55962df473406ce8af95b8940`**；`apksigner` V2 通过、证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`aapt2` 确认 `com.rikkahub.mate`、4.1.0/120、minSdk 26、targetSdk 37、`arm64-v8a x86_64`；0.2.4(v10)→4.1.0(v120) `signed-upgrade-data.json` `status=passed`。

## 截图 SHA-256

```text
471be36cb53240e1c109d44c866110114782454956a4a8a40d04834902b233d9  rm4-native-410-200font-dark.png
99c8811044c977ef905d6604f050435e0525767b25aaef04c3ab99bbac52d6d8  rm4-native-410-chart-categorical.png
eb7ed998aa65f9d2e129f3afa52e14d7332b87c5926e58197558fd84c6671ce1  rm4-native-410-chart-donut-multiseries.png
68841ef822f362686405d32daad4391b60a97bf954fd411edd8721a151552d8d  rm4-native-410-chart-pie-colors.png
dcac2ca67bf57132708710d26f73718eb3143bd4387c15260aeac6dc8f81775d  rm4-native-410-chart-progress.png
acf5d9946646964920b27c76e2d239a76ba2f6bf0a650d3bf9bede8ea07015b4  rm4-native-410-english-chart.png
560882b69014aa6ac6d2cfcedb8e8e07e034067f59e0bff17b329be6555b3081  rm4-native-410-english-subjects-top.png
3e1486c0941ee65c7f5d58c4eb26d2514c9d5a810fdbaff82663bc59a5e30412  rm4-native-410-flow-table.png
181a0fb880e3c45dc6af94a8e3e137a0cadf527b1ff9d8dc284a5b3f4f455783  rm4-native-410-foldable-dark.png
ab9cb5a18ee907dbac9dad05eee5f54f2b0f937e309abb83b21cf67d6c170c6c  rm4-native-410-landscape-light.png
fbb36bbbfd0540c3373f504a3c40308025fcb7f62bff9727d03a94d59067a5ba  rm4-native-410-parameter-linked.png
5e17e45a3049cddd2dad8c8759bb590e5e16f3ec92a71c0f00b3daed4413ffe9  rm4-native-410-plain-model-top.png
f68c96621cc7248e225bdbf03fb24bb8679082b912022ee72e0dcff054a33764  rm4-native-410-streaming-pending.png
53077c5657d0bf1061f8d41ed9fd7438ce2ed3ca2b16eb518d0ff3e3585deaf4  rm4-native-410-tablet-light.png
```