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

## 未解决 / 真实风险

- `startup-prof.txt` 仍含一行 `getDeveloperMode` 残留（无功能危害）；文件 6.4MB 超连接器推送上限，
  须随下次 baseline profile 重新生成清理。
- `sqlite-android` 仍为 `-SNAPSHOT` + jitpack/mavenLocal：可变依赖影响构建可复现性，
  需发固定版本 tag 后 pin 死（涉及外部仓库发布，未在本轮擅自处理）。
- 服务器 rm-telemetry/rm-feedback/rikkahub-backup 据验收报告上一轮已删；
  本轮 SSH 只读复核被网络规则拦截，现状未实机确认，未对服务器做任何改动。
- 富媒体：工具 Schema 字段声明弱、Mermaid 分支压平、表格自动转换有损、开关只管生成不管渲染，
  已记录待后续专项；真机覆盖升级与性能 A/B 未测（CI 有签名覆盖升级与 Android 8 仪器化门禁）。
- 未合并 master（会触发自动发布门禁）、未改版本号、未发布 Release。
