# RikkaM 4.0.2 富媒体体验专项截图验收目录（候选，未发布）

- 源码提交：`3a7dc7fa21c204a15c972ce44414ae3358db5744`（分支 `ux/4.0.2-rich-media`，Draft PR #872）。
- 证据来源：GitHub Actions `CI build` run `51621534010`，`Instrumented tests (misc)` job `159558434297`，artifact `CI-instrumented-misc`（artifact ID `17783635912`，1,046,971 B），归档路径 `rm4-surface/screenshots/`。
- 执行用例：`Rm4Ux402AcceptanceTest` 3/3 通过：
  - `semanticGroupsShareControlsFoldTechnicalInfoAndSupportThreeDisplayModes`
  - `rendersAtTabletWidthDarkThemeAndDoubleFontScaleWithoutCrash`
  - `genericChartRendersAxesLegendZoomAndTouchDataHint`
- 同 job 汇总：66 个仪器化用例通过、0 失败、0 assumption skip；其中 `Rm4LongSessionStressTest` 1/1、`Rm4OfflineOcrEndToEndTest` 5/5、`Rm4OptionalPackEndToEndTest` 1/1、`Rm4SurfaceAcceptanceTest` 1/1、既有 `Rm4UxAcceptanceTest` 2/2。
- 图片规格：8 张均为 API35 模拟器测试窗口输出的 320×640 RGBA PNG；生成后逐张目视审查（不是仅检查文件存在）。
- 审查性质：由同一 Agent 在同一环境完成，**不构成独立第三方视觉审查，也不等同于真机/平板人工走查**。

## 逐张审查记录

| 截图 | 场景与测试覆盖 | 实际观察 | 结论 |
|---|---|---|---|
| [rm4-ux-402-comfortable-top.png](rm4-ux-402-comfortable-top.png) | 默认“舒适”模式，320dp 普通手机宽度；知识点分组、共享参数与科学绘图 | 顶部串联电路说明完整；`欧姆定律联动` 标题只出现一次；电阻/电流/温度 3 个共享滑块、`高级参数（2）` 折叠入口、公式 `U = I · R` 与结果 `U = 8.00 V` 同组连续排列；操作行（复制结果/恢复默认/计算详情）之后紧接科学绘图，坐标轴、刻度、旋转的 `电压 U (V)` 轴标题、`电流 I (A)` 横轴标题和线性曲线清晰。未见重复标题、重复滑块或重复图表。 | 通过 |
| [rm4-ux-402-technical-details.png](rm4-ux-402-technical-details.png) | 展开“技术详情”，核验 JSON/采样/日志默认收纳 | 折叠标题行写明“技术详情 / 采样过程、计算日志与原始 JSON 默认收起”，展开后操作行变为“收起”；展开区实际可见“计算状态：已完成 200 点采样。”、原始 `json` 围栏 `{"blocks":[{"type":"science_plot"}]}` 以及“采样状态 / 后台本地确定性采样 200 点”。技术信息未混入正文，展开内容在滚动视口内可读（底部淡出为滚动边缘提示）。 | 通过 |
| [rm4-ux-402-chart-zoomed.png](rm4-ux-402-chart-zoomed.png) | 科学绘图局部放大 1.3×；紧凑按钮行换行 | 放大后横轴刻度收敛为 1..4、纵轴为 2/4/6/8，曲线清晰，出现缩小/重置相关按钮；“图表详情”已完整换到下一行，不再被按钮宽度挤成两行或裁切。仅见“1.3×”倍率文字在顶部与按钮基线略偏上，无重叠、无遮挡。 | 通过（记录轻微排版观感） |
| [rm4-ux-402-concise.png](rm4-ux-402-concise.png) | “简洁”模式 | 仅直接展示 2 个主参数，其余收进 `高级参数（3）`；图表高度较舒适模式更矮，信息更紧凑，但坐标轴、刻度、轴标题与图例仍完整，无重叠或裁切。 | 通过 |
| [rm4-ux-402-professional.png](rm4-ux-402-professional.png) | “专业”模式 | 5 个参数全部直接展示且不再出现“高级参数”折叠行；右侧出现行内“已计算”状态；图表高度更大（248dp），在 320dp 宽度下字段/按钮不重叠、不越界。 | 通过 |
| [rm4-ux-402-tablet-dark.png](rm4-ux-402-tablet-dark.png) | 640dp 宽约束 + 深色主题；通过 `Density(0.5f)` 构造宽屏约束并用断言确认实际宽度 ≥600dp | 滑块、结果与图表随宽度横向拉伸；技术详情折叠行右侧“展开”对齐清晰；深色背景对比度正常，无黑字或横向裁切。备注：测试窗口像素仍为 320×640、字体像素较小，顶部因前置滚动到组标题而略过首句；底部灰带为测试宿主系统导航栏 scrim，不是内容缺陷。该图仅证明 640dp 约束布局，不等同真实平板像素级走查。 | 通过（自动化宽屏约束） |
| [rm4-ux-402-200font-light.png](rm4-ux-402-200font-light.png) | 320dp 普通手机宽度 + 浅色主题 + 200% 字号 | 段落自然换行，标题、前两个滑块、公式与结果均可读，操作按钮自动换行为两行，无重叠或横向裁切；单屏下方可继续滚动到图表。备注：第三个滑块标签受 320dp×200% 文本宽度限制显示为“温度 = 25.00 …”，单位被省略号截断（滑块本体与交互仍可用，语义节点保留完整标签）；作为已知轻微视觉限制记录，不宣称 200% 下所有长标签完整展示。 | 通过（记录轻微视觉限制） |
| [rm4-ux-402-generic-chart.png](rm4-ux-402-generic-chart.png) | 通用折线图（非电力电子专属）：标题、轴标题/单位、图例、触摸数值提示与局部放大 | 标题“电阻随温度变化”仅一次；纵轴标题/单位 `电阻 (Ω)`、横轴标题 `序号`、刻度 0..4、图例“电阻”完整；点按数据点后显示 `2 · 电阻 = 3.00` 与语义“图表触摸提示”，并提供“局部放大”按钮；画面未混入 JSON、采样状态或日志文字。 | 通过 |

## 横向结论与限制

- **共享参数与去重**：同组内重复标题、重复滑块、重复图表已消失；计算组与图表共享参数状态。自动分组/去重规则由 `Rm4SemanticLayoutTest` 8 个 JVM 用例覆盖。
- **阅读连续性**：正文 → 公式 → 结果 → 操作行 → 图表 → 技术详情形成单一知识流，技术细节默认折叠且展开可见。
- **展示模式**：简洁 / 舒适（默认）/ 专业三种模式在真实 Compose 渲染中均可切换，参数数量、图表高度与状态行按模式变化；设置入口与九语言文案由 JVM 测试和字符串一致性门禁覆盖。
- **通用图表触摸**：通用折线图已显示轴标题/单位与触摸数值提示，避免把标签行重复堆在底部；触摸与纵向滚动继承既有手势冲突回归测试。
- **已知限制（不虚报）**：
  - 全部为 API35 模拟器自动化截图，无真机人工截图；无 4.0.2 独立折叠屏/横屏截图或人工视觉审查，640dp 宽约束截图不能替代真实平板/折叠屏走查。
  - `200font-light` 第三个滑块标签被省略号截断（见上）；`tablet-dark` 字体像素较小且顶部被测试前置滚动略裁切（见上）。
  - `chart-zoomed` 倍率文字基线略偏上，属轻微观感问题，无功能影响。
  - 真机 WebView/OCR/TalkBack 真人朗读、真实设备性能/耗电、真实外部 API Key 与独立第三方审查仍按既有口径保留为未验收。
- **状态**：4.0.2 仍为候选，PR #872 保持 Draft；未经用户批准不得发布、不得合并 master、不得修改国内更新源/官网正式版本或覆盖历史 Release。

## 候选与升级证据索引

- 候选 APK、签名、双 ABI、体积与覆盖升级记录见 `docs/releases/4.0.2.md` 与 `RM_RESUME.md` 顶部 4.0.2 候选记录。
- 候选 artifact：`RM4-release-candidate-apk`（artifact ID `17783801431`），run `51621526521` / job `159558292667`。
- 覆盖升级 artifact：`RM4-release-candidate-upgrade-screens`（artifact ID `17783024951`），run `51621526521` / job `159564708935`。

## 截图 SHA-256

```text
49e1757b55f470cc21721b0feea44655a62c3a10e9a133e4cf911d7750e40d4c  rm4-ux-402-200font-light.png
aca05b66eaa59cc2167795ff5fd9e0d0c2d7b5626114fa52fe928a81e15af186  rm4-ux-402-chart-zoomed.png
7710722bd1a69201853499d6da412dd043b679b4d0e1002afb5e292ae27b8184  rm4-ux-402-comfortable-top.png
ba68518ff5f9a11d60fd22f4b28af5b12a86667330f8e4522ffe66e70a25985f  rm4-ux-402-concise.png
ea9be57249acd97a7db4eec8b4cc2e93958980cfe8545c789a5a8de518a0f2cb  rm4-ux-402-generic-chart.png
37d6b90b8f8668a6ea3949efa50bbc5befd91b2350d9bebc1bedbde667f5a82c  rm4-ux-402-professional.png
0a17820873b5b71ce2b82573bc22ffb68481f5026b66679f363dbe8bf231936f  rm4-ux-402-tablet-dark.png
c6cbfbcb3d4ba8dd5eceb2dc19c66e04f757c4b97d49ec98596b5ce407459093  rm4-ux-402-technical-details.png
```