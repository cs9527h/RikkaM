# RM 发布规范

保留既有标签和下载地址。新正式版沿用 vMAJOR.MINOR.PATCH 标签，标题使用 `RikkaM vMAJOR.MINOR.PATCH`，正式 APK 名为 `RikkaM-MAJOR.MINOR.PATCH.apk`。预发布须明确标识，不替换既有安装包。

**过渡期双名资产（3.6.1 起）**：为让 ≤3.6.0 的旧更新器（只认 `Rikkahub-M-<版本>.apk`）仍能完成升级，同一版本同时发布 `Rikkahub-M-MAJOR.MINOR.PATCH.apk` 兼容资产；两个名称必须字节一致、共用同一 SHA-256，`SHA256SUMS.txt` 同时包含两条记录；国内镜像用硬链接保证同内容。历史 Release 的旧资产名、旧 SHA-256 与历史 tag 一律不改写、不删除。GitHub 仓库更名为 `cs9527h/RikkaM` 后旧仓库链接由 GitHub 301 重定向。

发布说明包含：版本日期、功能变化、修复、兼容性与迁移提醒、验证范围、已知问题、APK ABI 与 SHA-256。未实测内容不得宣称通过。

保持包名、签名、版本码递增和自动更新协议兼容。发布前检查 README 自动更新标记、下载来源及签名校验。不得重写历史标签或替换已发布二进制。
