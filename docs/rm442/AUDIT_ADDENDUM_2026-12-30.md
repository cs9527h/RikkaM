# RikkaM 全面审计附录（2026-12-30，PR #881 后续）

基线：`refactor/rm-slimming` @ `dbba1fc`（精简整改验收见 ACCEPTANCE_REPORT.md）。
本轮四路并行审计（精简残留/聊天流式/富媒体/UI·九语言·构建）后实际修复如下。

## 修复（已推送）

- `63c0f65` 删除无调用方死代码 `SecureTokenStore`（反馈/管理员令牌存储，调用方已随精简删除）。
- `7058e7e`：
  - 聊天：长会话节点 JSON 反序列化移至 IO 线程（此前打开会话/首次发送在主线程全量解码）；
    `finishReasoning` 无未结束推理时返回原实例、生成结束保留未变节点实例、落库写计划恒等快路径，
    避免长会话生成结束全量换实例重组与 O(N) 深比较；流式预览事件 40ms 节流（首帧立即、尾帧补发）。
  - 精简残留：新增 `LegacySlimmingPurge`，启动维护阶段清理旧版遥测/诊断/开发者选项/
    反馈凭证的本机 prefs 与 Keystore 密钥别名（幂等，不碰用户数据）；守卫测试扩展扫描词表与 purge/profile 断言。
  - 富媒体：单块非法逐块抢救（合法组件保留、重复 id 改名），不再整单拒绝吞内容；
    工具路径未知组件类型返回 ok:false 并回传具体校验原因；兼容模式协议注入仅面向无工具模型；
    公式编号/交叉引用在聊天与工具入口跨段接线（此前只有独立文档视图生效）；
    chart 散点/顶层 values/labels 与表格列数/单元格补上限。
  - 构建：删除 catalog 死条目 2 个。注：jmdns 经复核实际在用（`javax.jmdns`），保留。
- `2b854b6`：硬编码文案九语言化（预制差异预览/搜索 Include Answer/Mode，共 17 key × 9 语）；
  TTS 控制无障碍标签；翻译流 50ms 节流并补尾帧；推理标题尾部回扫免全文分配。

## 核实结论

- 出货代码遥测/反馈/开发者模式/诊断上报残留清零；误删抽查未发现正常功能误删证据。
- 九语言 key 零缺失、占位符零错误；minSdk 26 / arm64-v8a+x86_64 / applicationId / R8+资源压缩 /
  25MB CI 门禁均达标；无广告/遥测依赖。
- cleartext 与用户 CA 为自建供应商/MCP 的有意设计（network_security_config 有注释），属已接受风险。

## 未解决 / 真实风险（首轮记录，次轮处理见下）

- 服务器 rm-telemetry/rm-feedback/rikkahub-backup 据验收报告上一轮已删；
  SSH 只读复核被直连网络协议设置拦截（other_tcp=Deny），现状未实机确认，未对服务器做任何改动。
- 真机覆盖升级与性能 A/B 未测（CI 有签名覆盖升级与 Android 8 仪器化门禁）。
- 未合并 master（会触发自动发布门禁）、未改版本号、未发布 Release。

## 次轮处理（2026-12-30 晚，曹朔回复「继续」）

- `sqlite-android`：上游无 tag，`-SNAPSHOT` 即 JitPack 构建 master HEAD（可变）。
  已 pin 到完整 commit SHA `80cedc8888df2fe1d22d7f9bf8d9287f621624be`（与 pin 前解析同一构件）；
  jitpack 因 bettertext/hugeicons/mcp 等 `com.github.*` 依赖保留；
  `mavenLocal()` 全仓零引用且 CI 空本地仓库可完整解析，已删除。
- `startup-prof.txt`：与 baseline-prof.txt diff 恰一行 `getDeveloperMode`（第 49385 行），本地删行已验证
  两文件字节级相同，但整文件 6.4MB 推送被连接器请求体上限拒绝（HTTP 413 实测），GitHub App 无
  workflows 权限（403 实测）建不了一次性清理 workflow，故远端该行仍在，守卫已改为容忍至多一行并
  记录原因。清理通道：GitHub 网页编辑删行、本地 git 推送、或正规重新生成（需 API 33+ 设备/模拟器 +
  mock-provider.patch，无现成 CI workflow，后续单独做 workflow_dispatch 生成、artifact 人工审阅再提交）。
- 富媒体：工具 Schema 补齐组件类型枚举与字段类型/必填；Mermaid flowchart 保留分支/汇合边信息；
  mindmap 递归保留深层节点（超限整块回退原文，不静默截断）；表格切分修代码段竖线/转义竖线/引号 CSV，
  单元格 Markdown 标记渲染；流式图片 data URI 禁用 Coil 内存/磁盘缓存。
  开关只管生成不管渲染经核实为有意设计（设置注释与文案明示历史消息照常渲染），保持兼容未改。
  仍未修：Mermaid subgraph/节点形状/`&` 多节点语法、表格对齐方式丢失（cosmetic）。
- 无障碍：补 41 处真正缺失的 IconButton/图标标签（新增 15 key × 9 语言，其余复用已有 key）；
  删除 20 个确凿无引用文案 key × 9 语言；九语言 parity PASS。
