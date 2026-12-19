# 上游 2026-12 增量审阅（rb28）

- 上游仓库：`https://github.com/rikkahub/rikkahub.git`
- 区间：`ef18caf8184f95c07b00e236a4f2dc374ec1b007..8263ac23ba61fd7eb214f37a63fe714b5ef1685e`
- 提交数：14
- 本仓基线：`master@58061471f`（`feat/rm-3.1-full`）
- 结论：移植 8 / 已有等价 1 / 不适用 4 / 延后 1

## 逐项结论

| SHA | 标题 | 分类 | 处理 |
|---|---|---|---|
| `3fd69c842` | feat(chat): 新增 IM 模式首页，会话不再按助手拆分 (#2432) | deferred | 13 个文件中含 Room 34→35 迁移、Conversation.preview 字段与首页信息架构重构；本仓数据库已到 v47 且聊天页有 RM 独立改造，直接 cherry-pick 有 26 个冲突。仅移植独立日期本地化修复（TimeUtil），IM 模式首页需独立分支适配新迁移与 UI 后再合入，不伪造全量落地。 |
| `1af0dbdb4` | fix(search): 修复大段 Custom JS 脚本编辑时卡死 | port | 移植 CodeTextField/PropertyEditor 与设置搜索跳转，解决 3 处导入冲突并保留 RM 的 RmSpace/设置页改造 |
| `9d93b2505` | fix(chat): 导出多选工具栏补充无障碍播报和按钮标签 | port | 移植多选导出工具栏无障碍播报与按钮标签，保留 RM 既有本地化描述并补齐 9 语言文案 |
| `af8901eef` | fix(a11y): 本地化 TalkBack 朗读的英文标签 | port | 移植 TalkBack 英文标签本地化，合并 8 个字符串文件并解决 4 个代码冲突，保留 RM 自定义顶栏/抽屉/滚动行为 |
| `4e57c8303` | feat(chat): 用量详情改为底部 Sheet 显示 | equivalent | 本仓 ChatMessageNerdLine 已实现更完整的 MessageUsageSheet 底部用量明细（含面板数据与测试），无需重复移植 |
| `077924ae2` | chore: bump version to 3.4.0 | not-applicable | 上游版本号 3.4.0 不适用于 RM 独立版本线 |
| `526cc33d9` | fix(provider): Codex 客户端版本升到 0.177.4 | port | Codex 客户端版本升级到 0.177.4，与上游逐文件一致 |
| `3e5c0f288` | feat(provider): 内置并推荐砂糖酒馆提供商 | not-applicable | NO_ADS_POLICY：新增带推广参数的第三方聚合提供商「砂糖酒馆」属于赞助收录，不进入默认提供商列表 |
| `52c54de5d` | feat(chat): 导出图片使用聊天字体和字号缩放 | port | 移植导出图片使用聊天字体与字号缩放，保留本仓 ConversationExport 适配 |
| `a257c2561` | feat(network): 新增强制 HTTP/1.1 选项 | port | 新增强制 HTTP/1.1 网络选项，补齐 9 语言设置字符串，CI 编译校验中 |
| `dd4325200` | fix(floating): 用自研悬浮窗替换 FloatingX，修复 Android 10 悬浮窗不显示 | port | 移植自研 OverlayWindow/DraggableOverlay 替换 FloatingX（修复 Android 10 悬浮窗不显示），保留 RM 双击悬浮球回到会话，并将相关间距改为 RmSpace |
| `f635764d4` | fix(overlay): 修复 RTL 下拖动浮层方向相反并被拖出屏幕 | port | 移植 RTL 下浮层拖动方向修复 |
| `73770b626` | docs(readme): 新增 MIYU's AI 赞助商 | not-applicable | NO_ADS_POLICY：README 赞助商区块不进入本仓文档 |
| `8263ac23b` | docs(readme): MIYU's AI 赞助商移到下载章节 | not-applicable | NO_ADS_POLICY：README 赞助商区块位置调整不移植 |

## 说明

- 8 条移植项均已落盘到本仓 `feat/rm-3.1-full`；`4e57c830` 用量底部 Sheet 本地已有更完整实现，不重复改 UI。
- `3fd69c84` IM 模式首页涉及数据库版本、会话预览字段和聊天首页重构，未机械 cherry-pick；其中可独立的 `TimeUtil` 日期本地化修复已移植，剩余部分留待独立分支完成迁移与 UI 适配后合入。
- `3e5c0f28` 与 2 条 README 赞助商改动按 `NO_ADS_POLICY.md` 拒绝；上游版本号遵循 RM 独立版本线。
- 本机未运行 app Gradle；编译、JUnit、Lint 与仪器化结果以主 Agent 推送后 CI 为准。
