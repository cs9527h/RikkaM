# RikkaM 4.4.1 页面验收矩阵

路由总数：**73**；真实像素渲染覆盖 9 页，深链模拟器冒烟 1 页，截图覆盖聊天主流程、关于页、渐变背景开关与聊天页。

| 页面 | 真实渲染/专门测试 | androidTest 引用 | 截图证据 | 状态 |
|---|---|---|---|---|
| `Chat` | — | ChatAdaptiveFoldStateTest, ChatDraftSwitchWhileGeneratingTest, ChatMessageTimeRowLayoutTest, ComposeCompositionLeakTest | ui-screenshots run 52510273123：空态/输入/发送/浅色/2.0 字号，以及 gradient-chat.png（真实启用渐变背景后顶栏透明） | 自动渲染/截图有证据 |
| `ShareHandler` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `History` | PageSurfaceCoverageTest | PageSurfaceCoverageTest | — | 自动渲染/截图有证据 |
| `Browser` | — | BrowserTakeoverInstrumentedTest | — | 有仪器化用例引用，未逐页截图 |
| `Favorite` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Assistant` | PageSurfaceCoverageTest | PageSurfaceCoverageTest | ui-screenshots run 52510273123：Assistant Settings 列表真实导航截图 | 自动渲染/截图有证据 |
| `AssistantDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `AssistantBasic` | — | — | gradient-toggle-on.png（滚动到底真实开启 Gradient Background 开关） | 自动渲染/截图有证据 |
| `AssistantPrompt` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `MemoryCenter` | — | RepeatedPageEntryLeakTest | — | 有仪器化用例引用，未逐页截图 |
| `MemoryFile` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `AssistantRequest` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `AssistantMcp` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `AssistantLocalTool` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `AssistantInjections` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Translator` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Setting` | PageSurfaceCoverageTest（4 主题/字号组合真实像素渲染） | PageSurfaceCoverageTest, RepeatedPageEntryLeakTest | — | 自动渲染/截图有证据 |
| `Backup` | PageSurfaceCoverageTest | PageSurfaceCoverageTest | — | 自动渲染/截图有证据 |
| `ImageGen` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `MediaCreationSessions` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `MediaCreation` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WebView` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingTheme` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingPreferences` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingPreferencesTheme` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingPreferencesNotification` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingPreferencesGeneral` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingPreferencesUI` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingPreferencesNetwork` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingProvider` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `MateChangelog` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingProviderDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingModels` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingDailyQuote` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingAbout` | PageSurfaceCoverageTest + 4.4.0→4.4.1 深链模拟器冒烟与截图 | PageSurfaceCoverageTest | verify-440-441.sh：about-4.4.1.png（显示 4.4.1 / versionCode 126） | 自动渲染/截图有证据 |
| `SettingDeveloper` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `AutomationCenter` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `ParallelAnswer` | PageSurfaceCoverageTest | PageSurfaceCoverageTest | — | 自动渲染/截图有证据 |
| `SettingTelemetryStats` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingRequestDiagnostics` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Feedback` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `FeedbackCompose` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `FeedbackDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `FeedbackAdmin` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `FeedbackAdminDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingSearch` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingSearchDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingSpeech` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingMedia` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingMediaProviderDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingPresets` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingMcp` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingMcpDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `QuickStart` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingFiles` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SettingWeb` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Debug` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Log` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Extensions` | PageSurfaceCoverageTest | PageSurfaceCoverageTest | — | 自动渲染/截图有证据 |
| `QuickMessages` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Prompts` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Skills` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Workspaces` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WorkspaceDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WorkspaceGenUi` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WorkspaceProjectTasks` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WorkspaceProjectArtifacts` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WorkspaceTerminal` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WorkspaceSshEditor` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `WorkspaceFileEditor` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `SkillDetail` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `MessageSearch` | — | — | — | 仅编译/路由存在，需人工截图走查 |
| `Stats` | PageSurfaceCoverageTest | PageSurfaceCoverageTest | — | 自动渲染/截图有证据 |

## 边界与阻塞

- 本矩阵由真实 `Screen` 路由、androidTest 源码引用和截图脚本自动生成；没有证据的页面明确标注需要人工截图走查，不虚报“全页面截图完成”。
- 已知 4.4.0 关于页闪退已有真实页面渲染 + 深链模拟器冒烟与 about-4.4.1.png 覆盖。
- 真机/平板/折叠屏手动点击全量交互、TalkBack 与九语言母语审校仍需外部环境验收。
