# 浏览器文件上传/下载与执行接管审计（RM3-076 / RM3-077，2026-12-15）

范围：`app/src/main/java/me/rerere/rikkahub/ui/pages/browser/` 与 `ui/src/main/java/me/rerere/ui/webview/WebView.kt`。
本文件记录两件事：**RM3-076 需求原文的边界判定**，以及第二阶段安全加固的结论与已知缺口。

## 1. RM3-076 原文核对与范围判定

RM3-076 的需求原文是：**「成果可保存、打开与分享，权限与失败可解释」**。据此逐条对照：

| 原文要求 | 落地方式 | 证据 |
| --- | --- | --- |
| 成果可保存 | 下载先确认再落盘到 `filesDir/browser_downloads/`，成功后才改名成正式成果 | `BrowserFileRepository.download`、`BrowserFileStoreTest` |
| 成果可打开 | `createManagedFileOpenIntent` + FileProvider（`<files-path path="."/>`） | `BrowserPage.openSaved`、仪器化 `traceFileCanBeSharedThroughFileProvider` |
| 成果可分享 | 下载可 `exportManagedFile` 到 SAF；执行轨迹可分享（脱敏 JSONL） | `exportLauncher`、`createTraceShareIntent`、`BrowserTraceStoreTest` |
| 权限可解释 | 上传逐次弹窗授权并显示页面 `accept`；下载弹窗显示来源/体积/风险提示；持久授权失败降级为「本次有效」并如实上报计数 | `BrowserUploadConsentDialog`、`BrowserDownloadConsentDialog`、`persistUploadPermission` |
| 失败可解释 | 每条拒绝都有稳定错误码 + 中文原因（`BrowserFileDenyReason`），并写进轨迹 | `BrowserFileTransferTest`、`BrowserUploadBatchTest` |

**明确不属于 RM3-076 原文范围、本次刻意不做的两件事**：

1. **POST 表单下载**：WebView 的 `DownloadListener` 只覆盖「导航到一个可下载 URL」的 GET 场景。
   页面用 `method="post"` 提交表单触发下载时，Android WebView 不会回调 `DownloadListener`，
   拿到的响应体也无法从 Java 侧拦截。要做只能改写页面表单 / 注入 fetch 代理，属于改变网页语义的
   侵入式方案，超出「成果可保存」的要求，因此不做。
2. **断点续传（Range 请求）**：原文没有要求，现有实现是「一次连接、上限内流式写 `.part`、失败即整份丢弃」。
   加续传要引入 `.part` 元数据（ETag/Last-Modified/已收字节）、跨进程恢复和合并校验，属于新需求。

**现有 GET 下载的能力边界**（代码里同样写在 `BrowserFileRepository` 的注释上）：

- 只支持 `http` / `https`；`file:`、`content:`、`blob:`、`data:`、`intent:` 全部拒绝；
- 最多跟随 4 次重定向，超出即失败；HTTPS→HTTP 降级直接拒绝；跨域重定向不再携带 Cookie；
- 体积上限 1 GB，声明长度和流式累计双重校验；未知长度允许开下但会被流式上限截断；
- 连接超时 20 s、读取超时 30 s；取消/失败一定会删掉 `.part`；
- 不支持：POST 下载、断点续传、多段并行、需要登录态之外的自定义鉴权头。

## 2. 安全审计结论

| 面 | 结论 | 位置 |
| --- | --- | --- |
| 重定向跨域 | 跨 host/port 时丢掉 Cookie（Authorization 本来就不加），并保持丢到链尾 | `BrowserRedirectPolicy.next` / `BrowserFileRepository.open` |
| HTTPS→HTTP | 拒绝，返回 `INSECURE_DOWNGRADE` | 同上 |
| 非 web scheme | 拒绝（`SCHEME_NOT_ALLOWED`） | 同上 |
| 文件名注入 | 去掉控制字符、双向控制符（RLO）、零宽字符、引号与 `/\:*?"<>|`，只取最后一段，限制 96 字符，挡 Windows 保留名 | `BrowserFilePolicy.sanitizeFileName` |
| MIME 伪装 | 落盘前读前 512 字节嗅探：声明 image 实为 html/script → 按 `text/plain` 隔离；实为 ELF/MZ/dex → **直接拦截不落盘**；声明 image 实为 zip → `application/octet-stream` | `BrowserContentSniffer.review` |
| 压缩炸弹 | 应用内没有解压路径，压缩包**只保存不展开**，最大影响是一份受 1 GB 上限约束的磁盘占用 | `BrowserContentSniffer.ARCHIVE_NOTE` |
| 上传体积 | 上限 32 MB；拿不到大小时读前 32 MB 计数，超限立刻中止（不会读完整个文件） | `BrowserUploadSizeGuard.probe` |
| 轨迹脱敏 | URL 的 `token/access_token/key/cookie/password/session/sig/code/state…` 值替换为 `***`，fragment 整段丢弃，任意 `k=v` 敏感对也掩码；输入文本只记长度 | `BrowserTraceRedactor` |
| 目录穿越 | 台账里的文件名再解析一次 canonical 路径，必须落在下载目录内 | `BrowserFileStore.resolveExisting` |

## 3. RM3-077 的能力边界（必须写在代码里的那一条）

**WebView 没有办法强制终止已经进入渲染进程的 JS。** `stopLoading()` 只停网络加载，
`evaluateJavascript` 一旦派发就一定跑完。所以「停止」实现为协作式中断：

1. 每个脚本执行前先比对 `window.__rikkaRunToken`，令牌对不上直接返回
   `{"ok":false,"error":"RUN_CANCELLED"}`，不产生任何页面副作用；
2. 停止/接管时清空令牌，之后派发的脚本全部走上面这条短路；
3. 已经在跑的脚本等它自己结束，返回值按控制权 epoch 复核丢弃，不写成功轨迹；
4. 不可逆动作（click/navigate/upload/download）在停止后**禁止自动重放**，
   `BrowserActionCatalog.planReplay` 会把它们归入 `irreversibleDropped`。

## 4. 已知缺口

- POST 表单下载、断点续传不做（见第 1 节）。
- `takePersistableUriPermission` 只对 `ACTION_OPEN_DOCUMENT` 来源生效；其他来源拿不到持久授权时
  安静降级为「本次会话有效」，不阻塞上传。
- 轨迹是诊断信息：单文件 2 MB、最多 5 个 run、内存 200 条，超出按「保留最新」丢弃，不做长期归档。
- 未做证书固定/中间人检测：传输层信任交给系统 WebView 与 `HttpURLConnection` 默认信任链。
- 仪器化用例覆盖「真实 WebView 令牌短路、接管后不派发、真实 filesDir 落盘/轮转/FileProvider 分享、
  真实 ContentResolver 未知大小探测」；模拟器上不含真实网络下载（避免 CI 依赖外网）。

## 5. 证据清单

- JVM 单测：`BrowserAutomationRuntimeTest`(12)、`BrowserTakeoverStateMachineTest`(11)、
  `BrowserTraceStoreTest`(8)、`BrowserSecurityPolicyTest`(11)、`BrowserUploadBatchTest`(7)，
  连同第一阶段 5 个类共 88 例全绿（离线 kotlinc + 真实依赖跑 JUnit）。
- 仪器化：`BrowserTakeoverInstrumentedTest`、`BrowserFileTransferInstrumentedTest`、
  `BrowserTraceStoreInstrumentedTest`，已接入 `scripts/ci/run_instrumented_test_batch.sh` 的
  `browser` 批次，并由 `.github/workflows/daily-build.yml`（push/schedule）调用。
- 静态契约：`scripts/test_browser_transfer_and_takeover_contracts.py`（30 组，含
  「页面只允许一处 `evaluateJavascript`」「每个自动化入口都过 runtime」的入口扫描）。