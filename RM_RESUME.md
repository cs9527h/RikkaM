# RM 3.1 恢复入口

> 最后更新：2026-12-14，分支 `feat/rm-3.1-full`

## 当前提交

- 本轮代码：`a380d66`（084/085/087/090），CI `49323458702`
- 上一稳定基准：`0b1d31d`（CI `49242944827` 七项全绿）
- 仓库：`/home/user/Doubao/chats/38460207387957250/repo`
- 远程：`cs9527h/Rikkahub-M`

## 恢复命令

```bash
cd /home/user/Doubao/chats/38460207387957250/repo
git log -1 --oneline
python3 scripts/ci/check_strings_parity.py
python3 -m unittest scripts.test_evidence_targets scripts.test_workflow_contracts
export JAVA_HOME=/home/user/toolchain/jdk-17.0.21.1+2
export PATH=$JAVA_HOME/bin:$PATH
# 4GB 云主机：只做单模块，不要反复全量；app 增量编译约 5 分钟，二次全量易 OOM
./gradlew :app:compileGithubDebugKotlin --max-workers=1 \
  -Dorg.gradle.jvmargs='-Xmx1500m -XX:MaxMetaspaceSize=512m' \
  -Dkotlin.daemon.jvmargs='-Xmx900m' -Dorg.gradle.parallel=false
```

## 本轮已落地

- **RM3-084 条件与事件任务（代码完成）**
  - `AutomationTriggerSpec/Condition/Evaluator`：电量上下限、充电中、网络（任意/已联网/不计流量）。
  - `AutomationTriggerStore`：每任务 JSON（`files/automation-triggers/triggers.json`），临时文件 + rename；记录最近检查结果与事件租约；v47 不加列。
  - `AutomationEventMonitor`：ACTION_POWER_CONNECTED、ACTION_BATTERY_LOW、默认网络回调；10 分钟冷却、运行中跳过。
  - Worker：条件每 15 分钟重检，24 小时未满足停用；事件任务不参与启动重排；「立即运行」用 `KEY_FORCE_RUN` 跳过门禁。
- **RM3-085 检索来源与摘要（代码完成）**
  - `AutomationReportConfig`：摘要模板、来源白名单、必须给出来源；Worker 组合提示词并校验返回链接，不合规按失败写历史并通知。
  - `AutomationReportPolicy` 只认 ASCII URL，中文标点不再吞并后文。
- **RM3-087 取消收尾（仍开发中）**
  - 抽出 `AutomationCancellation`：NonCancellable 中停生成 + 置回可重试。
  - `AutomationCancellationTest` 3 例；`AutomationRuntimeEvidenceTest` 真实 Room 断言。
- **RM3-090 可靠性（开发中）**
  - `AutomationReliability.isStaleRunning` + `AutomationBootstrap.recoverStaleRuns`：启动恢复 RUNNING 超过 30 分钟的进程死亡任务。
  - 仪器化测试验证 stale 恢复且不碰新运行。

## 本轮踩过的门禁（下轮别再犯）

1. 新增仪器化类必须同时满足两个门禁：`scripts.test_evidence_targets` 要求 master 触发入口，`verify_android_test_results.py` 要求**显式类名**，包选择器不会自动校验。
2. 包批次写法：`run_instrumented_test_batch.sh automation me.rerere.rikkahub.data.automation me.rerere.rikkahub.data.automation.AutomationRuntimeEvidenceTest`；`automation` 已加入脚本的 package 分支。
3. 协程取消测试要用 `CoroutineStart.UNDISPATCHED`，否则 `cancelAndJoin()` 会在协程体首次执行前就取消，catch 永远不跑。
4. 本机 app 全量重编译会 OOM；一次增量编译可用于抓语法错误，之后交给 CI。

## 下一步队列

1. **RM3-089 远程长期任务**：现有 SSH 池只是终端通道，聊天任务的状态同步/断连/凭据撤销没有协议设计；先定协议再写代码，未定前保持「未开发」，不要用假端点凑数。
2. **RM3-090 余量**：耗电与费用统计、Doze 批处理误差统计。
3. **RM3-087 余量**：真实 ChatService 轮次取消的模拟器验证（需要可控的慢模型或本地假 provider）。
4. **RM3-076/077**：浏览器上传/下载成果链、执行轨迹与接管。
5. Phase 2：RM3-004/007/008/014、050、052～057、097、120。

## 约束

- 不关闭/削弱 CI 门禁；不擅自发布；发布需用户书面批准。
- 保留 Android 8.0、双 ABI、包名、签名、包体积、迁移约束。
- 一个提交一次推送，等 CI 结果再继续。
