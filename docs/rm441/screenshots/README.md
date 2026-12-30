# 截图与界面证据

以下均为真实签名候选 APK（4.4.1/126）在 API35 x86_64 模拟器运行产生的真实截图，不是设计图或合成图：

- `about-4.4.1.png`：4.4.0→4.4.1 签名覆盖升级后，通过 `rikkahub://update/4.4.1` 深链打开关于页（显示 4.4.1 / versionCode 126，未闪退；由 `scripts/rm441/verify-440-441.sh` 生成）。
- `baseline-probe-sent.png`：4.4.0 基线上真实长按发送探针消息后的聊天气泡；对应 Room DB 探针升级前后均保留。
- `chat-new-empty.png` / `chat-sent.png` / `chat-new-empty-light.png` / `chat-large-font-2.0.png`：4.4.1 聊天首屏空态、发送气泡、浅色与 2.0 字号（`ui-screenshots.yml`，run `52510273123`，artifact `18139138392`）。
- `gradient-toggle-on.png`：助手设置 → Default Assistant → Basic Settings 滚动到底，真实点击开启 `Gradient Background` 后开关为 ON。
- `gradient-chat.png`：启用渐变背景后返回聊天页的真实截图；状态栏/顶栏下方为连续渐变，顶栏透明、无 4.4.0 的白色遮挡带。

截图只作为模拟器渲染证据，不等同于真机人工验收、九语言母语审校或全部 73 个路由逐页走查；覆盖边界见 `../PAGE_MATRIX.md` 与 `../REMAINING_BLOCKERS.md`。