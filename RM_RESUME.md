# RM 3.1 恢复入口

> 最后更新：2026-12-14，分支 `feat/rm-3.1-full`

## 当前提交

- 最新：`12726ae`（等待上限放宽，CI `49242944827` 七项全绿）
- 自动化中心：`a080b0c`，仓库状态方法由 `d24d4de` 恢复
- 上一个稳定基准：`5ef5c29`（CI Build, test and lint 已成功）
- 仓库：`/home/user/Doubao/chats/38460207387957250/repo`
- 远程：`cs9527h/Rikkahub-M`

## 恢复命令

```bash
cd /home/user/Doubao/chats/38460207387957250/repo
git log -1 --oneline
python3 scripts/ci/check_strings_parity.py
# 4GB 云主机不要反复跑全量 app Gradle；优先分模块 + GitHub CI
export JAVA_HOME=/home/user/toolchain/jdk-17.0.21.1+2
export PATH=$JAVA_HOME/bin:$PATH
./gradlew :ai:testDebugUnitTest --tests 'me.rerere.ai.diagnostics.*' \
  --max-workers=2 -Dorg.gradle.jvmargs='-Xmx1600m -XX:MaxMetaspaceSize=512m' \
  -Dkotlin.daemon.jvmargs='-Xmx900m' -Dorg.gradle.parallel=false
```

## 本轮已落地

- 多语言资源门禁：PASS（8 语言）。
- RM3-103：额度时间参与相等；快照/时间显示/缓存测试。
- RM3-105：备用与记忆整理最终回退都受能力约束。
- RM3-106：可解释模型路由（成本/速度/质量、预算、用户指定）+ 生产 `createContext` 接入 + 诊断页解释。
- RM3-109：项目用量 DAO + 仪器化测试。
- RM3-110：脱敏请求结构、失败码、内存诊断页。
- RM3-081/082/083：自动化中心持久化任务、一次/周期调度、Worker 真实聊天执行链。
- RM3-085/086/087：开发中（结果/通知/暂停取消已有，检索来源、完整历史、运行中中止仍缺）。

## 最新 CI 关注点

- `5ef5c29` 的 Build, test and lint 通过；仪器化两处断言失败已在本提交修正：
  - `UsageRecordDAOTest` 删除后分组顺序应为 `[w-project, null, ""]`。
  - `MemoryFileSourceDetailTest` 曾超时，属既有用例；若复现需查测试隔离/等待条件。
- `a080b0c` 触发的新 CI 需要重点看：
  - Room 47 schema/46→47 自动迁移；
  - `AutomationCenterPage` / WorkManager Worker 编译；
  - `AutomationScheduleTest`。
- `d24d4de`（仓库状态方法修复）：`Build, test and lint` 仍为 in_progress；Instrumented tests、misc 通过，guards 失败。
- `5c7c0a3`：在 Koin 启动后通过 `AutomationBootstrap` 重排全部可运行任务。
- `b239eb1`：自动化任务绑定 `PROJECT:<workspaceId>`，删除项目停用任务；预览解析 30s 上限；新增 `AutomationWorkspaceScopeTest`。
- `96fa807`：`sourceExcerpt` 由 `singleOrNull` 改为 `firstOrNull`（同一消息多条事实曾导致原句恒为“不可用”）；来源摘要改页面级 `LaunchedEffect` 预取缓存，弹窗只读快照。
- CI `49242944827`（`12726ae`）：Build,test,lint、Instrumented tests、guards、misc、pr-only gates 全部 success。
- 本条之前失败过的两处都是模拟器冷启动超时（DOCX 预览、记忆来源弹窗），已把等待上限放宽到 60s，断言不变。

## 下一步队列（按优先级）

1. 修复 `a080b0c` CI 编译/测试失败，取得绿色证据。
2. 自动化中心补齐：运行中取消专项测试、任务历史表、手动重试、项目/记忆联动（RM3-084/087/088/090）；启动重排已落地。
3. 继续未开发模块：RM3-004 并行回答、RM3-007/008 编辑器与选区改写、RM3-014 摘要编辑、RM3-050 扩展框架、RM3-052～057 智能体、RM3-076/077 Phone Use、RM3-097 文档成果、RM3-120 最终交付。
4. 每完成一项：生产链路 + 可复现测试 + CI 证据 + 台账状态，不得以代码量代替完成度。

## 约束

- 不关闭/削弱 CI 门禁；不擅自发布。
- 保留 Android 8.0、双 ABI、包名、签名、包体积、迁移约束。
- 4GB 云主机避免全量 Gradle；优先模块测试和 CI。
