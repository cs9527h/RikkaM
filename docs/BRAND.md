# RM 品牌与视觉规范

- 正式名称：RikkaM；简称：RM。
- 定位：为 Android 打造的开源 AI 工作空间。
- 语言风格：简洁、准确，不宣传未交付功能，不暗示官方上游身份。
- 界面：Material 3 Expressive；支持动态颜色、浅色与深色主题。
- 图标方向：独立 RM 字母组合或抽象对话符号，避免复用其他品牌标识。适配 Android adaptive icon 前景、背景和 monochrome 层，验证遮罩裁切及辨识度。
- 关于页面：突出 RM 名称、版本、项目仓库、反馈与许可证入口；保留原作者版权及适当的来源说明。
- 禁止仅凭视觉改造改变包名、签名、更新渠道或数据迁移行为。

本文件为设计规范，不代表图标资产已经替换。


## 品牌改名与无损兼容迁移（3.6.1）

- 公开品牌：`RikkaM`；GitHub 仓库：`cs9527h/RikkaM`（原 `cs9527h/Rikkahub-M`，仅改名，不重新注册旧名）。
- 公开可见处（应用内 9 语言文案、关于页、OAuth 回跳页、User-Agent、导出/保存文件名、预设目录、遥测配置地址、README、使用/开发文档、脚本默认仓库与工作流仓库条件）使用 `RikkaM`。
- **必须保留的内部兼容标识**（改名会丢用户数据、断备份/更新或破坏 Intent/WebView 兼容）：applicationId `com.rikkahub.mate`、包名 `me.rerere.rikkahub`、`rikka_hub.db`、DataStore 名、ContentProvider authority、Intent action、OAuth loopback scheme、备份 JSON 字段与备份导入、`RikkaHubApp` / `RikkahubTheme` / `RikkaHubOptions` / `Theme.Rikkahub`、WorkManager `rikkahub_mate_*` unique work 名、`WebDavConfig.path` 默认值 `Rikkahub-M_backups`（已持久化到老用户设置中）。
- **必须保留的上游署名**：上游 [RikkaHub](https://github.com/rikkahub/rikkahub) 的版权、AGPL-3.0 许可、「导入原版 RikkaHub 备份」等上游指代不得替换为自身旧名。
- **必须原样保留的历史证据**：历史 Release 与 APK 文件名（如 `Rikkahub-M-3.6.0.apk`）、历史 SHA-256、git 历史、`docs/releases/*.md`、`docs/audit`、`docs/perf`、`docs/verification`、`docs/archive`、`QUALITY_LEDGER.md` 里 `github.com/cs9527h/Rikkahub-M` 历史 run/PR/commit 链接、`dist221/`、`CHANGELOG_MATE.md` 历史条目、`scripts/verify_release_2_3_*.sh`、`LegacyRecallEngineV1156fe70.kt` 复制注释。
- **过渡期更新器兼容**：`UpdateParsing.apkName()` 为 `RikkaM-<版本>.apk`，`legacyApkName()` 为 `Rikkahub-M-<版本>.apk`；更新器解析优先正式名并兼容旧名；3.6.1 起每个 Release 与镜像同时提供双名同字节资产，旧更新器可无损升级。
- 自动化门禁：`scripts/check_brand_consistency.py`（白名单 `scripts/brand_whitelist.py`）区分上述四类，新增公开旧名或误改内部标识/历史证据都会失败。
