# 4.4.1 上游同步记录

- 上游最新 master：`f9b7ba02cdb357393828f692c877a581b5ef5e40`（tag `3.4.1` 后 34 个提交）
- 4.4.0 已复核基线：`a8857476`（3.4.1 + rb31 审查）
- RM 分支：`feat/rm-4.4.1-stability`

## 已同步

1. `559c1dafc` / `559c1dafc`：Google 工具 Schema 白名单过滤（`7191596bf`）。保留 RM 的 `InputSchema` 与本地工具定义，未改变 `rich_media` 参数协议。
2. `4768fe365`：skill-creator 避免把技能写到远程工作区（`701241515`）。
3. `26c320077` 部分：Google `InteractionsStreamDecoder` 只在 `completed` 结束；OpenAI `ChatCompletionsStreamDecoder` 的 `[DONE]` 按正常结束（`d74ec089c`）。RM 自有的非流式压缩实现未替换。

## 明确不纳入（4.4.1 不增功能/不绑定厂商）

- `194e83f1b` 长附件改为工具按需读取（新功能）
- `f9b7ba02c` 按内容识别文本（依赖新功能）
- `db68fa6d4` 提供商分类筛选（新功能）
- `051cadede` 新希望提供商（厂商绑定/推荐）
- `a9295d9fa` / `95a26fa4b` 赞助商文档（不适用）

## 暂缓并登记

- `179cf36be` 上下文压缩卡住修复：RM 已有自己的压缩流程与聊天错误去重/心跳改造，直接 cherry-pick 冲突；需要单独立项核对 `ChatRequestFactory`/`ChatService`/`ChatVM` 语义并补回归，4.4.1 不冒险扩大范围。
- `7b028a40c` 长对话内存优化：触及 RM 改造过的 `ConversationRepository`、消息持久化与多 Provider 请求体，需独立基准与全套回归。

## 兼容性约束

不修改包名 `com.rikkahub.mate`、正式签名、minSdk 26、arm64-v8a + x86_64、九语言、历史数据库/备份、旧富媒体协议、提供商配置、匿名遥测基线、无广告策略与 APK 25MB 门禁。
