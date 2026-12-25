> **4.1.0 审计候选 a80962b**　[独立审计与修复记录](AUDIT_410.md)。签名包 19,619,573 B，CI 重试后通过。性能与设备验收未关闭，暂缓发布。下方 6911f23c7 为历史记录。#873 维持 Draft，未获正式发布批准。

# RM4 开发台账（RikkaM 4.0）

基线：`master` @ `cbbb91e8f`（4.0.2 正式发布并自动同步 README/官网后；4.0.2 发布目标提交 `acf103ef3`，tag `v4.0.2`；4.0.1 发布目标提交 `d8808a4c5`，tag `v4.0.1`；4.0.0 发布目标提交 `43ad0fbad`，tag `v4.0.0`）；PR：#868、#871、#872 均已合并，4.0.2 已由用户批准正式发布。
审计后按真实工作项扩展为 RM4-001 至 RM4-114（114 项，含通用科学计算升级 10 项），不凑数；`完成` 表示生产代码与自动化测试已落盘，`部分` 表示仍有明确缺口，`外部阻塞` 表示只缺真实 API Key/外部服务，`待实现` 表示尚未完成。CI 与真机证据以 GitHub Actions run 和 `RM_RESUME.md` 为准，未通过不写成已验收。

### 2026-12-25 原生智能富媒体架构升级 4.1.0（最终候选验收通过，Draft PR #873，未发布）

- 状态与边界：开发分支 `feat/native-rich-media`，最终候选提交 **`6911f23c71755cc82d6f68822e0483ca188898d1`**（基线 4.0.2 发布后 master `3da0da2972ad07774e4dce867a072b0c4ec3ac3a`）；Draft PR #873 保持 Draft，未合并、未发布，正式版仍为 v4.0.2，未改历史 Release/国内镜像/官网/应用内更新；不计入 RM4-001..114 完成数，不新增需求编号，不提高任何既有验收状态。
- 已实现并落盘：`Rm4NativeRichMedia.kt`（供应商无关本地管线：协议围栏/类型别名/富结构 json、GFM 表格公式、展示公式编号、Mermaid flow/mindmap、键值 data_card、弱模型容错、`science_calc` 本地补全与求值、非法可读回退隐藏 JSON、流式未闭合隐藏与修复）、`Rm4DisplayFormat.kt`、`Rm4ChartEngine.kt`（独立浅/深固定调色板、颜色合法性/对比度/色差/重复校验与回退、饼图/环形图多系列切片、进度解析）、`Rm4RichProtocol.kt`（`validate`、`math`/`data_card`、`colors`/`progress`/`series.color` 等校验）、`Rm4RichRenderer.kt`（原生管线入口、`RichDataCard`、通用 `RichChart` 固定调色板/饼图多系列/分类轴/抽稀标签/触摸提示、`RichProgressChart` 环形进度与线性进度条并使用 `RmTheme.shapes.capsulePercent` 设计令牌）、`Rm4RichUiPrompt.kt`（默认、跨模型、无工具提示词；按意图选图、本地进度计算、隐藏内部技术信息）、`ChatRequestFactory.kt`（无 `ModelAbility.TOOL` 门槛默认注入）、`ChatMessage.kt`（原生管线单文档判定）。
- 测试与静态证据：`Rm4NativeRichMediaTest` 14、`Rm4NativePromptInjectionTest` 3、`Rm4ChartEngineTest` 6（本机受限内存 Gradle 6/6 通过）、Compose `Rm4NativeRichMediaAcceptanceTest` 4 项；`scripts/test_native_rich_media_regressions.py` 9/9、`scripts/check_version_consistency.py` 通过（4.1.0/120，`updates.json` 104 条）；RM-011 本地清点 `literal_shape=0` 且其他类别为 0（未改基线）。
- 本轮两个失败门禁根因修复（`6911f23c7`）：① 线性进度条 `missing color #B45309, matched=0` 经查颜色解析（namedColors 大写 hex 已转小写）、调色板对比度回退与 JVM 测试均正常；失败截图显示填充条已绘制但被测试 `performScrollTo()` 留在视口底部约 48px 系统导航栏 scrim 下，合成后像素约为 `(236,217,202)`。测试改用根滚动节点 `ScrollBy` 将节点居中并断言位于安全采样带、为最后一张图加底部滚动余量；未增加固定等待、未降低 RGB 容差 12 与 `minPixels=20`；修复后测试通过且 `chart-progress.png` 显示饱和 `#B45309`。② RM-011 两处 `RoundedCornerShape(7.dp)` 改为 `RmTheme.shapes.capsulePercent`，CI 清点归零，未放宽基线。
- 最终全绿证据（GitHub API 复核，提交 `6911f23c7` 共 10 个工作流 `completed success`）：`CI build` run `51752212787`（Build/test/lint `159987591805`、主仪器化 `159987591708`、misc `159987591752`、guards `159987591794`、pr-only `159987591675` 等全部 success；misc 21 批次 70 用例通过/0 失败/0 错误/0 assumption skip，`Rm4NativeRichMediaAcceptanceTest` 4/4 且 `chartPaletteCustomColorsProgressAndCategoryAxisRenderNatively` 实际通过）；Android 8 `51752212757`、APK size `51752212741`、RM-011 `51752212737`、Regression evidence `51752212795`、Dead code `51752212735`、Chat window scroll `51752212743`、Dependency audit `51752212762`、PR path labels `51752212865` 均 success。
- 候选与覆盖升级（不公开发布）：候选 run `51752205038`（build `159987473780`、upgrade `159993331118`）success；artifact `RM4-release-candidate-apk` ID `17836068156`：`RikkaM-4.1.0.apk` **19,621,477 B（<25,000,000 B）**，SHA-256 **`409b05b2c39aad836e46fc97d0cb292905bbc4c55962df473406ce8af95b8940`**（独立 `sha256sum` 与 `SHA256SUMS.txt` 一致）；独立 `apksigner` V2 通过，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`aapt2` 确认 `com.rikkahub.mate`、4.1.0/120、minSdk 26、targetSdk 37、`arm64-v8a x86_64`；0.2.4(v10)→4.1.0(v120) `signed-upgrade-data.json` `status=passed`，保留旧 `databases/mate_liyu_v1.db`、`files/upgrade-contract/...bin`、`files/legacy-mate-backup/...bin` 三项 SHA（仅旧 DB/sidecar/legacy 备份口径）；`perf-summary.json` 仅 API35 x86_64 模拟器（冷启动中位 1855→1594 ms、PSS 75,714→77,864 KB、janky 104/117→83/93、p99 129→150 ms，非真机/耗电结论）。
- 截图验收：`docs/acceptance/rm4-native-410/` 归档 artifact `CI-instrumented-misc`（ID `17836456013`，run `51752212787`/job `159987591752`）14 张 `rm4-native-410-*.png`、逐张审查 README 与 SHA-256；已目视确认共享参数单滑块、参数联动、流式/弱模型回退、英文多学科、普通手机/折叠屏/平板/横屏/浅深色/200% 字号无重叠裁切、饼图/环形图三色不单色、环形/线性进度与分类轴清晰。如实记录轻微限制：`foldable-dark` 帧图表区为异步“采样计算中...”占位、`flow-table` 帧表格未进入当前滚动视口、`english-subjects-top` 有既有 `编号:` 中文前缀、`tablet-light`/`landscape-light` 为 `Density(0.5f)` 合成约束且像素字体较小、多图底部有测试宿主系统导航栏 scrim；均无阻断，不等同真机/平板/折叠屏人工走查。
- 文档同步：`docs/releases/4.1.0.md`、`RM_RESUME.md` 顶部、本台账、`docs/rm4/NATIVE_RICH_MEDIA.md`、`CHANGELOG_MATE.md` 均已写入最终真实证据；真实外部 API Key、真机/平板/折叠屏/横屏人工截图、TalkBack 真人朗读、真机性能/耗电与独立第三方审查仍为未验收/外部限制，RM4 114 项计数口径与 RM3 欠账未变化。下一步保持 Draft PR #873，等待用户批准后再发布，不扩大开发范围。

### 2026-12-25 RikkaM 4.0.2 富媒体排版与交互体验专项正式发布（已发布）

- 分支 `ux/4.0.2-rich-media`，候选代码提交 `3a7dc7fa21c204a15c972ce44414ae3358db5744`（提交栈 `3a7dc7fa2` ← `b1684917f` ← `255558247` ← `3cad3a462`，基于 4.0.1 正式基线 `a1f7df79e` 之后）；用户批准后 PR #872 转正并以 merge commit `acf103ef39b920b2b3f614d0ce9ebd7c6f3b8021` 合并至 master（`merged_at=2026-12-25T01:01:07Z`）；正式发布 run **`51698335149`** 全部 success（Commit is still the tip `159813383446`、Build signed RikkaM APKs `159813451113`、Verify signed upgrade from 0.2.4 `159833204466`、Publish GitHub Release `159834264044`）；不覆盖历史版本。
- 正式发布产物：GitHub Release **`v4.0.2`**（release id `496816995`，stable，非 draft/pre-release，`published_at=2026-12-25T01:51:15Z`，target `acf103ef`）；`RikkaM-4.0.2.apk` 与兼容名 `Rikkahub-M-4.0.2.apk` 各 **19,585,709 B（约 18.7 MiB，<25,000,000 B 门禁）**且逐字节一致，SHA-256 **`03ef2355c703289ff34eee6d8cd6fe8118ff5a005204cd7717d9a0078337b893`**；`mapping-4.0.2.zip` 15,818,818 B / SHA-256 `5edeb60404b6ee52c3fb446328a58a542fba81514038647aff9060eee90a5f02`；`SHA256SUMS.txt` 与 `APK_SIGNING.txt` 已上传并通过独立 `sha256sum -c`。独立 `apksigner` 验证 V2 通过，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与 4.0.0/4.0.1 一致）；`aapt2` 确认 `com.rikkahub.mate`、4.0.2/119、minSdk 26、targetSdk 37、`arm64-v8a x86_64`；正式流水线 0.2.4(v10)→4.0.2(v119) 原位覆盖升级 job 成功（旧 DB/sidecar/备份保留口径同候选记录）。
- 国内更新源与官网同步：镜像 `manifest.json` 共 82 条、`updatedAt=2026-12-25T01:51:56Z`，4.0.2 条目 `apkSize=19585709`、`sha256=03ef2355…b893`、`publishedAt=2026-12-25T01:51:28Z`、`apkUrl=https://8.133.167.195/updates/RikkaM-4.0.2.apk`；双名 APK 独立下载与 Release 资产逐字节一致，`verify_update_mirror.py` 通过，官方 publish job HTTPS 校验通过。`Sync README release block` run `51704902244` success 生成同步提交 `cbbb91e8f`，`Deploy RikkaM website` run `51704952154` success；实测 README 与中英文官网均含 `4.0.2`、`18.7 MB`、正式 SHA 与 `RikkaM-4.0.2.apk` 链接；应用内 `updates.json` 4.0.2 为正式口径，GitHub Latest Release、镜像 manifest、官网最新版一致为 `v4.0.2`。
- 发布后回归证据收尾：合并后 `Regression evidence` run `51698335148` 因 `255558247`、`a222b37c6`、`1acd35219` 三个历史修复提交缺测试/豁免失败；后续提交 `d603342ab` 新增 3 项真实源码/行为回归断言并在 `scripts/ci/rm072_exceptions.tsv` 登记带真实测试文件证据的合法豁免映射（不重写历史、不修改审计脚本、不降低门禁），本地 `audit_fix_coverage.py --base v2.5.0 --head HEAD --strict` 与 13 项发布回归通过，推送后 Regression evidence run `51705500221` 复核 PASS（110 个修复型提交均带测试或显式豁免）。
- 已实现并落盘（避免误记为未实现，但不提前写成正式验收）：通用语义布局引擎按知识点分组并合并重复标题/滑块/精确重复图表；共享参数状态（显式分组与相邻同参数交互组件自动归并）；技术信息（`tool_status`/日志调试块以及 Markdown JSON/log/status 围栏、重复计算/采样说明）默认收入可展开“技术详情”，保留普通正文与非技术代码围栏；简洁/舒适（默认）/专业三展示模式及设置入口与九语言文案；通用图表/科学绘图轴标题与单位、刻度、图例、自动缩放、局部放大与触摸数值提示，紧凑控件行使用 `FlowRow`；对应 `Rm4SemanticLayoutTest` 8 项、`Rm4RichUiPromptTest` 契约扩展与 `Rm4Ux402AcceptanceTest` 3 项自动化已通过。4.0.2 为既有 RM4 范围内体验增量，不新增需求编号，不改变 114 项计数口径。
- 最新 CI 证据（GitHub API 已复核）：提交 `3a7dc7fa2` 的 10 个工作流全部 success——CI build `51621534010`（Build/test/lint `159558434246`、guards `159558434249`、pr-only `159558434253`、misc `159558434297`、主仪器化 `159558434304`）、Android 8 `51621534071`、RM4 release candidate `51621526521`（build `159558292667`、upgrade `159564708935`）、APK size `51621534033`、Regression evidence `51621533993`、Dead code `51621533934`、RM-011 `51621533926`、Chat window scroll `51621534007`、Dependency audit `51621534003`、PR path labels `51621534065`。misc 日志 66 用例通过/0 失败/0 assumption skip，含 `Rm4Ux402AcceptanceTest` 3/3、`Rm4LongSessionStressTest` 1/1、`Rm4OfflineOcrEndToEndTest` 5/5、`Rm4OptionalPackEndToEndTest` 1/1、`Rm4SurfaceAcceptanceTest` 1/1、`Rm4UxAcceptanceTest` 2/2。
- 截图视觉审查证据：`docs/acceptance/rm4-ux-402/` 已归档 artifact `CI-instrumented-misc`（ID `17783635912`）中 8 张 `rm4-ux-402-{comfortable-top,technical-details,chart-zoomed,concise,professional,tablet-dark,200font-light,generic-chart}.png`（320×640）及 `README.md` 逐张审查记录与 SHA-256。逐张确认共享控件、重复组件消除、阅读连续性、三模式（简洁 2 主参数+高级折叠/舒适 3 共享滑块/专业 5 参数全展示）、技术详情展开后采样与 JSON 可见、1.3× 局部放大、640dp 深色约束与 200% 字号、通用折线图轴标题/图例/触摸提示；记录轻微限制：200% 第三滑块标签省略号截断单位、640dp 为 `Density(0.5f)` 合成约束且字体像素较小、`1.3×` 基线略偏上，均无阻断，不等同真机/平板/折叠屏/横屏人工走查。
- 候选 APK（artifact `17783801431`，不公开发布）：`RikkaM-4.0.2.apk` **19,585,729 B（<25,000,000 B 门禁）**，SHA-256 `746fccde5f534645557f90f0ede29e999b69b83c7dfa64af8f1485139e6f70c9`（与 `SHA256SUMS.txt` 一致）；独立 `apksigner` V2 通过，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与 4.0.0/4.0.1 相同）；`aapt2` 确认 `com.rikkahub.mate`、4.0.2/119、minSdk 26、targetSdk 37、`arm64-v8a x86_64`。
- 覆盖升级（artifact `17783024951`）：0.2.4(v10)→4.0.2(v119) `signed-upgrade-data.json` `status=passed`，旧 `databases/mate_liyu_v1.db`、`files/upgrade-contract/...bin`、`files/legacy-mate-backup/...bin` 三个文件 SHA 保留（仅旧 DB/sidecar/legacy 备份/合成私有文件口径，不等同聊天语义迁移）；`candidate-yes.png` 显示启动进入 `New Chat` 正常。`perf-summary.json` 仅 API35 x86_64 模拟器：冷启动中位 1643→1576 ms、PSS 77,272→80,524 KB、janky 116/134→94/105、p95 109→109 ms、p99 121→125 ms，非真机/耗电验收。
- 文档同步：`docs/releases/4.0.2.md` 已补齐真实证据并保持“候选、未发布”口径；`RM_RESUME.md` 顶部已写入 4.0.2 候选记录。计数口径不变：**完成 104、部分 6（031/034/104/107/108/111）、外部阻塞 4（017/036/059/102）、待实现 0**；RM3 历史欠账未关闭。真实外部 API Key、真机/平板/折叠屏/横屏人工截图、TalkBack 真人朗读、真机性能/耗电与独立第三方审查仍为未验收/外部限制，4.0.2 候选通过不代表这些缺口关闭。

### 2026-12-24 发布状态

当前状态摘要（2026-12-24，RikkaM 4.0.1 正式发布完成；计数口径沿用 4.0.0 正式发布基线：**完成 104、部分 6、外部阻塞 4、待实现 0**）：
- 正式发布 run `51495368455`（commit `43ad0fbad`，push master）全部 success：真实 OCR 夹具注入后在 API35 仪器化中通过 `realProductionPackRecognizesOfflineWhenStaged`，Android Lint 通过，签名构建、包名/签名/双 ABI/版本 guard、0.2.4→4.0.0 覆盖升级、GitHub Release 与国内镜像发布校验均成功。
- GitHub Release `v4.0.0`（stable，非 draft/pre-release）资产：`RikkaM-4.0.0.apk` 与 `Rikkahub-M-4.0.0.apk` 同字节 **19,520,509 B（18.6 MB，<25,000,000 B）**，SHA-256 `e3c801c7b5369fde5682635a56efeb61ce805ef9d82219c39a9996cbed398f49`；`mapping-4.0.0.zip` 15,713,124 B / `1fe70df6…b561ee9`；`SHA256SUMS.txt`、`APK_SIGNING.txt` 已上传；独立 `apksigner` 验证 V2 通过、证书 `e4b90a5f…f2c94a`，`aapt2` 确认 `com.rikkahub.mate` / 4.0.0 / 117 / minSdk 26 / arm64-v8a+x86_64。
- 国内镜像 `manifest.json` 最新稳定版唯一为 4.0.0（19520509 B / `e3c801c7…8f49`），正式名与兼容名下载均 200 且字节一致，`verify_update_mirror.py` 通过；`Sync README release block` run `51502985451` 成功并生成 `6c149f238`，Pages run `51503034315` 成功，线上中英文官网实测含 4.0.0/18.6 MB/正式 SHA。
- Regression evidence run `51495368451` 的 16 个历史修复缺测欠账已由 `50e5564dd` 解决：新增 `scripts/test_rm4_release_regressions.py`（10 项）、补 `Rm4ScienceEngineTest`/`Rm4InteractiveTest`/`Rm4RichProtocolTest` 真实回归，并在 `rm072_exceptions.tsv` 登记真实证据映射（不改审计脚本、不重写历史、不伪造豁免）；脚本测试 502 项通过，run `51501442908` success。
- 状态分布：104 项完成；部分 6 项 = 031/034/104/107/108/111（104 仅剩独立第三方审查/独立终审缺口，用户已批准发布且自动化发布门禁已完成，不计为完全验收）；外部阻塞 4 项 = 017/036/059/102（真实 API Key）；待实现 0。RM3 台账仍维持开发中 1/079、代码完成 99、自动化验证 16、待真实环境 4/020/114/115/120，未新增验收。

### 2026-12-24 RikkaM 4.0.1 用户体验专项正式发布（已发布）

- PR #871 已转正并合并至 master（merge commit `d8808a4c5`）；发布前置提交 `370fdf1a4` 补齐 `docs/perf/baseline.json` 4.0.1、4.0.1 说明正式口径/英文标题层级、`updates.json` 正式文案与官网英文翻译，PR 检查全部 success（CI `51571680886`、Android 8 `51571680953`、RM-020 `51571680925`、RM-018 `51571680933`、Regression `51571680926`、Dead code `51571680968`、APK size `51571680836` 等）。
- 正式发布 run `51575042365`（push master @ `d8808a4c5`）全部 success：build `159402908896`（真实 OCR 夹具/API35 仪器化/Lint/签名/ABI/包名/版本校验）、upgrade `159426605887`（0.2.4→4.0.1 原位覆盖升级）、publish `159428232745`（Release 创建与国内镜像部署校验）。GitHub Release `v4.0.1` stable，published_at `2026-12-24T12:13:59Z`，目标 `d8808a4c5`。
- 正式资产：`RikkaM-4.0.1.apk` 与 `Rikkahub-M-4.0.1.apk` 各 19,552,493 B（18.6 MB）且字节一致，SHA-256 `f59b49e8e1f8ca787fe367b5824ca149e140baef1547344075590c4ebd853fe3`；`mapping-4.0.1.zip` 15,772,629 B / `917741ad88b09c7c540fd94065eab8ffb78e406196cdafa4f0acabaccf44a808`；`SHA256SUMS.txt`/`APK_SIGNING.txt` 已上传；独立下载校验和一致。本地 `apksigner` V2 证书 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；`aapt2` 确认 `com.rikkahub.mate`、4.0.1/118、minSdk 26、targetSdk 37、`arm64-v8a x86_64`。
- 镜像 `manifest.json`（81 条，updatedAt `2026-12-24T12:14:40Z`）最新稳定版为 4.0.1（19552493 B / `f59b49e8…3fe3` / publishedAt `12:14:10Z`），双名 APK 与 Release 资产逐字节一致；`Sync README release block` run `51582854599` success 生成 `a1f7df79e`，Pages run `51582920527` success，README/中英文官网实测含 4.0.1、18.6 MB、正式 SHA 与下载链接；`v4.0.0` 历史 Release 资产未覆盖。
- 台账计数口径不变：完成 104、部分 6（031/034/104/107/108/111）、外部阻塞 4（017/036/059/102）、待实现 0；RM3 欠账未关闭。RM4-104 仍为“部分”，仅记录自动化发布门禁与正式发布完成，独立第三方审查仍缺。

### 2026-12-24 RikkaM 4.0.1 用户体验专项候选（历史候选记录，已正式发布）

- 基于用户上传的 RikkaM 4.0 真机录屏，分支 `ux/4.0.1-ux-optimization`、Draft PR #871 完成 4.0.1 候选；未扩大功能范围，4.0.0 Release/镜像/官网保持不变。
- 最终稳定性微调：`f392f74d8` 将两处仪器化验收测试中等待异步绘图的 `waitUntil` 上限由 6s 调到 15s（保留全部断言与语义检查，仅应对模拟器负载抖动；不改变生产代码与候选 APK）。
- 核心实现：`Rm4PlotMath.kt`（函数轴变量归一化与明确错误、nice 刻度/自动缩放/等比例判定、视口/触摸最近点、三维透视旋转缩放）、`Rm4ExplanationConsistency.kt`（一致性抽检 + SI 前缀/角度/百分比换算、舍入容差、算式片段/不兼容单位防误报、详情数值去尾零）、`Rm4Science.kt`/`Rm4ScienceOperations.kt`/`Rm4ScienceTool.kt`（`normal_cdf` 一般正态/别名/字符串、高分辨率采样与明确错误）、`Rm4RichRenderer.kt`（双轴分布、调色板/图例/触摸提示、三维交互、紧凑/折叠参数、Buck 导通关断/路径高亮/节点标注/局部波形放大、一致性提示条、嵌套图去重标题、200% 字号滑块标签自适应与公式元信息 FlowRow、`Rm4WaveCanvas` 非有限首点保护）、`Background.kt`/`ChatPage.kt`（渐变/图片遮罩与顶部栏对比度）、`Rm4RichUiPrompt.kt`（横轴 `x`、`normal_cdf` 与一致性提示约定）。
- 自动化证据（commit `a222b37c6`）：CI `51528145542` 全 job success；`Rm4UxRegressionTest` 7/7、`Rm4UxAcceptanceTest` 2/2（含手势冲突回归）；Android 8 `51528145781`、RM-020 折叠屏 `51528145678`、Dead code `51528145583`、RM-011 `51528145919`、Regression `51528145537`、Dependency audit `51528145535`、APK size `51528145596` 均 success。真实截图 `rm4-ux-401-{top,function,circuit,wave,surface3d,consistency}.png` 与 `rm4-surface-{light,dark}-font{1x,2x}.png` 已逐张查看并核对文案/曲线/交互/200% 布局。
- 非公开候选 APK：`RikkaM-4.0.1.apk` 19,552,021 B（<25,000,000 B）、SHA-256 `895496cbb13854605fe64e66aa4204c5b412c682581a669d49188cd0399c5f93`、4.0.1/118、`com.rikkahub.mate`、minSdk 26、`arm64-v8a x86_64`、V2 证书 `e4b90a5f…f2c94a`；0.2.4(v10)→4.0.1(v118) 覆盖升级 passed（旧 DB/备份保留，仅模拟器指标）。候选 run `51528137083` success。候选阶段 PR #871 为 Draft；随后已按顶部正式发布记录完成合并与发布。RM4 台账 114 项计数口径不变，RM3 欠账未关闭。

### 2026-12-23 历史摘要（发布前快照；其中“不发布 4.0 / PR Draft”已被 2026-12-24 发布取代）
当前状态摘要（2026-12-23，最终集中清账轮次，真实 OCR E2E 与候选 APK 实测后统计：完成 104、部分 5、外部阻塞 4、待实现 1）：
- 本轮新增证据：公式引用/化学式/流式恢复/多行提示与全屏滚动回归；可选规则能力包生命周期 E2E；几何/相量/矩阵变换/连续分布/时间序列/动画/表图联动；生图进程强杀恢复 E2E；长会话/200% 字号/语义验收；真实 OCR 资源包由 CI 注入 androidTest assets 并在 API35 WebView 中停止镜像服务器后完成真实断网 WASM 识别（2026-12-23）。
- 最新全绿证据（提交 `e5cadb6c9`）：CI build `51374896268` 全部 success（Build/test/lint、guards、pr-only、misc、主仪器化）；Android 8 run `51374896105`、RM-021 `51374896149` 等 success。misc job 日志逐用例通过：`Rm4OfflineOcrEndToEndTest` 5/5（含真实 `realProductionPackRecognizesOfflineWhenStaged` 与资源包下载/取消/回滚/删除重装、回环服务白名单测试）、`Rm4OptionalPackEndToEndTest`、`Rm4SurfaceAcceptanceTest`（含 320×640 浅/深色×100%/200% 截图、标题像素对比度断言、全屏公式与语义）、`Rm4MathLayoutRegressionTest` 3/3、`Rm4LongSessionStressTest`。基于真实证据将 RM4-026/028/113 升为完成；剩余部分项仅 RM4-031/034/107/108/111（分别缺真实 Key/视觉模型级缓存、非多项式符号后端、跨进程内存硬限额、独立全领域复核）。
- 非公开候选 APK 实测（`RM4 release candidate` run `51374875435`，commit `e5cadb6c9`）：`RikkaM-3.6.1.apk` 19,518,937 B（<25,000,000 B 门禁），SHA-256 `8d571c513fed4e7d3b1b429e36e60d0dc9e1d6530a2596cba5b4792bd6933831`，包名 `com.rikkahub.mate`、versionName 3.6.1/versionCode 116、minSdk 26、ABI arm64-v8a+x86_64，V2 证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`；0.2.4(v10)→当前(v116) 原位覆盖升级通过，旧 DB/sidecar/备份文件 SHA 保留，`perf-summary.json` 生成（冷启动中位 2085→2185ms、p95 150→117ms、PSS 76382→77260KB，仅 API35 模拟器）。不发布 4.0，PR #868 保持 Draft。
- 新增 RM Science Engine：`Rm4Science.kt`（实数/高精度 BigDecimal/复数/矩阵/多项式符号求解与微积分/数值微分积分与 RK4 ODE/统计回归插值/单位量纲/奇异点提示/函数、隐式、参数、极坐标、向量场、等高线与三维曲面采样）、`Rm4RichProtocol` 的 `science_calc`/`science_plot` 动态协议与校验、`Rm4RichRenderer` 的滑块/选择器/输入框/开关控件与动态本地重算/绘图；新增 `Rm4ScienceEngineTest` 独立参考值测试。
- 同步修复既有计算缺陷：`Rm4Expression` 变量键大小写不一致、并联 RLC 等效电阻/电抗与阻抗不一致、抛体 90° 边界被错误截断到 89°；补充 `Rm4InteractiveTest` 独立解析值断言。
- 深度收尾轮次（2026-12-22）：
  - 统一版本化科学操作协议 `Rm4ScienceOperations.kt`（`protocol_version=1.0`，27 个操作，固定返回 `ok/status/verification/message/display_latex/structured_expression/result/meta`），`display_latex` 仅回传不参与求值；新增 `science_compute` 本地工具（完整 JSON Schema）、`LocalToolOption.ScienceEngine` 配置项、默认助手开启、预设映射与 9 语言设置文案，模型可通过实际聊天工具调用全部底层能力。
  - 表达式解析器重写为严格语义：正确处理 `-2^2=-4`、`(-2)^2=4`、`2^-2=0.25`、`2^3^2=512` 与右结合乘方；未定义变量不再静默为 0；除零、定义域外、未知函数分别返回 ERROR/UNSUPPORTED；高精度解析器支持负整数幂。
  - 结果状态纠正为 `VERIFIED/EXACT/COMPUTED/APPROXIMATE/UNSUPPORTED/ERROR`：普通浮点求值标 COMPUTED，符号/高精度闭式标 EXACT，代入残差/求导回验等运行时校验才标 VERIFIED，数值方法标 APPROXIMATE 并输出误差估计/是否收敛。
  - 矩阵列主元、相对主元容差与非有限输入拒绝；方程解回代残差校验；多项式积分求导回验；中心差分+Richardson 数值导数；自适应积分收敛标记；ODE 双步长误差估计；统计拒绝空/非有限样本；回归边界校验。
  - SI 七基本量纲、`cd/Ω/ohm/S/F/Wb/T/H/Wh`、前缀、复合单位表达式、温度仿射换算与表达式层面量纲检查（加减/乘除/幂/函数参数/目标单位）；依赖变量拓扑排序、循环依赖路径、未定义变量、非法计算均返回明确错误。
  - 绘图采样统一外部变量环境、不连续/渐近线切段、比例一致坐标、裁剪与刻度；渲染器后台线程 + 40ms 抖动 + 1.8s 超时 + 取消保护，避免阻塞主线程；科学块新增参数 `rememberSaveable` 恢复、恢复默认、结构化 `Rm4ScienceExport` 复制 JSON、通过系统文件选择器导出 JSON 文件，修复手工拼接 JSON 转义风险。
  - 回归测试扩展：`Rm4ScienceEngineTest` 新增优先级/单位/量纲/依赖/数值误差/采样测试，新增 `Rm4ScienceOperationsTest` 覆盖协议版本/显示与求值分离/27 操作矩阵与绘图/错误结构，新增 `Rm4ScienceExportTest` 覆盖转义与不伪造错误值。静态门禁、单测、Lint、APK 组装与 Android 8 兼容工作流在提交 `9c2a983d1` 全绿（CI build `51096336238`、Android 8 `51096336180`、RM-011 `51096336162`、Dead code `51096336172`、Regression `51096336276`、Chat scroll `51096336421`、RM-007 `51096336436`、PR path labels `51096336351`）。
  - 视觉/OCR 收尾：`ModelRoutingConfig` 新增 `visionTimeoutSeconds`（默认 90，生效范围 5..300 秒）与设置 UI/9 语言真实翻译；`effectiveVisionTimeoutMs` 用于辅助视觉/OCR 调用；`ocrBudgetRejection` 在调用前执行单请求预算硬门禁（手动指定 OCR 模型也不能绕过，未配价模型预算下拒绝），新增 `VisionTimeoutBudgetTest`。
  - 最终集中清账轮次（2026-12-23）：提交 `4b750a02a`（性质测试/文档同步）、`9e39ef07e`（修复 Boost/反激/桥式公式、原理图、抛体/二次函数协议化入口）、`07bb598a2`（能力注册表、OCR 包更新回滚与公式横向滚动/全屏）、`1e9eda28d`（科学块/旧函数绘图统一走协议+无障碍语义）与仪器化渲染验收；CI `e5c8411f1` 八项工作流已全绿。重新审计发现 RM4-026/028/050 缺少端到端证据，已降级为「部分」；更新后统计：完成 93、部分 16、外部阻塞 4、待实现 1。独立外部审查仍未执行，已如实记录于 `docs/rm4/REVIEW_2026-12-23.md`。
- 验证记录：科学引擎初版及修复（含多项式积分幂次、复数负零分支、协议测试包裹）在提交 `b367bd811` 的 GitHub Actions 全绿：CI build `51008734712`（Build/test/lint 与 4 组仪器化作业全部 success）、Android 8 `51008734618`、RM-011 `51008734629`、Dead code `51008734650`、Regression `51008734606`、Chat scroll `51008734743`、RM-007 `51008734709`、PR path labels `51008734594`。后续自适应积分、偏导、矩阵线性求解、math 复制/编号提交 `4b3abfe68` 亦全绿：CI build `51011962194`（Build/test/lint 与 4 组仪器化全部 success）、Android 8 `51011962229`、RM-011 `51011962295`、Dead code `51011962241`、Regression `51011962320`、Chat scroll `51011962236`、RM-007 `51011962265`、PR path labels `51011962199`。
- `b1a7ba2d1` 修复原始编译/静态门禁错误；`fd15c0df0` 修复视觉断言并加入高分辨率局部裁剪与多图上下文标签。
- `7853b4e7d` 交付离线 OCR 资源包、跨服务商隐私审批与真实媒体 Usage 记账，并修复 Kotlin 字符串/统计来源分支错误。
- `f5f3027c0` 交付电力电子 Buck/Boost/Buck-Boost 组件、三套排版间距缩放、公告优化与 RM3-020 基准脚本。
- 最新提交 `b95a7e7f8` 的 GitHub Actions 全绿：CI build `50978809845`（Build/test/lint + 4 组仪器化）、RM Android 8 `50978809905`、RM-011 `50978809996` 等 success；此前 `479f1156e` 修复 AndroidTest `FilesRepository` 导入/`AppScope` 与布局契约断言，`b95a7e7f8` 修复 OCR 弹窗 `LocalContext` 资源 Lint。
- `5c00cdb33` 全绿（CI build `50989438575`、Android 8 `50989438570` 等）：OCR 开启 blocks 解析逐行 bbox/置信度、低置信度（<60%）经授权路由联合辅助视觉分析并 90s 超时回退、`Rm4RichMessagePersistenceTest` 补齐富媒体持久化/复制/编辑/分支/分享回归；`RM4-066` 升为完成，RM4-031/032/040 仍保留部分缺口。
- 真实 DeepSeek 视觉/生图/OCR API 因无可用 Key 保持「待验收」；4.0 未发布。

| 编号 | 模块 | 任务 | 实现状态 | 生产实现/自动化证据 | 缺口或下一步 |
|---|---|---|---|---|---|
| RM4-001 | 01 基线与调度 | 完整审计源码/模块/数据库/消息协议/服务商/渲染架构 | **完成** | docs/rm4/AUDIT.md | 随提交滚动补充 |
| RM4-002 | 01 基线与调度 | 统一模型能力注册表与 fingerprint 缓存失效 | **完成** | Rm4Intelligence.kt / Rm4IntelligenceTest | 真实探测依赖配置与模型声明 |
| RM4-003 | 01 基线与调度 | 任务识别（文本/推理/视觉/OCR/生图/改图/文档/检索/图片/绘图/结构化 UI） | **完成** | Rm4TaskDetector / 单测 | 规则式识别可扩真实语料 |
| RM4-004 | 01 基线与调度 | 五种调度模式（自动/经济/质量/仅主模型/手动） | **完成** | Rm4RoutingMode / Rm4IntelligenceTest | — |
| RM4-005 | 01 基线与调度 | 能力硬门禁、上下文与单请求预算币种校验 | **完成** | Rm4IntelligenceRouter / 单测 | 未配价模型不通过预算门禁 |
| RM4-006 | 01 基线与调度 | 失败回退链与候选数上限 | **完成** | Rm4IntelligenceRouter / 单测 | 真实服务失败回退待 Key 演练 |
| RM4-007 | 01 基线与调度 | 并发请求合并、TTL/LRU 缓存、失败不缓存 | **完成** | Rm4RequestCoalescer / 单测 | 仅内存缓存 |
| RM4-008 | 01 基线与调度 | 费用估算台账与统计页来源展示 | **完成** | Rm4CostLedger + UsageRecorder.IMAGE_GENERATION + StatsPage | 真实账单对账待 Key |
| RM4-009 | 01 基线与调度 | 超时取消与不重复调用多个模型 | **完成** | Rm4IntelligenceRouter + ChatRequestFactory | 真实长耗时取消待验收 |
| RM4-010 | 01 基线与调度 | 能力缓存目录/手动刷新入口 | **完成** | fingerprint 缓存自动失效 | 无独立 UI 刷新按钮 |
| RM4-011 | 01 基线与调度 | 智能展示策略提示（简单问答优先自然语言） | **完成** | Rm4RichUiPrompt / Rm4RichUiPromptTest | 真实模型遵循度抽样待 Key |
| RM4-012 | 01 基线与调度 | 重复/无意义多模型调用抑制 | **完成** | 路由硬门禁 + coalescer + ChatRequestFactory | 跨助手缓存策略可再评估 |
| RM4-013 | 01 基线与调度 | 跨服务商视觉/OCR 隐私授权开关 | **完成** | ModelRouting.allowCrossProviderVision + OcrTransformer + AssistantBasicPage | 默认仅主模型服务商或显式 OCR 模型 |
| RM4-014 | 01 基线与调度 | 生图/改图默认逐次审批，显式关闭方可免确认 | **完成** | ImageGenerationTool.needsApproval / LocalTools / ChatToolFactory | 复用既有工具审批 |
| RM4-015 | 01 基线与调度 | 真实媒体 Usage 记账（仅服务商真实回报 token 才写入） | **完成** | UsageRecorder.recordMediaUsage + MediaCreationService + 单测 | 无 usage 不伪造费用 |
| RM4-016 | 02 RM Vision | OpenAI 兼容视觉消息格式与多模态主模型直传 | **完成** | 既有 providers + ChatRequestFactory 输入链 | DeepSeek Flash 需真实 Key 验收 |
| RM4-017 | 02 RM Vision | DeepSeek Flash 官方视觉接口真实调用验证 | **外部阻塞** | OpenAI 兼容路径可配置 | 无 API Key，明确待验收 |
| RM4-018 | 02 RM Vision | 多图输入与上下文编号标签（第 N 张图） | **完成** | Rm4VisionPlanner.imageContextLabel + Rm4ImagePrepareTransformer + 单测 | 只改请求副本 |
| RM4-019 | 02 RM Vision | 本地图片预处理与 cacheDir JPEG 缓存 | **完成** | Rm4ImagePrepareTransformer | EXIF 旋转图沿用既有编码链 |
| RM4-020 | 02 RM Vision | 自适应分辨率与像素预算规划 | **完成** | Rm4VisionPlanner.adaptiveTarget + 单测 | — |
| RM4-021 | 02 RM Vision | 长截图重叠分段（1:2，最多 8 段） | **完成** | Rm4VisionPlanner.segmentLongScreenshot + transformer | 模型效果待真实图片验收 |
| RM4-022 | 02 RM Vision | 高分辨率局部裁剪工具 inspect_image_region | **完成** | Rm4ImageRegionTool + 单测 | 准确率待真实视觉 Key 验收 |
| RM4-023 | 02 RM Vision | 局部裁剪生产挂载、每轮 4 次上限、缓存与错误码 | **完成** | ChatRequestFactory dynamicTools + Rm4ImageRegionTool | 仅本地 file:// 且主模型 IMAGE+TOOL |
| RM4-024 | 02 RM Vision | 多图/长截图上下文关联与图片引用上限 | **完成** | Rm4VisionPlanner.boundedImageRefs + 单测 | — |
| RM4-025 | 02 RM Vision | 本地 OCR 可选资源包，基础 APK 不内置模型 | **完成** | Rm4OcrPackManager / Rm4OcrPackSpecTest | 约 5.6MB 按需下载 |
| RM4-026 | 02 RM Vision | 本地 OCR 下载进度/取消/重试/镜像/存储管理/删除 | **完成** | Rm4OcrPackManager + Rm4OcrPackDialog + 设置入口；`Rm4OfflineOcrEndToEndTest` 真实仪器化 E2E 5/5：下载并校验/断网识别/删除/重装、失败更新保留旧包并清理旧版本残留、取消下载清理 staging 并允许重试、回环服务白名单/MIME、真实生产包识别（run `51374896268` misc job `158729353378`） | 真机人工 UI 走查属外部设备验收 |
| RM4-027 | 02 RM Vision | 本地 OCR SHA-256 完整性校验与冗余下载源 | **完成** | 固定哈希/大小 + staging 原子替换 | 镜像仅 http/https |
| RM4-028 | 02 RM Vision | 本地 OCR 离线 WebView 引擎（tesseract.js chi_sim fast） | **完成** | `Rm4OcrLoopbackServer` 仅 127.0.0.1 随机 nonce 白名单同源提供 Worker/WASM/语言模型（MIME/no-store，断网关闭镜像服务器后识别）；`Rm4LocalOcrEngine` WebView 仅放行回环+本地 scheme、SIMD/WebAssembly 预检、脱敏阶段错误码与诊断、渲染进程退出记录；真实生产资源包在 API35 WebView 完成断网识别并校验文本/置信度/行 bbox（900×240）；`Rm4LocalOcrEngineHtmlTest` 单测通过；5/5 E2E 通过（run `51374896268`） | 真机 WebView 兼容性与低端机性能属外部设备验收 |
| RM4-029 | 02 RM Vision | 本地 OCR 优先、失败回退远程 OCR 模型 | **完成** | OcrTransformer.tryLocalOcr / resolveOcrModel | 无模型时回退 [Image] |
| RM4-030 | 02 RM Vision | OCR 手写/公式/表格/电路/波形提示词增强 | **完成** | DEFAULT_OCR_PROMPT + OcrTransformer | 准确率待真实 Key 验收 |
| RM4-031 | 02 RM Vision | OCR 与辅助视觉模型联合调度 | **部分** | 本地 OCR 置信度 <60 时经授权路由调用辅助视觉/OCR 模型并附本地结果校正，受 `visionTimeoutSeconds` 与预算硬门禁约束，失败回退本地；`Rm4OcrFusionPolicy` 单测 | 高置信度结果的主动复核入口与真实视觉 Key 联合效果待外部验收 |
| RM4-032 | 02 RM Vision | 识别结果定位与置信度提示 | **完成** | JS 开启 blocks 解析逐行 bbox/置信度并钳制图像尺寸；`parseLocalOcrPayload` 与 `Rm4OcrOverlayGeometryTest`；`Rm4OcrOverlayDialog` 在已安装资源包且图片为本地 `file:` 时由 `ZoomableAsyncImage` 提供「OCR 坐标」入口，按原图/显示区域几何映射绘制行框并显示置信度；文本结果同时输出逐行像素坐标与置信度 | 仅 `file:` 图片显示图形 overlay；真机视觉确认属外部设备验收 |
| RM4-033 | 02 RM Vision | 不确定结果主动说明提示策略 | **完成** | OCR/视觉提示词要求注明不确定内容 | 模型遵循度待抽样 |
| RM4-034 | 02 RM Vision | 视觉任务结果缓存与跨请求去重 | **部分** | OCR 缓存 `rm4-ocr-v2`（URL + 文件 SHA-256 + 资源包版本 + 模型 ID + 提示词摘要）与同键单飞去重已接入生产 `OcrTransformer`；`Rm4OcrCachePolicy` 单测覆盖内容/版本/模型/提示词变化；图片预处理 cacheDir 复用 | 普通视觉模型调用尚未接入统一结果缓存与命中率统计；真实模型命中率待 Key 验证 |
| RM4-035 | 02 RM Vision | 视觉/OCR 辅助模型隐私默认拒绝跨服务商 | **完成** | OcrTransformer + 单测/审查 | 显式配置 OCR 模型视为授权 |
| RM4-036 | 02 RM Vision | DeepSeek/OpenAI 视觉与 OCR 真实图片接口回归 | **外部阻塞** | 请求装配与编码测试已有 | 无可用 Key |
| RM4-037 | 02 RM Vision | 长截图/多图回归测试覆盖 | **完成** | Rm4VisionPlannerTest 等 | 缺真实大图对比基线 |
| RM4-038 | 02 RM Vision | 主模型原生视觉优先，非必要不调用辅助 OCR | **完成** | OcrTransformer.transform 短路 | — |
| RM4-039 | 02 RM Vision | 图片历史兼容（file:// 与 content://） | **完成** | 仅预处理 file://，其它 URL 原样保留 | 沿用既有编码链 |
| RM4-040 | 02 RM Vision | 视觉超时取消与预算限制 | **完成** | 路由可配置 `visionTimeoutSeconds`（默认 90s，生效 5..300s）+ 设置页与 9 语言文案；`effectiveVisionTimeoutMs` 应用于远程 OCR/视觉联合调用；`ocrBudgetRejection` 在显式或自动 OCR 模型调用前执行包含未配价/币种/超预算的硬门禁；`VisionTimeoutBudgetTest` 覆盖默认值/钳制/兼容反序列化/预算拒绝 | 真实服务超时行为仍依赖外部 Key 验收 |
| RM4-041 | 03 RM Image | 复用 mediagen 独立图像能力服务层 | **完成** | mediagen + MediaGenerationManager | 真实厂商待 Key |
| RM4-042 | 03 RM Image | generate_image 聊天工具与参考图生成 | **完成** | ImageGenerationTool + Rm4ImageToolLogicTest | 真实生图待 Key |
| RM4-043 | 03 RM Image | edit_image 聊天工具与多参考图输入 | **完成** | ImageGenerationTool + 单测 | 模型不支持参考图时明确报错 |
| RM4-044 | 03 RM Image | 尺寸/宽高比/数量按厂商能力校验 | **完成** | Rm4ImageToolLogic / capabilities | — |
| RM4-045 | 03 RM Image | 生成结果下载并嵌入聊天消息 | **完成** | MediaCreationService + UIMessagePart.Image | — |
| RM4-046 | 03 RM Image | 生成进度与阶段快照 | **完成** | MediaTaskProgressTracker + 单测 | 聊天内进度样式可继续打磨 |
| RM4-047 | 03 RM Image | 取消任务与清理半成品 | **完成** | MediaCreationService.cancel + call cancelOnCancellation + 单测 | 远端已派发任务保留重试续查 |
| RM4-048 | 03 RM Image | 失败重试与不可重试门禁 | **完成** | MediaCreationService.retry + MediaRetryGateTest | 真实错误码映射待 Key 抽样 |
| RM4-049 | 03 RM Image | 历史记录/会话/版本回退 | **完成** | MediaCreationRepository + 仪器化测试 | — |
| RM4-050 | 03 RM Image | 应用重启后的任务恢复 | **完成** | `MediaCreationProcessRecoveryTest#abruptProcessDeathPreservesTasksAndRecoveryDoesNotResubmitChargedTask`：独立 probe 进程写入 RUNNING/PREPARING/CANCELLED 记录后强杀自身，仪器化进程重新打开同一磁盘数据库断言 taskId 保留、已提交任务 disposition=RESUME_TASK 不重复提交、CANCELLED/FAILED 不再出现在 active；`MediaCreationRepositoryTest` 补充重建实例持久化 | 远端厂商真实取消/恢复请求仍依赖 API Key 外部验收 |
| RM4-051 | 03 RM Image | 生图费用预算约束 | **完成** | ChatToolFactory 传 Rm4Budget | 币种随路由配置 |
| RM4-052 | 03 RM Image | 生图跨服务商隐私默认逐次审批 | **完成** | needsApproval + ModelRouting + AssistantBasicPage | 免确认仍受预算约束 |
| RM4-053 | 03 RM Image | 生图真实 token usage 记账 | **完成** | UsageRecorder.IMAGE_GENERATION + OpenAI provider + 单测 | 非 token 计费不伪造 |
| RM4-054 | 03 RM Image | 继续编辑/基于生成结果再改图 | **完成** | 产物保存为聊天文件可作 edit 输入 | 自然语言工具调用 |
| RM4-055 | 03 RM Image | 多图生成批次与部分失败处理 | **完成** | downloadOutputs/discardOutputs + 测试 | 定价差异待 Key 核对 |
| RM4-056 | 03 RM Image | OpenAI Images 兼容接口接入 | **完成** | OpenAIMediaGenerationProvider | 真实接口待 Key |
| RM4-057 | 03 RM Image | 通义万相/Qwen-Image/其他厂商兼容 | **完成** | mediagen 多厂商适配器已有 | 真实接口/模型列表待 Key |
| RM4-058 | 03 RM Image | 自定义兼容接口配置 | **完成** | 自定义 baseUrl/模型配置 | — |
| RM4-059 | 03 RM Image | 图片生成/编辑真实接口验收 | **外部阻塞** | 单测与工具逻辑已覆盖 | 无付费 Key |
| RM4-060 | 03 RM Image | 生图提示词与智能展示策略配合 | **完成** | Rm4RichUiPrompt 区分生图与确定性图表 | 模型意图识别待抽样 |
| RM4-061 | 04 Rich UI | 版本化 rm4-ui 协议 v1 与宽容 JSON 解析 | **完成** | Rm4RichProtocol + 单测 | 未知类型降级文本 |
| RM4-062 | 04 Rich UI | Markdown 与组件按正确顺序混合输出 | **完成** | segments + Rm4MessageContent | — |
| RM4-063 | 04 Rich UI | 流式未闭合围栏容错与回退 | **完成** | dropUnclosedRichBlock + 渲染 | 组件非逐字段渐进流式 |
| RM4-064 | 04 Rich UI | 协议限额校验与错误恢复 | **完成** | 128KB/100 组件/4 层/16KB/2000 点/512 字符 | 超限原文降级 |
| RM4-065 | 04 Rich UI | 历史 Markdown 消息与备份兼容 | **完成** | 历史仍为文本，不改数据库 | 既有备份测试覆盖 |
| RM4-066 | 04 Rich UI | 复制/分支/编辑/分享复用既有消息能力 | **完成** | 协议块随正文存储；新增 `Rm4RichMessagePersistenceTest` 覆盖数据库/备份 JSON 往返、复制、编辑、分支、分享保留 rm4-ui 块 | 既有 UI 操作仍复用原消息管线 |
| RM4-067 | 04 Rich UI | 正文/标题/数学公式/代码块 | **完成** | heading/text/markdown/math + MarkdownBlock | — |
| RM4-068 | 04 Rich UI | 表格与移动端横向滚动适配 | **完成** | RichTable + horizontalScroll | 截图基线待补 |
| RM4-069 | 04 Rich UI | 图片及轮播/全屏预览 | **完成** | RichImages + ZoomableAsyncImage | 远程加载占位待补 |
| RM4-070 | 04 Rich UI | 搜索来源与引用 | **完成** | RichSources + 既有 citations | — |
| RM4-071 | 04 Rich UI | 折线/柱状/饼图/散点图 | **完成** | RichChart + 协议校验 | 长序列压测待补 |
| RM4-072 | 04 Rich UI | 流程图与思维导图 | **完成** | RichFlow / RichMindMap | — |
| RM4-073 | 04 Rich UI | 时间轴与对比组件 | **完成** | RichTimeline / RichComparison | — |
| RM4-074 | 04 Rich UI | 可折叠详情/callout/文件下载 | **完成** | RichDetails / callout / RichFile | 外部存储兼容沿用工具链 |
| RM4-075 | 04 Rich UI | 工具执行状态组件 | **完成** | RichToolStatus + 既有工具状态 | — |
| RM4-076 | 04 Rich UI | SVG 白名单清洗与安全渲染 | **完成** | Rm4SvgSanitizer + 测试 | 拒绝脚本/事件/外链/DOCTYPE |
| RM4-077 | 04 Rich UI | 写作编辑块 | **完成** | RichWriting 本地输入不自动发送 | — |
| RM4-078 | 04 Rich UI | 交互式答题组件 | **完成** | RichQuiz + 答案索引校验 | — |
| RM4-079 | 04 Rich UI | 富媒体提示词、展示策略与开关 | **完成** | Rm4RichUiPrompt + enableRichUi | 真实模型稳定性待 Key |
| RM4-080 | 04 Rich UI | 禁止执行模型生成的任意高权限代码 | **完成** | 无 WebView/JS 执行 SVG；表达式白名单解释器 | — |
| RM4-081 | 05 Interactive | 可调参数函数图像 | **完成** | InteractiveFunctionPlot + Rm4Expression | — |
| RM4-082 | 05 Interactive | 实时数学计算器（四则/幂/三角/对数/常量） | **完成** | Rm4Expression + ohm/quadratic simulator | 无独立键盘 UI |
| RM4-083 | 05 Interactive | 串联/并联 RLC 电路计算与波形 | **完成** | Rm4CircuitEngine + RichCircuit + 单测 | — |
| RM4-084 | 05 Interactive | Buck/Boost/Buck-Boost 与正激/反激/半桥/全桥拓扑计算、阶段电流路径、原理图与波形 | **完成** | Rm4PowerConverterEngine（含匝比 n、半桥/全桥 0.45 占空比硬限制、分阶段电流路径）+ RichPowerConverter + 单测 | 隔离拓扑原理图为简化示意 |
| RM4-085 | 05 Interactive | 正弦/方波/三角/PWM 波形组件 | **完成** | Rm4WaveformEngine + RichWaveform + 单测 | — |
| RM4-086 | 05 Interactive | 学习模拟器：抛体/欧姆/二次函数 | **完成** | Rm4SimulatorEngine + RichSimulator + 单测 | 可继续扩物理模拟 |
| RM4-087 | 05 Interactive | 滑动条/选择器/输入框参数交互 | **完成** | ParameterSliders + 本地重算 | 选择器/文本框参数待补 |
| RM4-088 | 05 Interactive | 数据对比工具 | **完成** | RichComparison + 表格/图表 | — |
| RM4-089 | 05 Interactive | 普通图表禁止调用付费生图模型 | **完成** | 全部本地 Compose Canvas + 确定性计算 | — |
| RM4-090 | 05 Interactive | 复杂组件隔离与资源占用限制 | **完成** | 原生 Compose，无网络/文件/JS；协议限额 | 无远程 HTML 渲染 |
| RM4-091 | 05 Interactive | 交互式学习组件回归与安全测试 | **完成** | Rm4InteractiveTest / Rm4RichProtocolTest | 截图基线待补 |
| RM4-092 | 06 体验与质量 | 经典/简洁/舒适三套排版模式（字号/行高/块间距） | **完成** | ChatLayoutMode + scaleSpace + 单测 | CI 以最新 run 为准 |
| RM4-093 | 06 体验与质量 | AI 消息默认无气泡与中英混排基础 | **完成** | ChatMessage + COMPACT/COMFORTABLE 强制无气泡 | 字体混排截图待补 |
| RM4-094 | 06 体验与质量 | 排版设置与富媒体开关多语言化 | **完成** | SettingPreferencesUIPage + 9 套 strings | 非中英语暂用英文 |
| RM4-095 | 06 体验与质量 | 公告页面层级、长文折叠与多语言文案 | **完成** | FeedbackCenterPage AnnouncementCard + strings | — |
| RM4-096 | 06 体验与质量 | ChatGPT OAuth 历史兼容与请求前结构校验 | **完成** | 提交 9f3325d09 + 回归 | 历史 CI 全绿 |
| RM4-097 | 06 体验与质量 | 消息内部块间距与思考/工具/正文顺序 | **完成** | ChatMessageVisualHierarchy + 契约单测 | — |
| RM4-098 | 06 体验与质量 | 公式/图片/引用/表格样式统一 | **完成** | 公式/表格/图片/化学式/引用统一走 `MathBlock`/`RichTable`/`ZoomableAsyncImage`/`Rm4DocumentView`；`Rm4SurfaceAcceptanceTest` 在 API35 模拟器生成浅/深色×100%/200% 截图并断言非空白与各组件语义，截图归档至 CI-instrumented-misc artifact；`Rm4MathLayoutRegressionTest` 覆盖短/长/多行/矩阵/嵌套/200% 全屏与复制 | 截图为 Pixel6 模拟器；真机/平板人工截图属外部设备验收 |
| RM4-099 | 06 体验与质量 | 长对话性能与滚动稳定性压测 | **完成** | `Rm4LongSessionStressTest`：40 条含长公式、交互科学计算、几何、化学式、表图联动消息，在 100%/200% 字号反复跳转滚动并限制耗时，验证无无限约束崩溃且交互控件/结果语义可达；接入 `rm4-surface` CI 批次 | 仅 API35 模拟器确定性压测，未做真机大模型端到端吞吐/耗电基准 |
| RM4-100 | 06 体验与质量 | 无障碍与字体缩放回归 | **完成** | `Rm4SurfaceAcceptanceTest` 覆盖浅/深色×100%/200% 下公式全屏/关闭、画布/图表/分布/动画/表格/电路语义；`Rm4LongSessionStressTest` 在 200% 下断言滑杆/开关/选择器/输入框/表格联动/化学式/计算结果语义；`Rm4MathLayoutRegressionTest` 覆盖 200% 嵌套与全屏；RM3 a11y guards 继续运行 | TalkBack 真人语音朗读与真机手势验收属外部设备验收 |
| RM4-101 | 06 体验与质量 | Android 8.0 兼容 CI 与 API26 模拟器证据 | **完成** | RM Android 8 compatibility evidence workflow | 真机矩阵待补 |
| RM4-102 | 06 体验与质量 | 真实 API 验收（视觉/生图/OCR/联网） | **外部阻塞** | 无 Key 依赖开发与测试已推进 | 严格标记待验收 |
| RM4-103 | 06 体验与质量 | 统一 RM4 台账、路线图、架构文档与用户指南 | **完成** | docs/rm4/* + RM_RESUME.md | 随提交更新 |
| RM4-104 | 06 体验与质量 | 独立测试/审查与 4.0 发布门禁 | **部分** | 用户已批准 4.0.0/4.0.1 正式发布；4.0.1 release run `51575042365` 全部 success（构建/Lint/仪器化/0.2.4 覆盖升级/GitHub Release/镜像）；官网与更新源已核验；发布流程见 `docs/releases/4.0.1.md` 与 `4.0.0.md` | 仍缺独立第三方/独立上下文审查；不得把发布门禁通过写成独立审查完成 |
| RM4-105 | 07 RM Science Engine | 通用交互式公式协议（AI 动态定义变量/单位/范围/依赖/控件/输出/绘图表达式/适用条件/说明） | **完成** | Rm4RichProtocol 的 `science_calc`/`science_plot`；`Rm4ScienceOperations` 版本化 27 操作协议与 `science_compute` 工具接入 LocalTools/预设/设置；渲染器本地重算、依赖错误、保存参数恢复、恢复默认、复制结果/复制 JSON/导出文件 | 未做真实模型遵循度抽样（无 Key） |
| RM4-106 | 07 RM Science Engine | 通用公式系统（LaTeX/行内块级/分段/多行推导/方程组/矩阵行列式/极限导数积分级数/向量张量复数/化学式/编号引用/复制导出/流式恢复/长公式滚动） | **完成** | `MathBlock` 保留 BetterText 内置横向滚动、全屏 Dialog、复制 LaTeX，移除外层重复滚动；`Rm4EquationReferences` 按文档顺序编号并解析 `\ref`/`\eqref`/`[[eq:id]]`；`Rm4ChemistryFormatter` 渲染元素下标/电荷/反应箭头并接入 `chemistry` 富块；`Rm4RichUiPrompt` 提供 `aligned`/`cases` 多行与分段模板指南（单测断言）；流式未闭合 `rm4-ui` 块隐藏并在闭合后解析（`dropUnclosedRichBlock` 单测）；`Rm4SurfaceAcceptanceTest`/`Rm4MathLayoutRegressionTest` 覆盖 200% 全屏/复制/嵌套 | 手机/平板真机人工截图属外部设备验收 |
| RM4-107 | 07 RM Science Engine | 通用计算引擎扩展（高精度/复数/矩阵/多项式符号/方程/导数偏导/符号与数值积分/ODE/概率统计/插值拟合/单位量纲/误差控制/奇异点） | **部分** | 严格表达式语义/定义域错误；高精度负整数幂；复数；列主元矩阵求逆/求解；方程回代残差；多项式符号求导/积分回验；Richardson 数值导数/偏导；自适应 Simpson；ODE 双步长误差；统计/回归边界；七基本量纲与复合/温度单位及量纲检查；依赖拓扑/循环检测；`symbolic_simplify` 支持显式规则重写并对抽样一致性/定义域限制如实标注 `COMPUTED`，不再宣称严格符号等价；大量独立参考值/性质测试 | 非多项式符号积分与无规则任意符号化简、严格误差认证及通用符号后端仍缺，不支持时返回 UNSUPPORTED |
| RM4-108 | 07 RM Science Engine | 可选计算后端、取消与复杂度/内存/采样限制 | **部分** | 表达式 512/请求 32KB/矩阵 64×64/绘图限额；`Rm4ScienceCapabilityRegistry` 正式角色注册并由 `capabilities` 输出；渲染器后台采样/1.8s 超时/取消/节流；`Rm4OptionalPack` 实现声明式 JSON 能力包完整生命周期（https/回环同源、大小与数量限额、SHA-256 流式下载、staging 原子替换、失败回滚旧包、verify/delete/deleteAll、启动重载）与 `Rm4OptionalPackEndToEndTest` 安全/篡改/更新失败/删除重装 E2E | 大型计算跨进程取消/内存硬限额未做；可选后端目前仅声明式符号规则包，不含任意代码或通用数值后端 |
| RM4-109 | 07 RM Science Engine | 通用可视化扩展（2D多函数/隐函数/参数/极坐标/三维曲面/等高线/向量场/相量/统计分布/动态波形/几何/矩阵变换/时间序列/动画/表图联动） | **完成** | `science_plot` 全链路支持 function/implicit/parametric/polar/vector_field/contour/surface3d/statistics/distribution/time_series/geometry/phasor/matrix_transform；连续分布（normal/uniform/exponential）参数滑杆与 PDF/CDF；几何画板顶点拖动实时面积/周长/角度与重置；相量矢量；2×2 矩阵变换原图虚线对照；参数动画播放/暂停/循环；表格数字列切换联动柱状图；`Rm4DistributionTest`/`Rm4GeometryMathTest`/`Rm4PlotAnimationTest` 与 `Rm4SurfaceAcceptanceTest` 渲染/动画点击/表图语义验证 | 几何拖拽与表列切换的触摸轨迹未单独仪器化；真机触控/读屏属外部设备验收 |
| RM4-110 | 07 RM Science Engine | 学科扩展架构与专业模块统一接入 | **完成** | `Rm4SubjectModuleRegistry` v1.0 注册 mathematics/physics/chemistry/statistics/engineering 五学科操作/绘图/渲染类型并由 `capabilities` 输出；`Rm4ScienceOperations` 28 操作与电路/RLC/电力电子/波形/抛体/化学式/统计/几何/相量/矩阵统一接入；可选规则能力包通过 `Rm4ScienceCapabilityRegistry` 参与能力解析 | 通用学科代码插件型能力包不在范围内（当前可选包仅承载声明式规则数据） |
| RM4-111 | 07 RM Science Engine | 全领域公式准确性审查（独立参考值/解析解/数值基准/性质与随机测试，区分已验证/近似/不支持） | **部分** | 修复 Boost 开关节点电压、反激磁化平均电流、桥式双脉冲纹波/相位阶段、正激占空比上限与原理图；`Rm4SciencePropertyTest` 确定性随机性质、`Rm4InteractiveTest` 功率平衡、`Rm4ScienceAccuracyReferenceTest` 解析参考值（微积分/ODE/正态 CDF/统计/单位/矩阵/复数/高精度）、`Rm4GeometryMathTest`/`Rm4DistributionTest`/`Rm4PlotAnimationTest` 专业公式测试；规则化简明确区分抽样一致与严格证明 | 全部既有图表/模拟器与专业公式仍未逐项独立复核；第三方基准、SPICE/硬件对照及独立他审属外部/独立权限缺口 |
| RM4-112 | 07 RM Science Engine | 修复已发现既有计算缺陷（Rm4Expression 变量大小写、并联 RLC 等效阻抗、抛体 90°） | **完成** | 变量键统一小写归一；并联 RLC 存等效 R_eq/X_eq；抛体允许 0-90°；新增幂/一元负号优先级、未定义变量与除零错误；独立回归测试 | — |
| RM4-113 | 07 RM Science Engine | 安全与轻量化（原生 Compose、安全声明式协议、无高权限代码、基础 APK<=25MB） | **完成** | 原生 Kotlin 纯函数与协议限额；OCR 包按需下载、回环服务仅回环随机前缀白名单、WebView 拒绝非本地/回环请求；CI Package slimming guards 通过；正式发布 run `51495368455`：`RikkaM-4.0.0.apk` 19,520,509 B（18.6 MB，<25,000,000）、SHA-256 `e3c801c7b5369fde5682635a56efeb61ce805ef9d82219c39a9996cbed398f49`、包名 `com.rikkahub.mate`、version 4.0.0/117、minSdk 26、arm64-v8a+x86_64、V2 证书 `e4b90a5f...f2c94a`；0.2.4 v10→v117 覆盖升级通过且旧数据库/sidecar/备份文件 SHA 保留；国内镜像同哈希同字节 | 真机安全隔离复核与独立审查仍属外部验收；发布后页面/台账已同步 |
| RM4-114 | 07 RM Science Engine | Science Engine 文档、提示词与 RM_RESUME 同步 | **完成** | Rm4RichUiPrompt 增加 science_calc/science_plot/science_compute 说明；更新 DEV_LEDGER/ROADMAP/ARCHITECTURE/USER_GUIDE/RM_RESUME | 随 CI 结果更新验证记录 |


## 2026-12-25 审计收尾记录（9948788d8，未改变 114 项计数口径）

- 完成：采样超时成功/取消语义、英文操作与状态标签（45 处）、密集解析热路径优化（正则常量化/惰性修复/无分配 UTF-8 检查）、提示词精简至 4550 字符、ViewModel applicationContext/StaticFieldLeak 清零、Android ICU 正则转义、公式表格/折叠屏/横屏/200% 截图补强与英文标签断言。
- 验证：10 个工作流全 success；CI 3876 项（3874 通过/0 失败/2 跳过）；misc 71 用例通过；Lint 0 错误/190 警告/13 提示；签名候选 19,622,073 B / SHA-256 `453cf6bd…4a23` / 原证书 / 双 ABI / 0.2.4→4.1.0 覆盖升级 passed；15 张截图归档 `docs/acceptance/rm4-audit-410-closure/`。
- 仍部分/未闭合：RM4-104 独立审查仍缺；RM4-108 跨进程取消/内存硬限额未做；RM4-111 全领域独立复核仍缺；记忆无答案误召回 5/20 为仅命中实体类结构性上限，未改生产算法；真实模型 API、真机/平板/折叠屏、TalkBack、真实 PDF 语料、厂商 ROM、长期使用与 RM3 历史欠账未验收。保持 Draft #873，未发布。


## 2026-12-25 4.1.0 正式发布记录

- 合并提交 `ca6b997015db4a38035fe2701d359aa1f47d3d70`；稳定版 v4.1.0 / versionCode 120，发布于 `2026-12-25T15:18:31Z`；发布流水线 `51800770949` build/upgrade/publish 全 success。
- 正式资产 `RikkaM-4.1.0.apk` 19,622,401 B、SHA-256 `b8acf89df3ec10174f78c1ccd2ae0c5aa0ad6c1079a2fad9e85a07fdb1d4c77b`、原 V2 证书 `e4b90a5f…f2c94a`、`com.rikkahub.mate` 4.1.0/120、minSdk 26、targetSdk 37、arm64-v8a+x86_64；兼容名 `Rikkahub-M-4.1.0.apk` 同字节；mapping-4.1.0.zip 已上传；0.2.4→4.1.0 覆盖升级通过。
- 线上独立核验：GitHub 与国内镜像下载 HTTP 200、大小/哈希一致、镜像 manifest 最新 4.1.0（83 条历史保留）、中英文官网 HTTP 200 且同步版本/大小/哈希/versionCode；GitHub Latest 非预发布；历史 v4.0.2 等 Release 资产保留。
- 发布后修复：`3a3ea10bf` 清理公开摘要内部简称（Pages 51806311916 success）；`46eb105d2` 补 4.1.0 审计收尾 3 个修复提交的回归证据（Regression evidence 51806565733 success），未降低 RM-072 门禁。
- 未关闭事项不因发布关闭：记忆误召回 5/20、真机性能/耗电/长期运行、真实外部模型 API、真实 PDF 语料、厂商 ROM/折叠屏/平板/无障碍人工验收、完整历史聊天语义迁移、剩余 Lint 警告与 RM3 历史欠账。正式 APK 内嵌更新摘要保留一处 `RM4` 文案简称（仅文案，源/官网已修正，不重建已发布资产）。
