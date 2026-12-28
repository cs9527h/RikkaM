# RikkaM 4.2.1 原生富媒体视觉精修与交互体验升级

状态：**已正式发布稳定版 v4.2.1**（2026-12-28T03:46:13Z，PR #877 已合并 master `ede1deed1`，v4.2.1 stable/非 Pre-release）。
分支：`feat/rm-4.2.1-rich-media-refinement`，基线 4.2.0 master `0974541e2`。最终测试提交 `4ef809ab3`；发布前源码提交 `417e1fb9a`；候选 APK 生产树提交 `568c56a71`。

## 设计系统
- 共享 `Rm4ChartStyle`：轴/网格/标签/表面/固定调色板，网格透明度来自当前显示模式（简洁 0.38 / 舒适 0.50 / 专业 0.70）。
- 结果区：主结果 hero 卡片，次要结果等网格，窄屏/大字号自动单列，常规两列，宽屏最多三列；相同表达式+单位输出去重。
- 数值精度：`Rm4DisplayFormat.outputNumber/outputQuantity` 至少 6 位有效数字，布局不截断有意义的有效数字；参数精确输入拒绝 NaN/Infinity/越界值。
- 控件：`controlMinTouchTarget=48dp`、`sliderTrackHeight=4dp`、`sliderThumbSize=20dp`、轻量滑轨与精确输入对话框；圆点主色 `sliderThumbBorderColor` 并在禁用态 Material3 视觉原语下保持可见；选择控件单选 chip；输入控件范围错误提示。

## 真实生产接入
- `Rm4RichRenderer.kt`：科学计算结果/参数控件/科学绘图/通用图表/函数绘图/表格/SVG/阶段式教学全部走真实生产路径；`Rm42ParameterSlider` 由外层 48dp `Box` 承接真实指针与无障碍语义，内部禁用态 Slider 仅作视觉。
- `Rm42RichVisuals.kt`：共享图表 style、全屏图表 Dialog、双指缩放/平移且单指不消费滚动的 pointerInput。
- `MathBlock.kt`：公式面板表面、48dp 全屏与缩放按钮、复制/关闭按钮。
- `Rm4RichUiPrompt.kt`：输出 `primary` 语义与避免重复结果，长度 ≤5000。
- `Rm4ChartViewport.kt`：缩放 1..4、平移边界限制、双指手势合成与重置纯模型。

## 验收资产（最终）
- 正式发布：run [`52214192185`](https://github.com/cs9527h/RikkaM/actions/runs/52214192185)（合并提交 `ede1deed1`）四个 job 全部 success，`v4.2.1` 正式资产 `RikkaM-4.2.1.apk` / `Rikkahub-M-4.2.1.apk` **19,672,757 B**、SHA-256 `4ce8b8e4a35a1af683ef0446af55c6b28e91432b988f3d97c8c985130bc23fec`，正式包覆盖升级 0.2.4(v10)→4.2.1(v123) passed；官网中英文、README 与国内镜像（86 条）已同步，正式发布说明见 `docs/releases/4.2.1.md`。
- 主 CI：run [`52098971572`](https://github.com/cs9527h/RikkaM/actions/runs/52098971572)（head `4ef809ab3`）7/7 任务 success；合并提交 CI run `52214192234`、Regression evidence `52214192206` 等均 success。
- JVM 单测（`CI-unit-results`，642 个 XML）：`Rm4ChartViewportTest` 4/0、`Rm4DisplayFormatTest` 5/0、`Rm4ResultLayoutTest` 5/0、`Rm42DesignContractTest` 5/0、`Rm4ScienceEngineTest` 17/0，全部 0 fail / 0 error；`Rm4RichUiPromptTest` 含“技术详情”断言，`Rm4RichMedia411AcceptanceTest` 与 `Rm4SurfaceAcceptanceTest.richMedia421...` 在 misc 批次通过（`rm4-surface` cases=2 failed=0）。
- 16 张 `rm421-*.png` 全部生成并逐张目视审查，归档 `docs/acceptance/rm421/screenshots/`；6 组 4.2.0 vs 4.2.1 并排对照图归档 `docs/acceptance/rm421/compare/`；性能 JSON/CSV 归档 `docs/acceptance/rm421/perf/`；完整审查、性能表和限制见 `docs/acceptance/rm421/README.md`。
- 候选阶段签名 APK（历史候选，不冒充正式包，正式包见上）：`RikkaM-4.2.1.apk`，`4.2.1 / 123`，包名 `com.rikkahub.mate`，minSdk 26，targetSdk 37，双 ABI `arm64-v8a x86_64`，大小 `19,676,129 B`（≤ 25,000,000 B；比 4.2.0 正式版 +29,748 B），证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`，SHA-256 `d7b23ddedadf5ab9a7b6e0033c87dd8259667f61af04b32b574dda6b86fc0e2f`；由 run `52096157166` 从 `568c56a71` 构建，内嵌 VCS revision `568c56a71...`；`568c56a71..4ef809ab3` 仅修改 androidTest 测试宿主，不涉生产树；0.2.4(v10)→4.2.1(v123) 签名覆盖升级与数据校验 passed。
- RM-072：`scripts/ci/rm072_exceptions.tsv` 为 `14f680dff`/`568c56a71`/`9d1e2e40e` 补充真实测试证据映射，`scripts/test_rm421_rich_media_contracts.py` 新增 20dp 滑块圆点可见性契约；本地 `audit_fix_coverage.py --strict` PASS（6 个修复型提交均有测试或豁免）。
- 4.2.0 基线：tag `v4.2.0`（`b7b69b2d1`）CI run `52090450184` success；4.2.0 性能来自 run `52099115383`，长会话 run `52099112413`；4.2.1 性能来自 run `52096157166`，长会话 run `52099146414`（均 success）。

## 剩余问题
详见 `docs/rm421/remaining-issues.md` 与 `docs/acceptance/rm421/README.md`：部分截图滚动锚点/文件名错位（04/06/09/11~14，非生产缺陷）、滑块拖拽无独立仪器化断言、无 MP4 录屏、性能为同配置不同模拟器实例且缺真机/耗电/专项交互基准、真实弱模型接口抽测与真机/TalkBack/九语言人工走查及独立审查未验收。以上均未计为完成。4.2.1 已按用户批准正式发布并同步官网/README/镜像；未启动 4.2.2。任务书提及的 `docs/releases/shturl.c` 不存在，实际发布说明为 `docs/releases/4.2.1.md`。