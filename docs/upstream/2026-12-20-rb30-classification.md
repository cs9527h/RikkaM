# 上游 2026-12-20 增量审阅（rb30）

- 上游仓库：`https://github.com/rikkahub/rikkahub.git`
- 区间：`5ba2690245dcf0bfc3e067bd6794253fad21d12e..7a8a551646fec43abac70185461a90ae42afd40a`
- 提交数：2
- 本仓基线：`master@85c9895ae`
- 结论：移植 2 / 已有等价 0 / 不适用 0 / 延后 0

## 逐项结论

| SHA | 标题 | 分类 | 处理 |
|---|---|---|---|
| `12d343db0` | feat(safe-mode): 提示可复制报错信息报告给作者 | port | 本地 `92b9d99aa`：`SafeModeActivity` 崩溃报告标题下方新增说明「可以复制下方的报错信息，报告给作者」，9 种语言补齐 `safe_mode_report_hint`。 |
| `7a8a55164` | feat(workspace): 文件页支持新建文件夹和多选导入 (#2471) | port | 本地 `d9f44edc3` + `85c9895ae` + `91cace0e3` + `484a9a9fa`：移植多选导入（逐个导入、进度、失败汇总、目标固定为选文件时所在目录）、路径栏新建文件夹、批量导出失败改为页顶错误，以及文件页中文提示改字符串资源并补齐 9 语言；与本仓已有 `createDirectory`/重命名实现合并，去重重复方法、保留 SAF 输出流关闭与名称校验，并新增 `workspace_detail_invalid_name` / `workspace_detail_rename_failed` 两条 9 语言文案。 |

## 说明

- `7a8a55164` 与原仓 RM3-035 的文件操作实现重叠：`WorkspaceFileSystem.createDirectory` 采用上游更严格版本（`WorkspacePathExistsException`），`SshWorkspaceBackend` 采用上游原始路径版本以支持含通配符的目录名，测试保留本仓重命名用例与上游目录创建用例。
- 文件页新增间距按本仓 RM-011 收敛门禁改用 `RmSpace` 标度，避免字面 `dp`。
- 本机未运行 app Gradle；编译、JUnit、Lint 与仪器化结果以推送后的 CI 为准。
