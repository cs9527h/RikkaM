# RikkaM 4.2.1 剩余问题与未完成验收（如实记录）

状态：**已正式发布稳定版 v4.2.1**（2026-12-28，PR #877 合并提交 `ede1deed1`）。正式资产与发布证据见 `docs/releases/4.2.1.md`，验收证据见 `docs/acceptance/rm421/README.md`。

## 已由真实 CI / 流水线验证
- 正式发布流水线 run [`52214192185`](https://github.com/cs9527h/RikkaM/actions/runs/52214192185)（合并提交 `ede1deed1`）四个 job 全部 success；正式 `RikkaM-4.2.1.apk` / `Rikkahub-M-4.2.1.apk` **19,672,757 B**、SHA-256 `4ce8b8e4a35a1af683ef0446af55c6b28e91432b988f3d97c8c985130bc23fec`，mapping `15,941,714 B` / `5d68ff79aed13d97286f25152a185a6965f4d69995eff71f2a847951f900c618`；GitHub 与国内镜像下载逐字节一致，官网中英文/README 已同步；0.2.4(v10)→4.2.1(v123) 覆盖升级 artifact `18018293983` `status=passed`（仅 API35 x86_64 模拟器）。
- 主 CI run [`52098971572`](https://github.com/cs9527h/RikkaM/actions/runs/52098971572)（head `4ef809ab3`）7/7 任务全部 success：Scope、Commit tip、Build/test/lint、Instrumented tests、guards、misc、pr-only gates；合并提交 CI run `52214192234`、Regression evidence `52214192206` 等均 success；无失败、无门禁放宽。
- 签名候选 APK：run `52096157166` 从 `568c56a71` 构建，版本 `4.2.1 / 123`，包名 `com.rikkahub.mate`，minSdk 26，targetSdk 37，双 ABI `arm64-v8a x86_64`，大小 `19,676,129 B`（<25,000,000 B），SHA-256 `d7b23ddedadf5ab9a7b6e0033c87dd8259667f61af04b32b574dda6b86fc0e2f`，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`，内嵌 VCS revision `568c56a71...`；0.2.4(v10)→4.2.1(v123) 覆盖升级与数据校验 `status=passed`（仅 API35 x86_64 模拟器）。`568c56a71..4ef809ab3` 仅改 androidTest 测试宿主 5 行，生产树一致。
- 16 张 `rm421-*.png` 由 `Rm4SurfaceAcceptanceTest.richMedia421ScenariosRenderAndCaptureTenEvidenceScreenshots` 在真实 Compose 生产路径生成，主 CI misc artifact `17972019173` 全部产出，已逐张目视审查并归档 `docs/acceptance/rm421/screenshots/`。
- 6 组 4.2.0 vs 4.2.1 并排对照图已归档 `docs/acceptance/rm421/compare/`（4.2.0 来自 tag v4.2.0 CI run `52090450184` success）。
- 交互与计算：仪器化测试断言 48dp 容器高度、唯一语义节点、顶部 y=2px 真实点击、SetProgress 恢复、公式/图表全屏开关、阶段上一/下一阶段、精确输入范围、`P=14.4 W`/`Q=28.8 var`/第二轮 `P2=7.2 W→14.4 W`；JVM `Rm4ChartViewportTest` 4/0、`Rm4DisplayFormatTest` 5/0、`Rm4ResultLayoutTest` 5/0、`Rm42DesignContractTest` 5/0、`Rm4ScienceEngineTest` 17/0、`Rm4RichUiPromptTest` 通过（642 个 CI unit XML，0 fail/0 error）。
- 性能对照已收集并归档 `docs/acceptance/rm421/perf/`：4.2.0 vs 4.2.1 候选冷启动中位 1951→2208 ms（+13.2%）、PSS 81,284→79,204 KB（−2.56%）、Java 31,692→33,152 KB、Native 11,744→11,800 KB、p50 85→89 / p90 121→113 / p95 150→129 / p99 500→150 ms；长会话 session-rounds 尾值 355,818→356,014 KB（+0.06%，尾轮增量 0，无持续增长）。正式包同机 0.2.4 基线 vs 4.2.1：冷启动中位 1720→2006 ms、PSS 75,954→78,311 KB、p50 89→85 / p90 117→117 / p95 125→125 / p99 150→150 ms（upgrade artifact `18018293983`）。
- RM-072：本地 `scripts/ci/audit_fix_coverage.py --strict` 通过（6 个修复型提交均带测试或豁免）；新增 20dp 滑块圆点可见性契约并跑通 `scripts/test_rm421_rich_media_contracts.py`（6 tests OK）。

## 尚未完成 / 未验收（不得计为完成）
1. **截图构图缺陷（证据层）**：16 张均生成且十类内容整体有覆盖，但 04（平板函数图标题/上沿未入镜）、06（200%表格联动图未入镜）、09（横屏实际截到公式尾部而非阶段）、11~14（阅读进度/正态分布/阶跃函数/时间序列画面与文件名错位或仅尾部入镜）受测试宿主 `performScrollTo()` 最小滚动锚点影响；功能断言通过，非生产 UI 缺陷，建议后续重拍。
2. **滑块拖拽自动化缺口**：已有 48dp 命中区/单语义节点/顶部边缘点击/SetProgress/精确输入解析测试；生产代码有 touchSlop+拖动提交实现，但本轮无独立 swipe 拖动仪器化断言。
3. **录屏缺失**：CI 仅归档模拟器 PNG，无屏幕录制步骤，未生成真实操作 MP4。
4. **性能局限**：4.2.0 与 4.2.1 为同配置（API35 x86_64、同脚本）不同模拟器 job 实例，非同一 emulator 严格 A/B，含模拟器抖动；无真机冷启动/耗电/温升；无连续拖动滑块帧率、多图表高负载交互、流式生成帧稳定专项基准；4.2.0 正式发布时 `ChatSessionMemoryPssTest` 曾单轮增量 3148 KB 超 2048 KB 门禁后原样重试通过，本轮两版本同门禁均通过，未放宽阈值，不宣称已证明无泄漏或 P99 可重复。
5. **视口/环境未验收**：窄屏/平板/200% 字号/横屏为 Compose density/fontScale/固定容器模拟，未做物理旋转；未完成九语言人工走查、TalkBack 人工朗读、真机安装/覆盖升级/交互走查、独立第三方代码与视觉审查（截图由本 Agent 自审）。
6. **Prompt/弱模型真实接口验收**：提示词与协议有 JVM 契约测试，但未接入真实弱模型服务做多轮生成与兼容抽测；九语言文案仅机器/单测覆盖。
7. **发布与后续**：PR #877 已合并并正式发布 v4.2.1，官网/README/国内镜像已同步；未启动 4.2.2。任务书提到的 `docs/releases/shturl.c` 实际不存在，已统一记录为 `docs/releases/4.2.1.md`。GitHub Release 正文中的候选期说明已在发布后仅修正文案（资产哈希不变）；APK 内嵌 `updates.json` 与镜像 manifest 仍保留发布时文案，未重建已发布 APK。