# RikkaM 4.0 Resume / Codex 接管说明（2026-12-23）

- 仓库：`https://github.com/cs9527h/RikkaM`，分支：`feat/rm4-multimodal-workspace`，PR #868（Draft，不发布 4.0）。
- 已全绿基线：`e5c8411f1`（CI build `51100138932`、Android 8 `51100139312`、RM-011 `51100139015`、Dead code `51100139026`、Regression `51100138875`、Chat scroll `51100138988`、RM-007 `51100138931`、PR path labels `51100138938` 全部 success）实现视觉/OCR 可配置超时（5–300s）、OCR 路由预算门禁与 9 语言设置项；`9c2a983d1`（CI build `51096336238` 等 8 项全绿）实现科学结果结构化 JSON 导出/文件导出/参数状态保存；更早 `29d57926b`、`5c00cdb33` 等全绿记录保留在 git/历史记录中。
- 2026-12-23 无限宽度布局缺陷修复（全绿）：`c8d6019a7` 的 CI build `51271312871` 全部通过（Build/test/lint、主仪器化、guards、pr-only、misc），Android 8 `51271312843` 及其他六项工作流均 success。
  - `MathBlock.kt` 移除外层重复 `horizontalScroll`，保留 BetterText `LatexBlock` 内置横向滚动与全屏 Dialog/复制 LaTeX，消除 `Horizontally scrollable component was measured with an infinity maximum width constraints`。
  - 新增 `Rm4MathLayoutRegressionTest`（3 用例）：短公式无全屏入口、超长/多行推导/矩阵/嵌套 details+表格在 100% 与 200% 字号渲染、200% 全屏打开/复制/关闭；接入 `daily-build.yml` 的 `rm4-surface` 批次并与 `Rm4SurfaceAcceptanceTest` 同跑（4+3=7 cases 通过）。修正验收测试四位有效数字预期 `P = 10.00 W` 并为 200% 溢出内容增加滚动定位；未删除测试、未禁用滚动或降低字号。
  - 中间提交：`2a54c7563`（布局生产修复与回归初稿）、`8f7055224`、`9cf670def`、`01eec9f5c`（测试编译/滚动定位修正）、`c8d6019a7`（最终全绿）。
- 最终集中清账批次（2026-12-23，最新 CI 以 GitHub Actions 实际结果为准）：
  - `4b750a02a`：提交 `Rm4SciencePropertyTest.kt`（确定性随机性质测试）并同步 5 份 RM4 文档到 e5c 基线。
  - `9e39ef07e`：修复 Boost 开关节点关断电压为 `Vout`（非 `Vin+Vout`）；反激 CCM 磁化平均电流改为 `Io·n/(1-D)` 并满足独立功率平衡；正激 1:1 复位占空比上限 0.45；半桥/全桥纹波按 2f 与双脉冲、三阶段；新增 `Rm4PowerSchematic` 元数据与原理图绘制/阶段/随机功率平衡测试。
  - `07bb598a2`：新增正式 `Rm4ScienceCapabilityRegistry` 并由 `capabilities` 输出；`MathBlock` 长公式横向滚动/全屏/复制 LaTeX（主题间距令牌通过 RM-011）；`Rm4OcrPackManager` 事务式更新回滚旧包、删除清理全版本目录。
  - `1e9eda28d`：`Rm4ScienceOperations.executeEvaluateReal/executeFunctionPlot` 协议入口；科学计算块、旧函数绘图、抛体/二次函数统一走结构化协议；后台 40ms 节流/1.8s 超时/取消；绘图与电路 Canvas 增加无障碍语义。
  - `310653400`：新增 `Rm4SurfaceAcceptanceTest`（浅/深色 × 100%/200% 字号真实渲染、非空白像素、画布语义、长公式全屏打开/关闭）；后续无功能提交修正该批次遗留的 `Rm4RichRenderer` 缺失导入并重新触发 CI。
- 2026-12-23 最终清账续批（A/B/D 组生产与证据）：
  - `77e65f38a`：新增 `Rm4RichContentHelpers.kt`（公式编号/交叉引用、化学式格式化、OCR 缓存策略）与 `Rm4SubjectModuleRegistry.kt`（五学科正式模块注册）；`Rm4RichRenderer` 接入公式引用、`chemistry` 富块、`statistics` 直方图与 `time_series` 折线；`Rm4ScienceOperations` 扩展统计/时间序列结构化采样；`OcrTransformer` 缓存升级为内容哈希+资源包/模型/提示词键并增加单飞去重；补充 `Rm4RichContentHelpersTest`、`Rm4ScienceAccuracyReferenceTest` 与 `MediaCreationRepositoryTest` 重建实例持久化用例。
  - `5710aad7a`：修复统计直方图横轴范围表达式优先级；`2770f1067`：允许 statistics/time_series 无表达式采样并修正化学式测试断言；`9377635c4`：修正统计直方图样本总数断言为 4。
  - 最新代码提交 `9377635c4` 的主 CI build `51292984511` 已全部 success（Build/test/lint、guards、主仪器化、misc、pr-only 等）；Android 8 run `51292984520` 首轮因模拟器启动后 `adb: device offline` 导致首个分片 cases=0 而失败，属基础设施瞬断而非代码失败；当前 PAT 无 Actions rerun 权限，通过后续文档提交重新触发验证，未伪造通过。
  - 本轮仍不将 RM4-026/028/031/032/034/050/098/099/100/106/107/108/109/110/111/113 标为完成；新增代码只缩小对应缺口，缺口仍以 `docs/rm4/DEV_LEDGER.md` 与 `docs/rm4/REVIEW_2026-12-23.md` 为准。
- 台账与审计：114 项重新复核后统计为**完成 93、部分 16、外部阻塞 4、待实现 1**；RM4-026/028/050 因缺真实端到端证据从完成降级为部分。新增 `docs/rm4/REVIEW_2026-12-23.md` 如实记录审查由同一开发 Agent 完成、**非独立他审**，并列明 RM3 120 项分布（0 未开发/6 开发中/99 代码完成/14 自动化验证通过/1 待真实环境/0 最终完成）及 001/020/075/079/114/115/120 欠账。
- 通用科学计算升级（RM4-105～114）：`b367bd811`、`4b3abfe68` 已全绿；当前已具备高精度/复数/矩阵/多项式/数值微积分/ODE/统计/单位量纲/依赖拓扑、7 模式绘图、结构化 JSON/文件导出、参数保存恢复、长公式全屏/滚动、能力注册表和协议化交互组件。仍未完成：编号交叉引用/分段多行/化学式/流式恢复/真实截图基线、非多项式符号后端与严格误差认证、可选能力包安装/更新/校验/卸载/降级、几何/相量/矩阵变换/统计分布/时间序列/动画/表图联动、全领域他审。
- 更早：`b95a7e7f8` 修复 OCR 弹窗 `LocalResources` Lint；`479f1156e` 修复 AndroidTest `FilesRepository` 导入/`AppScope` 与布局契约断言；`72591eace` 文档/OCR 单测。
- 近期已落地：
  - `b1a7ba2d1` 修复 `Rm4ImagePrepareTransformer` 作用域/导入、异常日志脱敏（`formatExceptionForLog`）与提示词编译错误。
  - `fd15c0df0` 修复视觉断言，新增高分辨率 `inspect_image_region`、多图编号标签与长截图上下文。
  - `7853b4e7d` 离线 OCR 可选资源包（固定 SHA-256、WebView 白名单引擎、设置 UI）、跨服务商视觉隐私开关、生图默认审批、真实媒体 Usage 记账；修复 AndroidTest `PromptPrefixRequestTest` 构造参数。
  - `f5f3027c0` 电力电子 Buck/Boost/Buck-Boost 拓扑与波形组件、三套排版块间距缩放、公告长文折叠、RM3-020 基准脚本及 Python 测试；修复 OCR 字符串换行与统计页 `IMAGE_GENERATION` 分支。
  - 本地补丁：`Rm4LocalOcrEngine` 暴露内部 `buildLocalOcrHtml` 并新增 HTML 安全单测；统一更新 RM4 台账（104 项）、路线图、架构、用户指南。
- 当前真实进度：114 项台账中完成 93、部分 16、外部阻塞 4、待实现 1；外部阻塞为真实 DeepSeek 视觉/生图/OCR 接口与真实 API 验收（无 API Key，严禁伪造通过）；待实现为独立终审/4.0 发布门禁；部分项与缺口详见 `docs/rm4/REVIEW_2026-12-23.md`。
- RM3 欠账：`RM3-075` 站点授权/清理/恢复代码与测试已存在但台账仍记“开发中”；`RM3-020` 新增 `scripts/rm3_context_benchmark.py`（缺 Key 退出 2 不写报告）仍待真实 Key 运行；RM3-114 启动基准/115 API26 workflow 存在；RM3-120 缺用户批准与跨设备复跑。
- 本地环境：JDK17 `/home/user/jdk17`、`/home/user/android-sdk`；4GB 内存避免全量 Gradle，优先静态门禁 + Python 单测 + 轻量 Kotlin 单测，正式构建用 GitHub Actions。提交前运行：`check_diagnostic_redaction.py --check`、`check_module_boundaries.py`、`check_strings_parity.py`、`check_db_schemas.py`、`check_brand_consistency.py`、`check_polymorphic_serial_names.py`，以及 `python3 -m unittest scripts.test_rm011_inventory scripts.test_rm011_expressive_inventory scripts.test_rm3_context_benchmark`。
- CI 查询：`gh run list --repo cs9527h/RikkaM --branch feat/rm4-multimodal-workspace --limit 12 --json databaseId,workflowName,headSha,status,conclusion`；失败用 `gh run view <id> --json jobs` + `gh api repos/cs9527h/RikkaM/actions/jobs/<job>/logs`。推送使用 GitHub OAuth/PAT，勿在回复或日志中泄露。
- 下一步：等待并修复最新提交 CI（重点验证 `Rm4RichRenderer` 新增导入、`Rm4SurfaceAcceptanceTest` 仪器化编译/运行）；通过后同步真实 run ID 到恢复文件与审计记录。之后仍需完成可选能力包机制、公式交叉引用/模板/化学式、剩余动态可视化、OCR 下载/断网 WASM 与生图重启进程级 E2E、真实 release APK 体积实测、真机截图/无障碍和独立他审；不得降低门禁、不得提前发布 4.0。

---

# 以下为历史 RM 3.x 恢复记录

# RM 3.1 恢复入口

> 最后更新：2026-12-21，3.5.2 已发布；分支 `feat/rm-3.1-full`

## 2026-12-21 3.6.1 品牌统一与无损兼容迁移（进行中，待仓库改名与发布）

- 分支 `feat/brand-rikkam`（基于 master `2328b2165`，3.6.0 发布后状态）实施中，尚未合并/发布。
- 已完成代码与脚本：`UpdateParsing`/`UpdateChecker`/`UpdateInstaller` 双名兼容（正式 `RikkaM-<版本>.apk`、过渡 `Rikkahub-M-<版本>.apk`，SHA256SUMS 双条目匹配）；`release.yml` 同时产出双名同字节资产并校验；`publish_update_mirror.sh` 本地/远端双名、远端硬链接同 inode、清单优先正式名并保留历史旧名条目；`verify_update_mirror.py`、`sync_readme_release.py`、CI 脚本默认仓库更新；应用内 9 语言资源/关于页/OAuth 回跳页/UA/保存文件名/预设来源/遥测配置地址统一 RikkaM；5 处工作流 `github.repository` 条件改为 `cs9527h/RikkaM`。
- 新增门禁与测试：`scripts/check_brand_consistency.py` + `scripts/brand_whitelist.py` + `scripts/test_check_brand_consistency.py`（接入 daily-build 与 release），`scripts/test_publish_update_mirror_contract.py`、`scripts/test_chat_ux_contracts.py`；`UpdateParsingTest` 补双名兼容用例。
- 交互改动：展开的悬浮面板标题区支持双击返回会话（收起悬浮球双击返回沿用既有实现）；删除消息保持 `ChatMessage` 内统一的一层确认，页面层不叠加第二层，并加契约测试防回归。
- 版本：`app/build.gradle.kts` 3.6.1 / versionCode 116；`release.yml` VERSION=3.6.1、version-code 守卫下限 115；`updates.json` 3.6.1 用户版说明、`docs/releases/3.6.1.md`、`CHANGELOG_MATE.md`、`docs/perf/baseline.json` 已更新。
- 未完成（不虚假勾选）：GitHub 仓库改名 `cs9527h/Rikkahub-M` → `cs9527h/RikkaM` 当前 PAT 返回 403（无 Administration 写权限）、浏览器未登录；`workflow_dispatch` 发布同样 403。3.6.1 尚未 CI 构建、未发布 APK、镜像未部署；20K/40K/50K 真实 API 缓存对照与真机验证仍未完成。

## 2026-12-21 3.5.2 已发布

- 用户要求 GitHub 文案与应用内旧名称统一为 **RikkaM**：`40585652b` 更新仓库简介、4 个 README 标题、使用指南/贡献/品牌文档、Issue 模板、Actions 显示名与 Release 标题模板；`178f3e5f9` 替换应用内 9 种语言 `strings.xml` 82 处自身品牌名（保留 GitHub 仓库 URL），同步关于页、更新通知/安装提示、更新日志页、更新历史标题、备份默认文件名、浏览器 UA 与 Phone Use 提示，并更新契约测试禁止旧名回归。
- 版本提交 `f1e400282`（versionCode 114 / versionName 3.5.2）推送后重复触发的 push 发布 run `50704924946` 已取消；首次手动发布 run `50704956923` 在发布守卫契约失败：工作流 `manifest version-code` 下限仍为 112（versionCode 已升 114，测试要求 ≥113）。修复提交 `dd3584c21` 后正式发布 run `50706406360` 成功。
- Tag `v3.5.2` 指向 `dd3584c21454e9a41679000bb5fd70bba1f45be0`；GitHub Release 已发布（标题 `RikkaM 3.5.2`，stable，非 draft/pre-release），release run `50706406360` **Build + Upgrade + Publish + 国内镜像校验全部 success**。
- APK：`Rikkahub-M-3.5.2.apk`，**19,134,497 B**；SHA-256 `80ac1e08b3671f1fa0647b52dae4afeee4d8bd0c62e89edac05b7f676d7b3352`；`mapping-3.5.2.zip` 15,287,685 B；versionCode 114 / versionName 3.5.2；包名与签名沿用。
- 国内镜像已验证 3.5.2 清单与 APK 哈希一致；发现镜像脚本回退标题仍是 `Rikkahub-M x`，已把脚本默认值改为 `RikkaM x`（提交 `e2d2f2bb8`）并把线上清单 77 个旧标题前缀同步为 `RikkaM`。
- `Sync README release block` run `50709621339` 成功，README 提交 `d9d9e343b`；推送 CI `50706399949`（CI build）success；`Regression evidence` 仍为历史修复提交欠账，与本次文案改动无关。
- 台账分布保持：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。

## 2026-12-21 3.6.0 已发布

- 收口版：合入历史 PR #847（性能与稳定性）、#848（数据安全与可靠性）、#849（提示词缓存）、#850（长期记忆与冻结盲测集），并修复文档预览长时间停在加载的根因。
- Tag `v3.6.0` 指向 `170c7d9c0`；release run `50749225137`（workflow_dispatch；push 触发的重复 run `50749180609` 已取消）**Build + Upgrade + Publish + 国内镜像校验全部 success**。
- APK：`Rikkahub-M-3.6.0.apk`，**19,145,381 B**；SHA-256 `46354ea17fec1824bf7f05c399336c3ca2c606afa01701f5b8c11094641b2f5a`；`mapping-3.6.0.zip` 15,294,970 B；versionCode 115 / versionName 3.6.0；包名与签名沿用。
- 镜像 APK 实测 SHA-256 与 GitHub `SHA256SUMS.txt` 一致；镜像清单标题为 `RikkaM 3.6.0`。
- 门禁：脚本单测 444 项 + 17 契约检查 + 8 Node 测试通过；RM-072 审计 PASS；多语言一致性 PASS；RM-011 盘点全 0；依赖漏洞 0；死代码基线外 0；工作流权限 OK；版本一致性通过；CI run `50749180569` 全绿。
- 台账分布保持：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。

## 2026-12-21 DOCX 预览超时根因修复与 RM-072 收口

- 用户要求全量收尾。已合并历史 PR #847/#848/#849/#850（#850 冲突手工解决：MemoryLexicon 词表、MemoryQueryProperties 属性、MemoryRecallEngine 融合签名），CI 全绿后推送。
- DOCX 预览仪器化测试长期偶发超时（60s 仍 Loading、导出按钮 disabled）。canary 线程栈证据：**失败轮次没有任何线程在解析，30s 超时也从未触发** —— 推翻「阻塞解析」假设，根因是 `produceState` 的生产者协程不恢复时界面永远停在 Loading。
- 修复提交 `c379ebd0a`：改用 `DisposableEffect` 启动独立 IO scope，`loadWithPreviewTimeout(scope, timeout)` 只等结果、超时立即给可导出 Failure 并取消解析；新增 `ManagedPreviewLoadTest`（快路径 / 阻塞解析不拖住超时 / 取消能传到解析）。app 单测补 `net.sf.kxml:kxml2`，修复 DOCX 在 JVM 上缺 XmlPullParser 实现导致的 2 个失败用例。
- 验证：CI run `50743192201` 七项全绿（含 4 组仪器化）；flake-canary `50743301836` 对 `ManagedFilePreviewDialogTest` 连续 10 次 **10/10 PASSED**（修复前 3/10 失败）。
- 向量召回补属性缺口约束（`6792c2284`），让 PR #850 带来的 `MemoryVectorFusionTest` 向量通道用例通过。
- RM-072：豁免表新增可验证 evidence 列（路径必须真实存在且为测试文件），补齐 39 条人工复核记录，审计 `PASS — 68 个修复型提交均带测试或显式豁免`。
- 已关闭 34 个已完成/过时 Issue；剩余 3 个：#352（本次实现）、#24（真机阻塞）、#695（人工确认）。

## 2026-12-20 3.5.1 已发布

- 用户反馈点击「自动化」中心闪退：`AutomationCenterVM` 创建失败（Koin `InstanceCreationException`）。根因是 `RemoteNodeStore` 依赖接口 `RemoteTokenStore`，但 `repositoryModule` 只注册了具体类 `RemoteCredentialVault`。修复提交 `b543a98f1` 改为 `single<RemoteTokenStore>`，新增 `RepositoryModuleBindingsTest` 守卫接口绑定；CI `50654613431` 七项全绿（首轮守卫仪器化 `ManagedFilePreviewDialogTest` 超时，重跑通过）。
- Tag `v3.5.1` 指向 `91023bd34809de2f404ddb5f77f3be3747bbfb0e`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50657882054` **Build + Upgrade + Publish + 国内镜像校验全部 success**。
- APK：`Rikkahub-M-3.5.1.apk`，**19,134,377 B**；SHA-256 `89c60d7856dcc23f5ed09093a56203ab1d2b4d38421289d8fe6dc361b1c561e9`；`mapping-3.5.1.zip` 15,287,551 B；versionCode 113 / versionName 3.5.1；包名与签名沿用。
- 推送版本提交时重复触发的 push 发布 run `50657843430` 已 force-cancel（发布仅允许 workflow_dispatch），正式发布 run 为 `50657882054`；`Sync README release block` run `50661880883` 成功，README 提交 `7cf82aca5`。
- 版本提交 `91023bd34` 的推送 CI `50657843351` 首轮因模拟器偶发超时（`ManagedFilePreviewDialogTest`）与 Maven Central 429 抖动失败，已重跑失败 job；`Regression evidence` 审计仍为历史修复提交欠账，与本次修复无关（本次修复提交携带单测且不在违规列表中）。
- 台账分布保持：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。

## 2026-12-20 3.5.0 已发布

- Tag `v3.5.0` 指向 `00f35716dfac50d00b3b0b95ed77844d87161803`；GitHub Release 已发布（stable，非 draft/pre-release），Release 页面 `https://github.com/cs9527h/Rikkahub-M/releases/tag/v3.5.0`。
- APK：`Rikkahub-M-3.5.0.apk`，**19,134,001 B**；SHA-256 `4cfc61364ab0a0ab4f0bb04bdb76a20013d40c7ac96dd6c2404b29f124f509ca`；versionCode 112 / versionName 3.5.0；包名与签名沿用。
- 发布 run `50645080507`：Build signed APKs、0.2.4 覆盖升级、GitHub Release 发布均 success；**镜像上传步骤在 runner 上 5 分钟超时（exit 124）**。已在本机手动完成镜像 APK/notes/manifest 部署与统计登记，`verify_update_mirror.py` 校验通过（19,134,001 B / 4cfc6136…）；**不要重跑该 run 的 publish**。由于 run conclusion=failure，`Sync README release block` 自动运行被跳过，已手动 dispatch `50653053582` 成功，README 提交 `4c502839d`。
- CI：代码提交 `c45119679` 的 `50643153122` 七项全绿；发布提交 `00f35716d` 的 `50645067671` CI build success；重复的 push 发布运行 `50645067606` 已取消（不发布）。
- 本版内容：应用显示名改为 **RikkaM**（9 语言 `app_name`）；上游 rb30 同步（`12d343db0` 安全模式报错提示、`7a8a55164` 文件页多选导入/新建文件夹/9 语言文案）；合并修复重复 `createDirectory`、字符串转义、SAF 流关闭与 `RmSpace` 间距门禁。
- 台账分布：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。未闭合：RM3-020 真实 API 基准、RM3-001 截图覆盖、RM3-075 标签级隔离/localStorage、RM3-079 跨应用真机、RM3-114/115 真机证据、RM3-120 最终验收。


## 2026-12-20 3.4.0 已发布

- Tag `v3.4.0` 指向 `afb711f1a7296cb122f68b8758cae1e73e5b6eb3`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50630176929` **Build + Upgrade + Publish + 镜像校验全部 success**。
- APK：`Rikkahub-M-3.4.0.apk`，**19,118,605 B**；SHA-256 `263a6b4a1b39594a4993b5534c1ebc261de4c6b2eb981f2eb58cf8d80b0d3902`；versionCode 111 / versionName 3.4.0；包名与签名沿用。
- 发布门禁：全量单测、4 组模拟器仪器化、Android Lint、APK 版本/ABI/签名/标记守卫、0.2.4 覆盖升级截图、GitHub Release 与国内镜像校验全部通过。
- 发布源码提交：`0b8d57134`（终端差异配色改用主题 token）与 `afb711f1a`（3.4.0 发布说明与台账 004/046 升级）；CI `50630156477` 七项全绿。
- 发布后 README 同步：`63c79c049`（Sync README release block success）。
- 本版内容：多模型并行回答与写回会话（RM3-004）；全部范围搜索并定位收藏/文件/记忆/项目任务（RM3-010）；浏览器站点授权与清理前 Cookie 快照恢复（RM3-075）；终端 Git 状态/逐行差异/逐文件暂存（RM3-046）；视觉验收与大字号截图（RM3-001）；上游 PRoot 5.1.107.105 与 `/tmp` 粘滞位修复；release 资源缩减。
- 台账分布：**1 未开发 / 6 开发中 / 99 代码完成 / 14 自动化验证通过**。未闭合：RM3-020 真实 API 基准、RM3-001 截图覆盖、RM3-075 标签级隔离/localStorage、RM3-079 跨应用真机、RM3-114/115 真机证据、RM3-120 最终验收。

## 3.1.0 发布状态（2026-12-15）

- Tag `v3.1.0` 指向 `21d235cc7b1290aef60fb5cf920bac679f0cba37`；GitHub Release 已发布（stable，非 draft/pre-release）。
- APK：`Rikkahub-M-3.1.0.apk`，19,990,433 B；SHA-256 `87f48ee1d1c5dd4f6ae2811ab60cf8e8918206eb16c2bfca151a6f2164bc3390`；包名 `com.rikkahub.mate`，versionCode 108 / versionName 3.1.0，证书与 3.0.x 一致。
- Release run `49565067769`：build 成功（全量单测、四组仪器化、Lint、APK 守卫与上传），upgrade 成功（0.2.4 覆盖升级截图），publish 步骤成功创建 Release。
- 国内镜像已独立验证：manifest 含 3.1.0，尺寸/哈希与 GitHub APK 完全一致（`verify_update_mirror.py` PASS）。
- **注意**：该 run 最终 conclusion 为 `cancelled`——镜像上传完成后发布 job 卡在最后一步 curl 校验超过 25 分钟，人工取消；取消后镜像清单已更新，独立校验通过。Release 与镜像均有效，**不要重跑该 run 的 publish**（已有 Release 的 SHA 比对会拒绝非同一构建产物）。
- README 已由 `sync-readme.yml` 同步到 v3.1.0（`84e1a07`）。

## 2026-12-20 3.3.0 已发布

- Tag `v3.3.0` 指向 `410c887c9d50cc4fb00d2a7ebc11cce152178d8a`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50511842189` **build + upgrade + publish 全部 success**。
- APK：`Rikkahub-M-3.3.0.apk`，**19,030,301 B**（3.2.0 为 19,015,777 B；新增功能与 9 语言文案使体积增加约 14.5 KB）；SHA-256 `3ac437735655fff2b96f357e88a01cf49dab387a2739cce9b66c9fecaf2a3f14`；versionCode 110 / versionName 3.3.0；包名与签名沿用。
- 发布门禁：单元测试、仪器化、Android Lint、APK 版本/ABI/签名/标记守卫、0.2.4 覆盖升级截图与 GitHub Release 发布全部通过。
- 发布后 README 自动同步：`83e882ba`。
- 后续本地改动（未发布，准备下一版）：`PhoneUseTool` 悬浮窗让出期间响应取消并补测试；`scripts/rm3_delivery_matrix.py` 生成 120 项证据矩阵 `docs/RM3_DELIVERY_MATRIX.md` / `docs/rm3-delivery-matrix.json`。

- 3.3.0 源码提交：`aad29ad7`（终端 Git 工作流、`RemoteGitWorkflow` 与测试、升级矩阵台账）、`48723d34`（版本 110/3.3.0、release.yml VERSION、updates.json 压缩与 3.3.0 说明、baseline、`docs/releases/3.3.0.md`、Cookie 清理路径修复）。
- 本版内容：RM3-010 历史页快捷命令面板（Ctrl/⌘+K、过滤、键盘/读屏、9 语言）；RM3-046 `RemoteGitWorkflow` 与终端 Git 菜单（授权目录、状态/差异/恢复、提交转义、推送确认）；RM3-075 按站点根/路径清 Cookie + `WebStorage.deleteOrigin`；RM3-118 升级矩阵/回滚/备份证据归入代码完成。
- 本地验证：全量 Python 契约 `434 tests OK`；`check_version_consistency.py` PASS；`check_strings_parity.py` PASS；`rm011_expressive_inventory.py` literal_spacing/shape 为 0。
- CI 编译证据：`50510906467` 编译/单测阶段通过，QuickCommand/RemoteGit 编译成功；唯一单测失败 `BrowserUrlPolicyTest` 已修复（目录路径 Cookie 头包含完整子路径）。
- 发布方式：本 docs 提交后 dispatch `.github/workflows/release.yml`；publish 需 build + upgrade success 且 event=workflow_dispatch、ref=master；发布后记录 run id、APK 字节数/SHA 与镜像校验结果。
- 已知剩余：RM3-010 跨范围搜索、RM3-046 结构化 Git 面板、RM3-075 标签级隔离/项目授权、RM3-004 并行 UI/服务接入、RM3-020/001/079/114/115/120 仍待推进。

## 2026-12-19 3.2.0 发布中

- 3.2.0 已发布：Tag `v3.2.0` 指向 `30ac1350b77a0a0a9a6a31d908ede9104835dc18`；GitHub Release 已发布（stable，非 draft/pre-release），release run `50495620790` **build + upgrade + publish + 镜像校验全部 success**。
- APK：`Rikkahub-M-3.2.0.apk`，**19,015,777 B**（较 3.1.0 的 19,990,433 B 减少 974,656 B，约 0.93 MB）；versionCode 109 / versionName 3.2.0；包名与签名沿用；SHA-256 见 Release 的 `SHA256SUMS.txt`。
- 发布门禁：单元测试、4 组模拟器仪器化、Android Lint、APK 版本/ABI/签名/标记守卫、0.2.4 覆盖升级截图与国内镜像校验全部通过。旧 push 构建 `50495323444` 已不再需要，不应重跑发布。
- 本轮代码提交：
  - `769bc9fd`：`ExecutionLifecycleManager`、`TaskBudgetTracker`、`AgentGoalEngine` 经 `ChatExecutionCoordinator`/`ChatTurnGuard` 接入 `ChatService.runTurn`；`AgentLoop` 新增 `AgentHooks.shouldStop` 与 `AgentFinishReason.BudgetExceeded`（RM3-048/051/059）。
  - `1226d377`：上游 rb28 增量复核 14 条（移植 8 / 等价 1 / 不适用 4 / 延后 1），`TimeUtil` 日期本地化修复落地（3fd69c84 其余 IM 首页仍延后）。
  - `b3e2b26e`：`McpManager.callTool` 接入 `RemoteMcpExecutionAdapter`（连接状态、120s 超时、输出上限）；修复 `PresetSnapshotStore` 可空目录与 `ChatMessageBranch` 重复导入。
  - `0ae98cbb`：3.2.0 版本号/发布说明/性能基线/updates.json 准备；`FavoritePage` 裸间距与悬浮窗字面间距清理；RM3-045 台账。
- 本机未跑 app Gradle；CI `50494416233` 的 Build/test/lint、pr-only 与 guards 已成功；`50495620790` 的完整发布门禁全部 success。
- 3.2.0 内容：预设版本历史与回滚（RM3-068）、聊天执行预算与超时保护（RM3-048/051/059）、远程 MCP 执行适配（RM3-045）、8 项上游修复（悬浮窗替换 FloatingX、Android 10 修复、RTL 拖动、导出字体、HTTP/1.1、Custom JS 编辑、读屏标签、日期本地化）、安装包精简（重复 Mermaid 与图标压缩）。
- 发布路径：`.github/workflows/release.yml` workflow_dispatch（run `50495620790`，目标 SHA `30ac135`）；publish 门禁通过并已同步国内镜像。
- 已知未完成：3.1 台账未闭合项（RM3-020 真实 API 基准、001 UI 截图、004 并行回答 UI/服务接入、010 快捷命令、046 远程 Git、075 标签 Cookie 隔离/项目授权、079 跨应用流程、114 真机性能、115 真机矩阵、118 迁移验收、120 最终交付）继续后续版本推进；本版不宣称 120 项全部完成。

## 当前提交与 CI

## 当前提交与 CI

- master：`84e1a07`（README 3.1.0 同步）；`feat/rm-3.1-full` 发布源码 `21d235c`。
- 代码 CI `49556041546`：7 个 job 全绿（Commit is still the tip、Scope changed paths、Build/test/lint、Instrumented tests、misc、guards、pr-only gates）。
- 发布 run `49565067769`：build + upgrade + publish 成功；mirror 最后校验被人工取消，镜像已独立验证。
- 本轮代码提交：
  - `792f0ce` 浏览器停止事件摘要 + `BrowserRunReporterTest`。
  - `1e67129` 长文编辑区版本历史、行级差异与回滚（RM3-007）。
  - `9d97972` 项目成果按需分享（RM3-056）。
  - `169f2c3` 项目成果只读工具按工作区隔离（RM3-056）。
  - `e21553b` 成果工具测试存储按 workspaceId 分桶。
- 台账：`docs/RM3_DELIVERY_LEDGER.md` 更新为 **10 未开发 / 48 开发中 / 54 代码完成 / 8 自动化验证通过**。

- **RM3-015（代码完成）**：`Conversation.undoCompression` 只移除检查点并保留原历史/分支/文件引用；消息区检查点按钮与确认弹窗文案改为「撤销压缩」，删除路径委托撤销；`ConversationCheckpointTest` 新增分支/原节点恢复用例；`ChatMessageDeletionTest` 改用新入口。提交 `64962dd`、`5a95712`；CI `49690630934` 七项全绿。缺 UI 仪器化。
- **发布脚本**：`scripts/publish_update_mirror.sh` 所有 ssh/scp 加 timeout。

## 本轮已落地
## 2026-12-16 本轮续改（013/014/050）

- **RM3-014（代码完成）**：`SummaryRebuild.kt` 来源追溯/估算/拒绝陈旧或来源变更；检查点展开显示来源、编辑对话框实时预览上下文 token 估算；`ChatService.editSummary` 原子校验并只替换摘要正文。提交 `9d8d6b1`、`f1ab6c9`、`a09bb09`。
- **RM3-013（代码完成）**：`CompressionPolicy` 与压缩任务共用范围规则；压缩弹窗显示范围与 token 估算、可选摘要模型（`createContext(modelIdOverride)`）；任务槽取消沿用原有停止生成。提交 `f7ee823`、`2847190`。
- **RM3-050（代码完成）**：`OptionalExtensionManager` 本地发现/安装/卸载/持久化、版本/ABI/运行时审批/容量校验；扩展页新增可选扩展对话框；运行时扩展需显式审批且未执行载荷。提交 `6d9f985`、`131955d`。
- CI `49726739568`（`131955d`）：四个仪器化 job 全绿，Build,test,lint 单测已通过、lint 收尾中；`SummaryRebuildTest` 7 例、`CompressionPolicyTest` 5 例、`OptionalExtensionPolicyTest` 8 例。

## 2026-12-16 本轮改动

- **RM3-008（代码完成）**：新增 `data/document/SelectionRewrite.kt` 核心引擎（显式选区授权、只替换授权范围、模型输出围栏清理、仅选区撤销）与 9 例测试；`SelectionRewriteHandler` 只把授权选区和指令发给模型；`WorkspaceFileEditorPage` 顶栏新增「改写」「撤销改写」，替换受限选区后由引擎校验，保存仍走原工作区写入。提交 `3bf0879`、`9cff7f7`；CI `49683481497` 通过（guards 首次 `ManagedFilePreviewDialogTest` 模拟器超时，重跑通过）。缺聊天消息区/输入框选区入口、真实模型改写与 UI 仪器化。
- **发布脚本**：`scripts/publish_update_mirror.sh` 所有 ssh/scp 加 `timeout` 硬超时，避免再次出现 3.1.0 发布时镜像步骤在 runner 挂 25 分钟。
- 台账分布：**7 未开发 / 39 开发中 / 66 代码完成 / 8 自动化验证通过**。


- **浏览器接管/轨迹收尾（RM3-076/077 维持自动化验证通过）**
  - `BrowserRunReporter` 的 STOP 事件现在同时写可展示摘要「停止 · 已执行 N 步」与 CANCELLED 错误，修复 `BrowserTraceStoreInstrumentedTest#runLifecycleIsReportedIntoAutomationRunHistory` 的 `summary == null`。
  - 新增 `BrowserRunReporterTest` 3 例：同毫秒顺序、失败分类、taskId 路径清洗。
  - CI `49544422549` 七项全绿；此前 misc 的浏览器仪器化失败已消失。
- **RM3-007（代码完成）**
  - `WorkspaceFileEditorPage` 接入 `ProjectArtifactRepository`：首次保存登记成果，后续保存自动追加版本。
  - 新增 `TextDiff`：公共前后缀裁剪 + LCS 行级差异，超大输入退化为整段对比并标记 `truncated`。
  - 「历史」对话框：版本列表、当前编辑与快照差异、回滚；回滚复用 `restoreVersion`，先保留未登记编辑，再写回并回读校验。
  - 测试：`TextDiffTest` 6 例、`ProjectArtifactRepositoryTest` 4 例（含保存续版本）。UI 尚无仪器化。
- **RM3-056（代码完成）**
  - 项目成果页「分享」：只把用户点选的单个最新快照写入缓存，FileProvider 分享；文件名清洗、扩展名白名单（非文本降级 `.txt`）、10MB 上限、缓存最多 3 份。
  - 新增 `workspace_list_artifacts` / `workspace_read_artifact` 只读工具，作用域固定 workspaceId；不提供写/删/外发。
  - 测试：`ProjectArtifactSharePolicyTest` 5 例、`ProjectArtifactToolsTest` 3 例（含跨项目拒绝、指定历史版本）。
- **RM3-107/108（升自动化验证通过）**
  - CI `49556041546` 实际执行并通过 `AgentFailoverTest` 5 例、`UsageCostTest` 13 例、`UsageRecorderTest` 4 例。


- **本轮增量（2026-12-16，均含离线测试与 CI 验证）**
  - RM3-019（代码完成）：请求诊断新增 `firstDivergence`、服务端实测 prompt/completion token、分项预算；`PromptPrefixAudit.lastReport` 与 `UsageRecorder` 接线，诊断页展示，不存正文（`a99067f`）。
  - RM3-017（代码完成）：`ContextBudget.kt` 分项统计图片/附件/工具结果/工具调用/工具定义/记忆，超上下文窗口或输入预算输出固定 WARN 码；`ContextBudgetTest` 3 例（`200ba9f`/`404e14e`/`84cacd1`/`f3cf73c`）。
  - RM3-069（代码完成）：`SkillDiscoveryPolicy` 按最近真实用户消息筛选技能并套 1200 token 清单预算；`SkillDiscoveryPolicyTest` 4 例（`603e66a`）。
  - RM3-022（代码完成）：`MemoryKind` 五类分类 + 标签规范化/上限，记忆编辑页与详情展示，9 语言（`9cafd27`）。
  - RM3-064（代码完成）：MCP 重名工具按服务实例短 ID 隔离，完整与按需模式共用命名（`5f48330`）。
  - RM3-003（代码完成）：收藏书签标签字段向后兼容、标签编辑/搜索与备份字段兼容，`FavoriteTagsTest` 4 例（`608e039`/`d473ef2`）。
  - RM3-086（代码完成）：自动化历史增加延期与通知授权说明，`AutomationRunHistoryTest` 新增往返用例（`6ae71bb`）。
  - 失败修复记录：补齐 `ChatRequestFactory` 预算导入与 `turn.recall` 作用域、`ContextBudget` 工具部件分支、`FavoritePage` 状态委托导入；修正 4 个新增测试断言（`f84453e`/`f3cf73c`）。
  - CI 修复：`ada1cba` 修复 RM3-040 协程调用后，`bae6fb0` 修正 `WorkspaceFileCountTest` 上限期望；CI `49780508999` 7 个 job 全绿（Build 单测 2593 项通过、Assemble/Lint/APK 守卫 + 4 组仪器化全部成功）。RM3-040 升代码完成；RM3-062 复核预制迁移与 `UNSUPPORTED_RUNTIME` 后升代码完成。
  - RM3-052（代码完成）：新增 `data/ai/agents/AgentPlan.kt`（DAG 计划器、revision 事件/diff、ready/blocked、失败和用户变更触发、`AgentPlanStore` 256KB 原子持久化与损坏清理）和 `AgentPlanTools.kt`（`agent_plan_read`/`agent_plan_update`，已注入 `ChatToolFactory`）；`AgentPlanTest` 4 例离线 kotlinc+JUnit 通过。首轮 CI `49784801758` 编译失败：工具 execute lambda 必须是 `(JsonElement)->...`，已改为解包 `jsonObject`。
  - RM3-054/055/057（代码完成）：新增 `AgentOrchestration.kt`：全局/角色并发门禁、资源锁排序防死锁、角色显式工具白名单与模型回退、主子委派结构化契约/超时/输出上限/结果一次性回收；`AgentOrchestrationTest` 5 例离线通过。
  - CI `49786022270`（`385dc76`）7 个 job 全绿，2593+9 单测通过（含计划器 4、编排 5）、汇编/Lint/APK 与 4 组仪器化全部成功。
  - CI `49789535385`（`ad0cb3a`）编译通过、2610 单测中 2 个旧 `SkillsToolsTest` 失败：原因是新安全警示前缀改变了 `use_skill` 正文精确断言，已同步更新测试期望。
  - RM3-070（代码完成）：`SkillSafetyPolicy` 用户技能不可信标记 + URL/命令/凭据模式扫描 + 风险警示包裹，`use_skill` 风险/用户技能需审批；系统提示声明技能为低信任数据。`SkillSafetyPolicyTest` 4 例。
  - RM3-065（代码完成）：`McpConfigTransfer` 脱敏导出/安全导入解析/无密钥连接诊断，MCP 页新增复制脱敏配置与复制连接诊断菜单；`McpConfigTransferTest` 4 例。
  - RM3-023（代码完成）：`MemoryFile` 新增可选 confidence/source 并随编辑保留；记忆详情显示置信度/来源/确认时间/来源跳转，编辑页可改并拦截非法置信度；`MemoryClassificationTest` 4 例离线通过。

## 未完成项（事实）

- 120 项当前 **3 未开发 / 26 开发中 / 83 代码完成 / 8 自动化验证通过**，发布门禁未完成。
- RM3-087 仍为代码完成：缺真实模型 >15 分钟长轮次的 ChatService 取消验证；`AutomationCancellation` 已有 15s 有界等待。
- RM3-089 仍缺公网 HTTPS 节点 + 真机部署验收；本机只有回环 HTTP 节点测试。
- RM3-007 的差异/回滚 UI、RM3-056 的跨应用分享面板均未做仪器化。
- RM3-004、093/100、120 等仍未闭合；052/054/055/057 已代码完成，CI `49786022270` 已确认编译与单测通过（缺 UI/模型执行器接入）。

## 下一步队列

1. **RM3-087**：用可控慢 provider 或本地流式假服务验证真实 ChatService 取消，重点看 `stopGeneration` 15s 边界与不自动重放。
2. **RM3-050**：可选扩展发现/安装/卸载、版本/ABI 校验与容量提示；未安装运行时核心功能保持可用。
3. **RM3-052/054/055/057**：规划依赖与重规划、并行 Agent 上限/共享锁、主子委派结构化契约、每 Agent 最小权限。
4. **RM3-004/008/014**：多模型并行回答、选区局部改写、摘要来源展示与重建。
5. **RM3-093/100**：看板/控件联动、媒体成果归档与版本。
6. **RM3-120**：120 项证据矩阵、无回退、签名候选 APK、中文说明与用户书面批准。

## 发布后待办

1. 给 `release.yml` 的镜像步骤加硬超时/分段日志，避免 scp 或 curl 在 runner 上静默挂 25 分钟；下次发布前用 dry-run 验证。
2. 发布 3.1.0 后继续按下方队列推进 120 项；发布不改变台账状态。

## 恢复命令

```bash
cd /home/user/Doubao/chats/38460207387957250/repo
git log -1 --oneline
python3 scripts/ci/check_strings_parity.py
python3 -m unittest scripts.test_workflow_contracts
python3 scripts/test_browser_transfer_and_takeover_contracts.py
python3 scripts/test_remote_node_protocol.py
```

CI 触发：`POST /repos/cs9527h/Rikkahub-M/actions/workflows/daily-build.yml/dispatches {"ref":"feat/rm-3.1-full"}`；查询 `/actions/runs?branch=feat/rm-3.1-full`。

## 约束

- 不在本机跑 app 全量 Gradle；用离线 kotlinc + 真实依赖 + JUnit 快速回归，最终编译/lint/仪器化交给 CI。
- 不关闭/削弱 CI 门禁；不擅自发布；发布需用户书面批准。
- 保留 Android 8.0、双 ABI、包名、签名、包体积、迁移约束。
- 一个提交一次推送，等 CI 结果再继续；不覆盖已发布 Tag/APK；不手写 Room schema。

  - CI `49791346870`（`b0b0b03`）Build（单测 2612、汇编、Lint、APK）成功；`Instrumented tests (guards)` 因一个 ComposeTimeoutException 30s 失败（非本轮代码，后续重跑观察），其余仪器化 job 成功。
  - RM3-060（代码完成，提交 `8d3f4ae`）：`ProjectArtifactRepository.verify` + 只读 `workspace_verify_artifact` 工具校验快照完整性和来源文件哈希，返回 VERIFIED/NO_SNAPSHOT/SNAPSHOT_CORRUPT/SOURCE_MISSING/SOURCE_CHANGED；`ProjectArtifactToolsTest` 新增 2 例。CI `49795531565` 因测试残留 `repositoryRuntimeSetBoard` 引用编译失败，已删除残留并推送修复。
  - RM3-027（代码完成）：`MemoryRetentionPolicy` 可配置保护重要度/置信度/固定路径/带来源事实；`MemoryRepository.purgeDeletedFiles` 批量清理跳过受保护项并返回清理数；纯策略测试 2 例离线通过，补充仓库保护测试。CI `49796834166` 全部 7 个 job 通过（全量单测/汇编/Lint/APK/4 组仪器化），RM3-027/060 证据已闭合。

- 末尾恢复状态：最新代码提交 `8b7f1c0`；CI `49796834166` Unit tests 已通过；下一轮继续从 32 项开发中与 3 项未开发（004/020/120）领取任务。

## 2026-12-17 本轮继续

- RM3-041（代码完成）：新增 `data/ai/execution/ExecutionContract.kt`（后端枚举、能力声明、错误码、执行结果、适配器接口、统一网关含适配器去重/缺失与参数错误/超时取消回调/异常归类/输出上限截断）；`ExecutionContractTest` 4 例离线 kotlinc+JUnit 通过。尚未把 AgentLoop/ChatToolFactory 逐工具改为经网关路由，作为后续接入项记录。
- RM3-029（代码完成）：`MemoryUsageScreen` 详情里匹配项与注入条目可直达记忆编辑页，增加共享库影响范围提示；`MemoryCenterPage` 传入 `openMemory` 回调；配合记忆页编辑/删除/恢复能力形成统一纠正入口。共享库无可按助手单独撤销共享的模型，通过删除/移出共享库实现并在 UI 明示。
- 台账分布更新为 3 未开发 / 30 开发中 / 79 代码完成 / 8 自动化验证通过（120 总计）。
- 末尾恢复状态：最新提交见 `git log -1`；本地禁止 app Gradle 约束继续遵守；待推送并查 CI。

## 2026-12-17 第二批

- 新增执行域契约扩展：
  - `RemoteMcpExecutionAdapter` / `RemoteExecutionPolicy`（连接状态、审批、策略超时、费用/权限元数据）；`ExecutionContractTest` 5 例离线通过。
  - `ExecutionLifecycleManager`（并发/空间/超时/取消/断线重连/终态清理/输出截断）；`ExecutionLifecycleTest` 2 例离线通过。
  - `ExecutionPresentation`（摘要、截断、凭据脱敏、错误分类）；`ExecutionPresentationTest` 3 例离线通过。
  - `TaskBudgetTracker`（Token/费用/时间/工具/步骤/并发预算停止）；`TaskBudgetTest` 2 例离线通过。
- 复核既有实现并将 RM3-006（会话队列/草稿/失败续写，19 例队列测试+附件/草稿测试）与 RM3-058（sideEffects startedAt 落盘、未完成不自动重跑、只读可重跑、FailedStepResume）升为代码完成。
- 台账分布：3 未开发 / 28 开发中 / 81 代码完成 / 8 自动化验证通过。

## 2026-12-17 第三批

- RM3-053 代码完成：`ExecutionPresentation` 接入 `ToolUI.DefaultToolPreview`，详情显示执行状态/耗时/脱敏输入输出摘要/错误分类，原始入参与输出展示前均经 `ExecutionPresentation.redactSensitive` 脱敏；`RedactedCodeBlock` 保持 JSON 美化与回退。台账分布 3/27/82/8。

## 2026-12-17 第四批

- RM3-051 推进：新增 `AgentGoal` / `AgentGoalEngine`（步骤/失败预算、完成、依赖阻塞、终态不可复活），`AgentGoalTest` 2 例离线通过；未接主循环。
- RM3-068 推进：新增 `PresetUpdatePlanner`（更新前只读差异、缺依赖/不可用/用户修改跳过、删除不自动恢复），`PresetUpdateDiffTest` 1 例离线通过；版本回滚与 UI 未接。
- RM3-102 复核升代码完成：仅 ChatGPT/Grok 官方账号 OAuth，实验性免责声明与账号转出清凭据已有测试。
- 台账分布 3/26/83/8。

## 2026-12-17 第四批

- `AgentGoal`/`AgentGoalEngine`：步骤/失败预算、计划完成、依赖阻塞、终态不可复活；`AgentGoalTest` 2 例离线通过（RM3-051 仍待接入执行循环强制停止）。
- `PresetUpdatePlanner.diff`：预设更新前差异动作与原因（依赖缺失、不可用、用户修改、删除、版本差异），不改设置；`PresetUpdateDiffTest` 1 例离线通过（RM3-068 回退仍仅删除恢复）。
- RM3-102 代码完成复核：ChatGPT/Grok 账号 OAuth + 用量 + 免责声明 + 转换清凭据，测试已存在；台账 3/26/83/8。

## 2026-12-17 第五批

- 提交 `520c81f` 修复 `PresetUpdateDiff` 重复 `isNative` 扩展冲突，并加入 `ConversationInbox` 10,000 条队列压力用例；CI `49999106353` 编译通过进入 Unit tests。
- RM3-047 升代码完成：`ProjectArtifactTools` 的 list/read 输出 `sourceTaskId`，`workspace_list_artifacts` 支持按来源任务筛选；`ProjectArtifactToolsTest` 增补字段与筛选断言；成果仓库版本/校验/回滚、页面分享导出与来源任务标题已有入口。台账分布 3 未开发 / 25 开发中 / 84 代码完成 / 8 自动化验证通过。
- RM3-113 证据补充：万条队列顺序/取消/出队压力用例已提交；多 Agent、多任务、附件并发压力仍未完成，保持开发中。
- 末尾恢复状态：工作区含 047 与台账修改待提交；先确认 CI `49999106353` 结果再推送下一提交。

## 2026-12-17 第六批

- 新增 `scripts/ci/check_module_boundaries.py` + `scripts/test_check_module_boundaries.py`（5 例通过），已接入 `daily-build.yml`；RM3-111 升代码完成。当前模块实际依赖检查通过（app→ai/common，ai/search/speech/mediagen→common，无核心模块依赖 terminal/mediagen/app）。
- 台账分布 3 未开发 / 24 开发中 / 85 代码完成 / 8 自动化验证通过。
- 下一提交待包含 111 与 CI 接线；注意先确认当前 CI `49999643853`（7791438）结果再推送。

- 复核 RM3-011 升自动化验证通过：`FinalHttpRequestSerializationTest`+`ProviderStreamDecodeTest` 已覆盖四协议真实请求体/流式解码；引用已全绿 CI `49796834166`。台账分布 3 未开发 / 23 开发中 / 85 代码完成 / 9 自动化验证通过。

- RM3-112 升代码完成：`OptionalExtensionManager.storageUsage()` 独立统计 installed/catalog/state 字节，扩展页显示占用，9 语言新增 `optional_extensions_storage` 且 parity PASS；`OptionalExtensionPolicyTest` 9 例离线通过。台账分布 3 未开发 / 22 开发中 / 86 代码完成 / 9 自动化验证通过。

- 复核 RM3-116 升自动化验证通过：`LargeFontAccessibilityTest`（200% 字号、48dp、语义标签）+ `ChatAdaptiveFoldStateTest`/`TranslatorViewportTest` 已由 CI `49796834166` 的 pr-only gates 仪器化批次执行通过；注明未做真人 TalkBack 朗读。台账分布 3 未开发 / 21 开发中 / 86 代码完成 / 10 自动化验证通过。

## 2026-12-17 第七批（CI 修复）

- 提交 `3ded148` CI `50000258916` 编译失败：`SettingPresetsPage` 调用了不存在的 `PresetCatalogLoader.loadCatalog`，已改为 `PresetInstaller.loadCatalog(context)`，提交 `4314746` 并推送；新 CI `50001467439` 启动。
- 当前远端 tip `4314746`，包含：047 成果任务关联、111 模块边界门禁、113 压力测试补充、112 可选组件存储统计、011/116 证据复核与台账更新。
- 下一步：等待 CI `50001467439`，重点确认 SettingPresetsPage、OptionalExtension UI/测试、AutomationRunHistory 压力测试、模块边界脚本。

## 2026-12-17 第八批（CI 稳定性修复）

- CI `50001537383`（`90d5986`）编译通过但 `oauth:testDebugUnitTest` 的 `OAuthLoopbackCallbackServerTest.callback is delivered only to matching state` 失败：测试 `awaitCallback(10s)` 早于 `execute()` 的 15s 连接重试窗口，超时后先关闭服务器导致后半段 ConnectException。已将回调等待超时提升到 30s（`CALLBACK_TIMEOUT`），提交 `c5edc1c` 并推送；CI `50002568787` 编译已通过，正在跑 Unit tests。

- CI `50002568787`（`c5edc1c`）全量 success（Build,test&lint、4 组 Instrumented tests、pr-only gates、静态门禁全部通过）；OAuth 回环测试稳定性修复经 CI 验证。
- 依据全绿 CI，RM3-111（模块边界静态门禁）与 RM3-112（可选组件独立存储统计 + APK 体积 release 证据）升自动化验证通过。台账最终分布：3 未开发 / 21 开发中 / 84 代码完成 / 12 自动化验证通过（合计 120）。
- 最新代码提交 `c5edc1c`；下一轮从 21 项开发中（004/010/016/026/031/033/045/046/048/051/059/068/075/079/093/100/113/114/115/117/118/120 中除未开发3项）继续领取可并行任务。

- RM3-113 证据补充：`AutomationRunHistoryTest` 200 任务×25 历史独立性裁剪压力、`AttachmentCleanupTest` 5,000 附件混合引用/未知/候选压力；加上已绿 CI 中的 10,000 队列压力，仅剩多 Agent 并发压力。

- RM3-113 再补：`AgentOrchestrationTest` 200 并发委托、并发上限 ≤8、全部完成压力用例；离线 kotlinc+JUnit 6 例全通过。与 10k 队列/200 任务/5k 附件组成完整压力矩阵，待新 CI 全绿后升自动化验证通过。

- CI `50005178265`（`be5f0f2`）全绿（Build,test&lint、4 组 Instrumented tests、静态门禁）；含 10k 队列、200 任务、5k 附件、200 并发多 Agent 压力用例。RM3-113 升自动化验证通过。
- 台账最终分布：3 未开发 / 20 开发中 / 84 代码完成 / 13 自动化验证通过（合计 120）。最新代码提交 `be5f0f2`；下一轮继续 20 项开发中与 3 项未开发（004/020/120 中 004 可继续并行多模型）。

- RM3-117 推进：`SkillSafetyPolicy.warningHeader` 对技能名做 `& < > "` 完整 XML 转义，防止恶意技能名闭合安全警告标签注入系统指令；`SkillSafetyPolicyTest` 新增逃逸断言；已有路径/凭据/浏览器/供应链审计证据汇总。

- RM3-004 从末开发升开发中：新增 `ParallelResponseCoordinator`（独立 Job 流式前景/取消/用量/失败状态、有界截断、对比行）与 4 例离线通过测试；仍缺 ChatService/UI 接入。
- RM3-117 证据：`SkillSafetyPolicy.warningHeader` 完整转义恶意技能名防标签逃逸，离线 kotlinc+JUnit 5 例通过；待最新 CI 确认。台账分布 2 未开发 / 21 开发中 / 84 代码完成 / 13 自动化验证通过。

- CI `50019059158`（`dbd1fe1`）全绿（Build/test/lint、4 组 Instrumented tests、静态门禁）；`SkillSafetyPolicy` 逃逸修复与 `ParallelResponseCoordinator` 4 例均通过。RM3-117 升自动化验证通过（引用依赖审计 run `49560856336`）。
- 台账最终分布：2 未开发（020/120）/ 20 开发中 / 84 代码完成 / 14 自动化验证通过（合计 120）。最新代码提交 `dbd1fe1`；下一轮继续 20 项开发中与 020/120。

- 2026-12-17 续跑：RM3-016 上下文固定消息引擎落地。`ai/.../ui/Message.kt` 的 `limitContext(limit, pinnedMessageIds)` 支持在滞回滑窗外按原顺序保留固定消息、追加新历史时保持稳定前缀、固定工具结果时自动补齐 tool call 与发起用户消息、检查点后仅保留活动区固定项。`MessageContextLimitTest` 新增 5 例，离线 kotlinc+JUnit 19/19 通过。尚未接设置持久化/消息菜单入口，台账保持开发中。
- 2026-12-19：RM3-016 接入生产链路：`Settings.pinnedMessageIds`（DataStore/备份序列化）、`ChatRequestFactory.buildBaseMessages` 传入固定集合、`ChatVM.toggleMessagePinned`、ChatPage→ChatList→ChatMessage→操作面板固定/取消固定入口（HugeIcons.Pin/PinOff）；9 语言新增 `chat_message_pin_context` / `chat_message_unpin_context` 且 strings parity PASS；新增 `PinnedContextIntegrationTest` 2 例待 CI。
- 2026-12-19：RM3-033 配置继承顺序与影响预览：新增 `WorkspaceConfigInheritance.kt` 纯模型（提示词/工作区 AGENTS/记忆作用域/工具审批四层，含 SSH/未就绪/未绑定助手分支）并接入 `WorkspaceOverviewPage`；`WorkspaceConfigInheritanceTest` 3 例离线 kotlinc+JUnit 通过。
- 2026-12-19：修复 RM3-016 持久化遗漏：`Settings.pinnedMessageIds` 正式接入 DataStore `PINNED_MESSAGE_IDS`（`PreferencesStore` + `SettingsFields` + `SettingsFieldsTest` SAMPLE/STORED_KEYS），并修复 CI 50427400465 的唯一失败 `SettingsFieldsTest.every settings property has exactly one field`；CI 该次已确认编译与 2646 单测中仅此 1 失败。补充 `MemoryRepositoryTest.restoreSnapshot` 回滚测试，RM3-026 依据冲突检测/版本保护/快照回滚/删除恢复实现升为代码完成。
- 2026-12-19：CI `50428378437`（提交 `17fd171`）全绿：Build/test/lint + 4 组 Instrumented tests + pr-only gates 全部 success；RM3-016、RM3-026、RM3-033 已按证据升为代码完成，修复了 SettingsFieldsTest 的新字段映射失败。
- 2026-12-19：RM3-093 交互看板与联动：`GenUiNodeKind.BOARD` 两列布局；`GenUiChart.resolve(values)` 根据绑定的 select/toggle 选项切换 variants，未命中显示空状态；图表缺失显示错误；`GenUiDocumentCodec` 校验 controlId 存在/类型/variants 长度；`GenUiDocumentTest` 扩为 5 例离线全通过。
- 2026-12-19：CI `50472428027`（提交 `a666735`）全绿：Build/test/lint + 4 组 Instrumented tests + pr-only gates 全部 success；RM3-093 按证据升代码完成；复核 ProjectArtifactRepository/Sharing 与 Workspace archive/restore 实现及测试，RM3-100 升代码完成。
- 2026-12-19：复核 RM3-031：WorkspaceOverviewPage 已成为项目详情默认总览首页（计数/边界/继承预览/任务成果GenUI记忆助手入口），WorkspaceVM archive/restore/deletePermanently 完整关闭终端/后台 shell 并调用仓库归档恢复删除，台账升代码完成（专项仪器化待补）。

## 2026-12-20 RM3 续跑：schema 修复、010/046/075 推进，CI 全绿

- **用户实测报错修复**：`agent_plan_update` 的 JSON Schema `required` 被写成字符串 `"[\"id\",\"title\"]"`，OpenAI 兼容接口以 `Invalid schema ... required is not of type array` 拒绝整轮请求。`AgentPlanTools.kt` 改用 `buildJsonArray`（补 `kotlinx.serialization.json.add` 导入）并把输出 `readyStepIds`/`blockedStepIds`/`plan` 改为真实数组/对象；新增 `AgentPlanToolsTest` 2 例。提交 `85b799b9d`、`9decf66de`、`cf43d0439`。
- **RM3-010 升代码完成**：`9cd3af1f1` 文件命中定位高亮（`Screen.SettingFiles(highlightId)` + `catalogGridIndexForHighlight`/`catalogHighlightArea`，`FileCatalogIndexTest` 2 例）；`dee21e43e` 记忆命中（`MemoryRepository.searchByKeyword` + `CrossScopeSearch.memoryHits`，仅全局/助手私有，排除 `project:`/`session:`/`shared:`）；`d03cbbfa5` 项目任务命中（`ProjectTaskRepository.searchByKeyword` + `taskHits`，任务板 `highlightTaskId` 滚动高亮）；9 语言文案与 `CrossScopeSearchTest` 5 例。仍缺仪器化 UI 验证与大项目数下任务检索压测。
- **RM3-075 推进（保持开发中）**：`7c02c3f82` Cookie 清理前快照持久化与「恢复上次清理」，`BrowserSessionPolicyTest` 4 例；`BrowserSiteGrants.parse` 修复按空格拆分把 `bad host` 拆成合法单词的问题（改按换行/逗号/分号并 trim）。CookieManager 进程级共享与脚本存储不可恢复仍为缺口。
- **RM3-046 推进（保持开发中）**：`f05b5a25a` `stageFile`/`diffFile`（路径校验 + `--` 防选项注入）、`GitDiffParser` 逐行分类、面板「差异」弹窗逐行着色与「暂存」后刷新；测试随 CI 全绿。超长路径换行与图形化暂存区仍为缺口。
- **本轮 CI 与修复记录**：
  - `50621504047` 失败：缺 `kotlinx.serialization.json.add` 导入；`9decf66de` 补导入。
  - `50622279615` 失败：`ParallelAnswerTranscriptTest` 引用未实现的 `summarize`（补 `1/2` 统计）；`GitDiffParserTest` 字符串含实际换行（改显式 `\n`）；`54d057f65` 修复。
  - `50622891498` 失败：`ParallelAnswerTranscript.markdown` 标题与提示词重复（标题改固定「并行回答」）；`SettingFilesContent` 新增 `highlightId` 插中间破坏仪器化位置参数（移至末尾）；`ChatDrawerLabelSourceGuardTest` 兼容 `Screen.Favorite()` 带默认参数调用；`RemoteGitWorkflowTest` 选项注入用例改无尾斜杠路径；`168d7f7ee` 修复。
  - **`50624001394`（tip `168d7f7ee`）七项全绿**：Commit is still the tip、Scope changed paths、Build/test/lint、Instrumented tests、Instrumented tests (guards)、Instrumented tests (misc)、Instrumented tests (pr-only gates) 全部 success。
- 台账分布：**1 未开发（020）/ 8 开发中（001/004/046/075/079/114/115/120）/ 97 代码完成 / 14 自动化验证通过**；矩阵已重生成，`check_strings_parity.py` PASS。下一个可继续项：RM3-004 写回分支会话/真实多模型验收，或 RM3-046/075 剩余缺口。
