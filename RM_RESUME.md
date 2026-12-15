# RM 3.1 恢复入口

> 最后更新：2026-12-15，分支 `feat/rm-3.1-full`

## 当前提交

- 浏览器第一阶段：`df08ddd`，CI `49479558787` 七项全绿（076/077 上传下载 + 轨迹接管）。
- 远程/可靠性：`7ce5c4d`（089）、`fbca00d`（090）、`9a758ab`（Runner 集成测试 + DAO 假实现），CI `49484523304`。
- 浏览器第二阶段：`ba26f98`（多文件上传、下载安全、协作中断、轨迹持久化、3 个仪器化类），已合入主线产生合并提交 `d5973bd`。
- 台账：`docs/RM3_DELIVERY_LEDGER.md` 更新为 **13 未开发 / 51 开发中 / 51 代码完成 / 5 自动化验证通过**。
- 仓库：`/home/user/Doubao/chats/38460207387957250/repo`
- 工作树：`/home/user/rm-worktrees/browser`（ba26f98 + main）、`/home/user/rm-worktrees/remote`（9a758ab）
- 远程：`cs9527h/Rikkahub-M`

## 本轮已落地

- **RM3-076/077（自动化验证通过）**
  - 多文件 `OpenMultipleDocuments`、逐文件授权、持久 URI 权限失败降级、未知大小读前 32MB 探测。
  - 下载可取消、20s/30s 超时、失败/取消删 `.part`、启动清理孤儿、`createNewFile` 原子占名、512B 嗅探（html/脚本隔离、ELF/MZ/dex 拦截）、跨域重定向丢 Cookie、HTTPS 降级拒绝、文件名控制符/RLO/零宽清洗。
  - `BrowserAutomationRuntime` 统一门禁/run token/epoch；不可逆动作停止后禁止自动重放；轨迹 JSONL 2MB/5 run、脱敏、FileProvider 分享；生命周期写 `AutomationRunHistory`。
  - 测试：JVM 88 例、仪器化 3 类、契约 30 组；审计 `docs/audit/2026-12-15-browser-file-and-takeover.md` 明确 POST 下载/断点续传不属 076 原文。
- **RM3-089（自动化验证通过）**
  - `RemoteTaskProtocol/Client/Store/Runner`：HTTPS、Bearer、幂等 PUT、30s-15min 退避、24h 断连、deadline、取消、拒绝 3xx；token 存 Android Keystore，配置只留 tokenId。
  - `tools/remote-node/rm_node.py`：标准库 SQLite 节点，重启恢复、取消检查点、撤销即停、OpenAI 兼容执行器。
  - 自动化中心节点管理/撤销/远程任务创建与状态；Worker/Bootstrap 按 jobId 续查，远程活跃不按本地 30 分钟判死。
  - 测试：JVM 19 例、节点 unittest 8 例、契约 17 组。
- **RM3-090（自动化验证通过）**
  - `AutomationResourceRecorder` 记录耗时、唤醒延迟、前后电量、prompt/completion token；历史弹窗汇总；费用采用实际 token 口径。
  - `AutomationResourceRecorderTest` 3 例；`AutomationQueueCancellationTest` 2 例验证真实 `cancelUniqueWork`。
- **RM3-087（仍开发中）**
  - 取消收尾、远程 `cancelRemote`、队列级取消测试已补齐；剩余：真实模型长轮次（>15 分钟）的 ChatService 取消需模拟器/真机长任务验证。

## 本轮踩过的门禁

1. Kotlin 里 `List<T>` 不能用 `list[id]` 当 Map；这次 `remoteBindings[task.id]` 被编译器报成 “String but Int expected”。
2. 给 DAO 加抽象方法后，所有测试假实现必须同步补方法（本次 `UsageRecorderTest.FakeUsageRecordDAO`）。
3. 新增仪器化类必须同时进 `scripts/ci/run_instrumented_test_batch.sh` 的调用参数与 `.github/workflows/daily-build.yml` 的显式类名，否则 `test_evidence_targets` 或结果校验会漏。
4. 两个 worktree 并行时，主仓的 `feat/rm-3.1-full` 本地 ref 不会自动跟随另一 worktree 的 push；合并前先把主仓 ff 到最新提交。
5. 本机不跑 app Gradle；离线 kotlinc + 真实依赖 + JUnit 只用于快速回归，最终编译/lint/仪器化交给 CI。

## 下一步队列

1. **RM3-087 收尾**：可控慢 provider 或本地假 ChatService 轮次，模拟器验证 `stopGeneration` 中断真实生成；验证后升「自动化验证通过」。
2. **RM3-097 文档成果生成**：PDF/DOCX/XLSX/PPTX 原生写出或已授权远程执行；真实文件可打开。
3. **RM3-004/007/008/014**：多模型并行、长文编辑区、选区改写、摘要编辑重建。
4. **RM3-050/052～057**：扩展框架、规划重规划、并行 Agent、主子委派、成果共享、角色权限。
5. **RM3-120**：120 项证据矩阵、无回退、签名候选 APK、中文说明；发布需用户书面批准。

## 恢复命令

```bash
cd /home/user/Doubao/chats/38460207387957250/repo
git log -1 --oneline
python3 scripts/ci/check_strings_parity.py
python3 -m unittest scripts.test_evidence_targets scripts.test_workflow_contracts
python3 scripts/test_browser_transfer_and_takeover_contracts.py
python3 scripts/test_remote_node_protocol.py
```

CI 触发：`POST /repos/cs9527h/Rikkahub-M/actions/workflows/daily-build.yml/dispatches {"ref":"feat/rm-3.1-full"}`；查询 `/actions/runs?branch=feat/rm-3.1-full`。

## 约束

- 不关闭/削弱 CI 门禁；不擅自发布；发布需用户书面批准。
- 保留 Android 8.0、双 ABI、包名、签名、包体积、迁移约束。
- 一个提交一次推送，等 CI 结果再继续。
- 不覆盖已发布 Tag/APK；不手写 Room schema。