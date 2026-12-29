# RikkaM 4.4.1 维护候选测试与验收证据

状态：**维护候选（未发布）**。4.4.0 保持为线上正式版；未合并 master、未发布 4.4.1、未修改官网 / README / 应用内正式更新信息。

## 代码与门禁基线

- 分支：`feat/rm-4.4.1-stability`，PR #880（Draft）；版本 `4.4.1 / versionCode 126`，`com.rikkahub.mate`。
- 覆盖升级与性能证据 run：`52512058823`（head `66643c448`，应用源码与最终文档提交一致）。
  - `Build signed RM4 candidate` job `162460016096`：success；artifact `18141126539`（`RM4-release-candidate-apk`）。
  - `Verify signed in-place upgrade from 0.2.4` job `162461508784`：success；artifact `18139789333`（`RM4-release-candidate-upgrade-screens`）。
  - `Verify signed upgrade from 4.4.0, About smoke and perf comparison` job `162461508782`：success；artifact `18140712816`（`RM441-upgrade-perf-screens`）。
- Android 签名候选：`RikkaM-4.4.1.apk` **19,758,877 B**（< 25,000,000 B），SHA-256 **`7f9ed9e0c7c1a2d7384936e5168a6cf65abe327b2a8c0992912500d414f921d6`**，`com.rikkahub.mate` 4.4.1 / 126，minSdk 26，ABI `arm64-v8a x86_64`，V2 signer `CN=Rikkahub-M, OU=Mate, O=Rikkahub-M, L=Beijing, C=CN`，证书 SHA-256 `e4b90a5f274074e2d8dbfa4d68226c0941635b6792716b89fd805a2318f2c94a`（与 4.4.0 正式版同签名）。产物 `APK_SIGNING.txt` / `SHA256SUMS.txt` / `APK_SIZE.md` 随 artifact 保存。
- 本地 Python 全量契约：`python3 -m unittest discover -s scripts -p 'test_*.py'` → **620 tests OK**。
- RM-072 修复覆盖：`python3 scripts/ci/audit_fix_coverage.py --base v2.5.0 --head HEAD --strict` → **PASS — 158 个修复型提交均带测试或显式豁免**（新增 `71aa2b569` 映射到 `PageSurfaceCoverageTest` 与 `scripts/test_rm441_contracts.py`）。

## 覆盖升级与真实数据保留

1. **0.2.4 → 4.4.1**（同包名、同签名 `adb install -r`，API35 x86_64 模拟器，非真机）：
   - artifact `18139789333`：`signed-upgrade-data.json` `status=passed`，`version_before=10` → `version_after=126`；旧 `databases/mate_liyu_v1.db`、`files/upgrade-contract/` 与 `files/legacy-mate-backup/` 文件 SHA-256 全部保留一致。
2. **4.4.0 → 4.4.1**（同签名原位覆盖，API35 x86_64 模拟器，非真机）：
   - artifact `18140712816`：`upgrade-data.json` `status=passed`，`before_probe_found=true`、`probe_found=true`、`problems=[]`；升级前后 `rikka_hub` `user_version=47`，`ConversationEntity=1`、`message_node=1`、`message_fts_content=1` 及全部普通表行数未减少。
   - 探针对照：`baseline-probe-typed.png`（4.4.0 输入 `rm441upgradeprobe…`）与 `baseline-probe-sent.png`（4.4.0 长按发送后出现消息气泡）；随后拉取真实 Room DB（`rikka_hub` + WAL/SHM）确认探针落库，再升级并拉取 DB 确认探针仍在。
   - 校验脚本对 Room FTS5 虚表 `message_fts` 在宿主 Python SQLite 报 `no such tokenizer: simple` 做了显式跳过（仅统计其 shadow 表 `message_fts_content` 等），不依赖 Android 自定义 tokenizer；有 FTS5 虚表回归用例。
3. **关于页真实截图与深链冒烟**（4.4.1 上执行 `am start -W -a VIEW -d "rikkahub://update/4.4.1"`）：
   - `about-4.4.1.png` 显示 `About`、`RikkaM`、`4.4.1`、`versionCode 126 · Check for updates`，未闪退；
   - `about-activity.txt` 断言 `topResumedActivity`/`ResumedActivity` 仍为 `com.rikkahub.mate/me.rerere.rikkahub.RouteActivity`。

## 界面截图证据（真实签名候选 APK，API35 模拟器）

- UI 工作流 `ui-screenshots.yml` run `52510273123`（head `c6a19d644`）job `162454031952` success，artifact `18139138392`；截图归档见 `docs/rm441/screenshots/`：
  - `chat-new-empty.png`、`chat-sent.png`、`chat-new-empty-light.png`、`chat-large-font-2.0.png`：真实聊天首屏、输入、发送气泡、浅色与 2.0 字号。
  - `gradient-toggle-on.png`：Assistant Settings → Default Assistant → Basic Settings 滚动到底，由真实点击启用 `Gradient Background`（开关为 ON）。
  - `gradient-chat.png`：启用渐变背景后返回聊天页的真实截图；顶栏透明、无 4.4.0 的白色遮挡带。
  - `about-4.4.1.png`：关于页真实截图。
- 这些截图仅作为模拟器真实渲染证据；不等于真机人工验收或 73 路由逐页走查，边界见 `PAGE_MATRIX.md` 与 `REMAINING_BLOCKERS.md`。

## 4.4.1 实际修复的失败项

- `Rm4RichMediaToolTest`：上游 schema 访问从 `InputSchema.properties` 改为 `inputSchema` 映射/对象访问，补齐 `booleanOrNull` import；保留原有断言强度（详见 `FINDINGS.md`）。
- `ManagedFilePreviewDialogTest`：修复导出按钮启用状态与异步导出状态更新，保留原断言。
- `ManagedPdfNavigationTest`：修复 PDF 页面加载失败态、翻页（含失败后离开）、资源释放与测试同步，不靠延长超时。
- 维护期自行发现并修复的 4.4.0 遗留缺陷：F-441-001..012（见 `FINDINGS.md`），含关于页两条真实闪退路径 `%`/`versionCode` 类型、`EmojiBurstHost` 空场无限帧循环、渐变背景顶栏白色遮挡、WebView 资源 Lint、覆盖升级取证脚本缺陷。
- 上游同步：`559c1dafc`（Google Schema 白名单）、`4768fe365`（skill-creator 远程工作区保护）、`26c320077` 流式解码修复；`179cf36be`/`7b028a40c` 等暂缓并登记。

## 未验证 / 保留阻塞

见 `REMAINING_BLOCKERS.md`、`../rm440/DEBT_CLEANUP.md`：真实模型 API / TTFT / Token 账单、真机性能与耗电、TalkBack、九语言母语审校、独立第三方审查、全 73 路由人工逐页走查未完成；历史记忆 noAnswer 5/20 误召回与 UI i18n 债务保留。上述均**不计为完成**。
