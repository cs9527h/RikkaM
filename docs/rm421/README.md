# RikkaM 4.2.1 原生富媒体视觉精修与交互体验升级

状态：Draft PR #877（开发候选，未合并、未正式发布；正式版仍为 4.2.0）。
分支：`feat/rm-4.2.1-rich-media-refinement`，基线 4.2.0 master `0974541e2`。

## 设计系统
- 共享 `Rm4ChartStyle`：轴/网格/标签/表面/固定调色板，网格透明度来自当前显示模式（简洁 0.38 / 舒适 0.50 / 专业 0.70）。
- 结果区：主结果 hero 卡片，次要结果等网格，窄屏/大字号自动单列，常规两列，宽屏最多三列；相同表达式+单位输出去重。
- 数值精度：`Rm4DisplayFormat.outputNumber/outputQuantity` 至少 6 位有效数字，布局不截断有意义的有效数字；参数精确输入拒绝 NaN/Infinity/越界值。
- 控件：`controlMinTouchTarget=48dp`、`sliderTrackHeight=4dp`、`sliderThumbSize=20dp`、轻量滑轨与精确输入对话框；选择控件单选 chip；输入控件范围错误提示。

## 真实生产接入
- `Rm4RichRenderer.kt`：科学计算结果/参数控件/科学绘图/通用图表/函数绘图/表格/SVG/阶段式教学全部走真实生产路径。
- `Rm42RichVisuals.kt`：共享图表 style、全屏图表 Dialog、双指缩放/平移且单指不消费滚动的 pointerInput。
- `MathBlock.kt`：公式面板表面、48dp 全屏与缩放按钮、复制/关闭按钮。
- `Rm4RichUiPrompt.kt`：输出 `primary` 语义与避免重复结果，长度 ≤5000。
- `Rm4ChartViewport.kt`：缩放 1..4、平移边界限制、双指手势合成与重置纯模型。

## 验收资产
- 单元/契约测试：`Rm4DisplayFormatTest`、`Rm4ResultLayoutTest`、`Rm4ChartViewportTest`、`Rm4RichProtocol421Test`、`Rm42DesignContractTest`、`Rm4SemanticLayoutTest`，以及 Python 源码契约 `scripts/test_rm421_rich_media_contracts.py`。
- 仪器化十场景截图：`Rm4SurfaceAcceptanceTest.richMedia421ScenariosRenderAndCaptureTenEvidenceScreenshots`，名称见 `docs/rm421/remaining-issues.md` 与 PR 附件。
- 签名候选 APK（未发布）：`RikkaM-4.2.1.apk`，`4.2.1 / 123`，包名 `com.rikkahub.mate`，minSdk 26，双 ABI `arm64-v8a x86_64`，大小 `19,670,705 B`（≤ 25,000,000 B），证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`，SHA-256 `2d0a491d63319a9610214efb9e2be788150aff5098234fb6a4f4ad460276cc3c`（提交 `ad84b0976` 生产树，与当前 HEAD 仅差 androidTest 文本查询）。

## 剩余问题
详见 `docs/rm421/remaining-issues.md`：尚无 4.2.0 同场景前后对照截图与录屏 MP4、真实弱模型接口抽测、同环境 4.2.0 vs 4.2.1 性能对比、真机/TalkBack/九语言人工走查与独立审查。以上均未计为完成。本候选未合并、未发布，不修改官网/镜像/正式 Release。
