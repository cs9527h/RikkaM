# 4.1.0 独立复核

以 Draft [#873](https://github.com/cs9527h/RikkaM/pull/873) 的 fcbb89091 为起点，上一版代码为 6911f23c7。未修改正式版、镜像、版本码、签名、数据库结构和遥测策略。按独立故障场景计数，同一原因的多个测试输入计一次。P1 表示可能丢失数据、耗尽资源、泄露隐私或误报计算结论。P2 表示展示或交互受损。该清单限于本次检查范围。

## 修复与复现

|级别|提交与生产文件|输入与影响|回归入口|
|---|---|---|---|
|P1|e8f31a4 PendingRestore.kt|已有 skills 子目录与恢复文件同名，会移走整个目录。现在检查目标与中断暂存目录，冲突回滚|PendingRestoreTest|
|P1|2e07fbc RequestLog.kt|Debug 构建默认构造并记录请求正文和流式内容，现默认关闭两条路径|RequestLogTest|
|P1|0008e03 Rm4NativeRichMedia.kt|原生 JSON 解码前缺少深度约束，深嵌套影响历史消息打开|Rm4NativeRichMediaTest|
|P1|0008e03 同上|不齐整表格按最宽行补齐导致内存放大，超限保留正文|同上|
|P1|0008e03 同上|未知 LaTeX 命令被剥离后参与计算，现保留公式|同上|
|P2|0008e03 同上|普通 JSON 包含 blocks 时可能被丢弃，未闭合公式会吞掉后续围栏|同上|
|P2|0008e03 同上|未闭合计算块流式阶段过早计算，现等闭合或停止|同上|
|P1|d275d5f Rm4ChartEngine.kt|无解进度表达式、无效分母、相互矛盾的已完成量会显示虚假进度，现返回错误|Rm4ChartEngineTest|
|P1|d275d5f Rm4RichProtocol.kt|负切片被悄悄过滤、总量溢出，现拒绝无效分布|同上|
|P2|d275d5f Rm4RichRenderer.kt|极小扇区被强制扩大，可能覆盖相邻扇区。限制间隙并移除最小角。缓存配色并按完整块更新测验与写作状态|需触控与小扇区目检|
|P1|da550e7 Rm4Science.kt、Rm4ScienceOperations.kt|十进制指数导致展开与对齐成本无界，逐步限制精度和标度|Rm4ScienceLimitsTest|
|P1|da550e7 Rm4RichProtocol.kt、Rm4Science.kt|中间溢出后倒数误报为零，复数零的负次幂误报成功|同上|
|P1|da550e7、f8b2aef Rm4Science.kt|极端复数除法、正态分布、微量回归的精度错误|同上|
|P1|f8b2aef Rm4Science.kt|嵌套多项式幂导致高阶展开，卷积前限制次数|同上|
|P1|b0dc0eb Rm4Interactive.kt|递归 SVG 在构造 DOM 之前无深度门禁，现限制 32 层与 1024 个元素|Rm4InteractiveTest|
|P2|b0dc0eb、9ed2426 Rm4Interactive.kt|渐变和裁剪标签大小写丢失，部分 Android 解析器不支持 Xerces 选项。保留规范名称，解析前拒绝 DTD，解析器拒绝外部实体|Rm4InteractiveTest、Rm4NativeRichMediaAcceptanceTest|

## 调用链与边界

- ChatRequestFactory 在 enableRichUi 且模型为 CHAT 时追加 Rm4RichUiPrompt，不依赖工具开关。ChatMessage 判断分段，Rm4MessageContent 按正文和流式状态准备原生内容，进度表达式直接使用本地求值器。该检查不证明各供应商都接受或遵循提示词。
- 检查 Rm4LocalOcrEngine 的 WebView 文件访问、内容访问、混合内容、请求过滤、取消及本地服务清理。未完成所有设备和外部网络的端到端验证。
- 复查 docs/acceptance/rm4-native-410 中 14 张旧截图，折叠屏仍为等待帧，英文示例混入中文，低密度横屏不能代表真实设备。旧截图仅作基线。
- 历史 6911f23c7 的 19,621,477 B、签名与升级记录仅适用于旧候选。首轮 99a2855 的 [CI](https://github.com/cs9527h/RikkaM/actions/runs/51774465917) 和 [候选](https://github.com/cs9527h/RikkaM/actions/runs/51774459448) 不覆盖后续多项式与 SVG 修复。
- 仍需独立验收真实模型、多轮导入导出和分支状态、各类科学图的误差与交互、长会话帧耗和耗电、九语与辅助功能、厂商设备、OAuth 刷新、知识库、上传下载及供应链。RM3-001 与 075 保留既有自动化结论及限制，020、079、114、115、120 继续跟踪。未修改历史 120/114 项状态。

## 首轮回归

- 16 个问题场景（P1 共 12 项，P2 共 4 项），另有一项 P3 测试数据过期。此处记录的是修复范围，不代表通过验收。
- 备份独立 JVM 修复前 11 项中 1 失败，修复后 11/11 通过。科学计算独立 JVM 修复前 5/5 失败，最终含多项式边界 6/6 通过。Kotlin 2.4.21、JUnit 4.13.2、JRE 21。独立运行仅编译目标源码与必要依赖。
- 99a2855 的 app 单测 2954 项中 1 失败、1 跳过。Rm4NativeRichMediaTest.kt 的普通 invoice JSON 因 blocks 字段被错误分段。e5066de 收紧 JSON 识别并保留断言。
- 全量 Python 脚本 514 项有 3 项失败，均涉及官网历史时间线与当前正式版固件。8e63fb8 更新临时测试数据并核验双语各 8 条，官网与原生富媒体专项重跑 38/38 通过。没有改动正式页面。
