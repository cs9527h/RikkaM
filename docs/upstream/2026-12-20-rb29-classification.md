# 上游 2026-12-20 增量审阅（rb29）

- 上游仓库：`https://github.com/rikkahub/rikkahub.git`
- 区间：`8263ac23ba61fd7eb214f37a63fe714b5ef1685e..5ba2690245dcf0bfc3e067bd6794253fad21d12e`
- 提交数：2
- 本仓基线：`master@bd5aab7e`（`feat/rm-3.1-full`）
- 结论：移植 2 / 已有等价 0 / 不适用 0 / 延后 0

## 逐项结论

| SHA | 标题 | 分类 | 处理 |
|---|---|---|---|
| `7336c1857` | fix(workspace): 升级 proot 至 5.1.107.105 (#2468) | port | 干净 cherry-pick：`libproot_exec.so`（arm64/x86_64）与 `libproot_loader.so`（arm64 未变）替换为新版本，`WorkspaceReminderTransformer` 的共享存储提示同步改文案。so 由上游 termux-packages CI 构建，未在本机重编译。 |
| `5ba269024` | fix(workspace): 修复 /tmp 缺少粘滞位 (#2468) | port | 干净 cherry-pick：`RootfsPatcher` 把 `/tmp`、`/var/tmp` 从「所有人可写」改为 `unix:mode = 1777`（失败跳过，兼容软链接），含上游 `ExampleUnitTest` 断言。 |

## 说明

- 两项都是 PRoot 运行时的修正：`uid_map` 可读、跨实例 socket 对端身份一致、硬链接失败不丢原文件、信号退出码为 128+N、`/tmp` 带粘滞位。
- 基线 `reviewed_upstream` 仍停在上一次人工审阅的 `c08d7200`，本次只更新 `last_review`（自动规划记录），基线推进仍需人工确认。
- 本机未运行 app Gradle；编译、JUnit、Lint 与仪器化结果以主 Agent 推送后 CI 为准。
