# RM 4.4.2 精简、代码审计与稳定性整改验收报告

> 状态：**Draft PR #881（未合并、未发布）**。分支 `refactor/rm-slimming`，代码修复提交 `ff02fdae5`，测试编译修正提交 `d3f8d6a1d`（13 个工作流全 success；最终文档提交追加在同分支，最新 HEAD 以 PR 为准）。
> 基线：`master` `3607d6b792d5643803a11e44b9c5e266939ba3e4`（4.4.1 / versionCode 126）。
> 版本号、包名、签名、`updates.json`、正式 Release 均未改动；`master` 与线上正式渠道不受影响。本分支改动 `app/build.gradle.kts` 会触发 push-master 自动发布门禁，因此在未获正式发布授权前**不合并 master**（避免误触发 4.4.1 正式发布）。

## 1. 删除范围与残留核验

### 客户端

- 删除模块/目录：`:telemetry`、`telemetry-server`、遥测签名公钥与样例配置、`deploy-telemetry.yml`、遥测签名与部署校验脚本、遥测/反馈/诊断文档。
- 删除 App 功能：用户反馈中心（数据层、分页、UI、设置入口）、开发者模式（入口/设置/页面/连点隐藏入口）、匿名遥测与设备/行为统计、请求诊断与耗时轨迹、帧/内存采样与崩溃报告上传、开发者专属功能。
- 同步清理：`RikkaHubApp` 初始化与后台上报、`RouteActivity` 路由与生命周期 hook、`SafeModeActivity` 上传 UI（保留本机堆栈查看/复制）、聊天请求/渲染/工具调用/服务/备份/更新中的遥测与诊断埋点、`Settings`/`SettingsFields`/`PreferencesStore`、9 套语言资源、Gradle 构建配置、CI 工作流、发布脚本、README/路线图/官网中英文隐私卡片与页脚。
- 保留共用基础设施：`CrashHandler`（本机安全模式）、应用更新检查/下载安装/国内镜像、GitHub Release、备份恢复、聊天/记忆/富媒体/搜索/语音/终端等正常功能。

### 服务端（`8.133.167.195`）

- 清理前运行容器：`rm-telemetry-telemetry-1`（127.0.0.1:18080）、`rm-feedback-feedback-1`（127.0.0.1:18081）、`rikkahub-backup`（RM 自建备份 WebDAV，127.0.0.1:8080）。
- 已停并删除容器、卷、网络与 6 个镜像（rm-telemetry latest/prev、两个 telemetry-rollback、rm-feedback、rclone），删除 `/opt/rm-telemetry`、`/opt/rm-feedback`、`/opt/rm-backups`、`/opt/rikkahub-backup`、`/srv/rikkahub-backups`、`/var/www/telemetry-console`、`/var/www/updates/telemetry`、`/root/work/` 下旧工作副本、`/root/rm-build`、RM 备份脚本/cron/日志/旧备份/临时补丁与旧 deploy workflow 相关服务配置。
- nginx `mate-https.conf`：删除 `/telemetry*`、`/feedback*`、`/telemetry-console/`、`/updates/telemetry/` 与 `rmtelconsole` 限流区；保留 `/updates/` 静态更新镜像、`/weread/` 与 `/favicon.ico` 转发 18090；`location /` 改为 404。`nginx -t` 通过并已 reload。
- 清理后核验（证据 `ops/rm_cleanup_evidence/final_server.txt`、`mate-https.conf.before`、`cleanup_after.txt`、`nginx_after.txt`）：容器仅 `weread-reader`、`weread-pilot` 且 healthy；监听端口仅 nginx 80/443、weread 127.0.0.1:18090；cron 仅 `astrbot-cleanup certbot e2scrub_all sysstat`；`/updates/manifest.json`=200、`/telemetry/v1/health`=404、`/`=404、`/weread/`=302（正常跳转）。
- 注意：`/var/www/updates` 保留全部历史 APK/更新日志（实测 2.2G），属于应用更新所需，不清退。

## 2. 清理数量（`git diff master..ff02fdae5`，不含本报告与交接文档提交）

| 项目 | 数值 |
|---|---|
| 变更文件 | 158（删除 93，新增 1 个守卫测试，其余修改） |
| 代码行 | +247 / **−20,053** |
| 删除 Kotlin | 55 个（其中 20 个为 test/androidTest） |
| 删除 Python | 19 个（含遥测/反馈服务与校验脚本） |
| 删除 Markdown | 8 个（遥测/反馈/诊断历史文档） |
| 删除工作流 | 2 个（`deploy-telemetry.yml` 等） |
| 删除本地化字符串 | 9 套语言共 1,233 行 `feedback_*` / `setting_telemetry*` / `developer_*` |
| Gradle | 移除 `:telemetry` 模块 include、app 依赖及 `TELEMETRY_ALLOWED` BuildConfig |

文档收口提交另新增本报告，并更新 `RM_RESUME.md`、`docs/QUALITY_LEDGER.md`。

说明：被删的 20 个测试全部只覆盖已删除功能；新增 `scripts/test_rm442_cleanup_contracts.py`（8 tests）守住删除边界、CrashHandler 接入与更新链路。历史 `docs/audit`/`docs/acceptance`/`updates.json` 中已发布版本的旧日志保留为历史证据，不回写。

## 3. 发现并修复的真实问题

1. **启动回归（本轮清理引入，已修）**：`RikkaHubApp.kt` 清理诊断块时误删 `CrashHandler.install(this)` 与 `markApplicationStart`，会导致安全模式本机崩溃记录失效。已恢复 `CrashHandler.markApplicationStart(applicationStartUptime)` + `CrashHandler.install(this)`，并新增契约测试 `test_local_crash_handler_still_installed_for_safe_mode` 防回归。
2. **设置持久化兼容测试（CI 真实失败）**：移除 `developerMode` 字段后 `SettingsFieldsTest.stored format stays compatible with existing data` 仍期待已删除键。核实 `SettingsFields` 实际读写集合后，将期望键集合更新为真实字段集，并新增用例验证旧盘上的 `developer_mode` 键被安全忽略、其他设置在读取时不受影响（未删除断言、未跳过用例）。
3. **废弃 API 警告**：`UIMessagePart.ToolCall.merge` 由调用自身已废弃构造器改为 `copy(...)`，保持字段合并语义不变；`FilesRoutes` 的 `part.dispose()` 改为 `part.release()`。
4. **生成基线残留**：删除 `baseline-prof.txt` 中已不存在的 `Settings.getDeveloperMode()` 行，避免生成产物引用已删字段。
5. **过时 Draft PR**：PR #875（4.1.1 旧分支，master 已领先 150+ 提交、4.1.1 已正式发布）已关闭并留言说明，避免误合并旧富媒体实现；同批只保留活跃 Draft #881。
6. **测试辅助类归属**：`RequestPrefixDiff` 移至 `app/src/test`，修复 app 单测编译（远端 `89941e4dd` 的编译失败）。

## 4. 测试与 CI

- 本地全量 Python 契约：`python3 -m unittest discover -s scripts -p 'test_*.py'` → **620 tests OK**（4.4.1 为 612，新增 8 个守卫测试）。
- 本地静态门禁：`check_brand_consistency.py`、`check_version_consistency.py --release`、`check_strings_parity.py`、`check_rm4_i18n.py`、`check_module_boundaries.py`、`check_workflow_permissions.py`、`dead_code_scan.py --check-baseline`、`audit_workflow_actions.py` 均在最终代码上执行（见 `RM_RESUME.md` 记录）。
- GitHub Actions（代码/测试提交 `d3f8d6a1ddf4e411f67d0fde79165d74b77d601d`）：**13 个工作流全部 success** —— CI build（run `52684726525`：Build/test/lint、guards、pr-only、主仪器化、misc 五 job 全 success）、RM Android 8 `52684726543`、APK size `52684726541`、Dependency audit `52684726539`、Dead code scan `52684726523`、RM-011 `52684726553`、Regression evidence `52684726515`、RM-018 `52684726536`、RM-007 `52684726531`、RM-020 foldable `52684726564`、Chat window scroll `52684726534`、Acceptance ledger `52684726526`、PR path labels `52684726548`。CI 单元测试报告 artifact 汇总 **3826 tests / 0 failures / 0 errors / 2 skipped**（636 个 XML）。
- 现有自动化覆盖：JVM 单测 3826、仪器化（核心聊天/富媒体/数据库迁移/覆盖升级/Android 8 兼容等 CI 工作流）、Python 契约 620；本轮没有新增真机/外部模型 API/性能基准测量，因此不声明这些项已验收。

## 5. 性能、APK 与服务器资源变化

- **APK 体积**：CI `APK size` 实测 Release 通用包 **19,494,181 B**（<25,000,000 B，test-signed 测量构建），对比 4.4.1 候选包 19,758,877 B **减少 264,696 B（约 −1.34%）**；Debug 包 62,262,298 B 仅用于测试。
- **性能**：本轮没有进行前后模拟器/真机基准 A/B（无新测量），因此不给出虚假的提升百分比；已确认真实收益是冷启动不再初始化遥测/诊断上传协程、`RikkaHubApp` 不再加载已删服务，但需后续基准复测确认数值。
- **服务器资源**：已删除目录与数据卷可核对的释放量约 **428 MB**（`/root/work/` 旧工作副本 304M、volumes 55M、`/root/rm-build` 38M、`/opt/rm-backups` 27M、`/opt/rm-telemetry` 4.2M 等），另删除 6 个 Docker 镜像（其中 rm-telemetry latest 232MB、rm-feedback latest 259MB；其余镜像大小当时未留档，不夸大总数）。保留服务 weread-reader/weread-pilot healthy。

## 6. 未解决风险与限制（不得计为完成）

- 本分支未合并 `master`、未发布正式 Release；合并前必须取得发布授权或先解除 push-master 自动发布门禁风险。
- 未做真机/API35 新安装、覆盖升级、聊天/模型/富媒体/数据库迁移/更新流程的逐项人工复验（仅沿用 CI 自动化与既有 4.4.1 基线）；本轮修改未新增这些设备级证据。
- 性能前后对照未测；APK 体积精确值来自 d3f8d6a 的 APK size 工作流（文档提交不改代码）。
- 全仓库仍有 541 个历史远端分支（含若干已合并/已废弃的 telemetry、feedback、diagnostics 命名分支）与历史文档/CHANGELOG 中旧功能记录；本次未做破坏性批量删分支，只关闭过时 PR #875。旧分支如被重新启用，历史 workflow 可能含已删服务部署逻辑，禁止直接合并。
- 多语言仍为既有九套资源，已删除功能的 key 全语言移除；未新增九语言母语审校。
- 既有历史未完成事项（记忆 noAnswer 误召回、真机/TalkBack/九语言人工审校、真实模型 API、RM3 历史欠账等）原样保留，未借本次整改改写状态。
- 静态分析/单测不能证明“所有 Bug 已修复”；本报告只列实际修复项与可复核证据。

## 7. 复现与证据路径

- 分支/PR：`refactor/rm-slimming` / PR #881（Draft）。
- 删除单位测试/守卫：`scripts/test_rm442_cleanup_contracts.py`、`app/src/test/java/me/rerere/rikkahub/data/datastore/SettingsFieldsTest.kt`。
- 服务器证据：`/home/user/ops/rm_cleanup_evidence/{mate-https.conf.before,pre_http.txt,nginx_after.txt,cleanup_after.txt,final_server.txt}`（本机，不含任何密钥）。
- 构建/单测/CI：GitHub PR #881 checks；本地 Python 全量 620 tests OK。
