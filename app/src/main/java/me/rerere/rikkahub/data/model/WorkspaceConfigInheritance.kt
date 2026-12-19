package me.rerere.rikkahub.data.model

/** RM3-033：项目配置继承预览的一条可见规则。 */
data class WorkspaceInheritanceItem(
    val id: String,
    val title: String,
    val source: String,
    val effectiveValue: String,
    val changeImpact: String,
)

/** 与 UI/数据库解耦的助手配置摘要，便于纯函数测试继承与影响说明。 */
data class AssistantInheritanceSummary(
    val name: String,
    val hasSystemPrompt: Boolean,
    val allowsConversationPromptOverride: Boolean,
    val memoryEnabled: Boolean,
    val writeToProjectMemory: Boolean,
    val useGlobalMemory: Boolean,
    val enabledSkills: Int,
    val localTools: Int,
    val mcpServers: Int,
)

data class WorkspaceInheritanceSummary(
    val name: String,
    val isSsh: Boolean,
    val shellReady: Boolean,
    val toolApprovalOverrides: Int,
)

/**
 * 生成项目提示词、记忆与权限的继承顺序与变更影响说明。
 * 只描述真实生效顺序，不做隐藏推断；没有绑定助手时明确提示尚未生效。
 */
object WorkspaceConfigInheritance {
    fun build(
        workspace: WorkspaceInheritanceSummary,
        assistants: List<AssistantInheritanceSummary>,
    ): List<WorkspaceInheritanceItem> {
        val names = assistants.joinToString("、") { it.name.ifBlank { "未命名助手" } }
        val promptSummary = when {
            assistants.isEmpty() -> "尚未绑定助手"
            assistants.any { it.allowsConversationPromptOverride } && assistants.any { it.hasSystemPrompt } ->
                "会话系统提示词（允许时）> 助手系统提示词；未填写的助手仅使用工具与记忆规则"
            assistants.any { it.allowsConversationPromptOverride } ->
                "会话系统提示词（允许时）覆盖助手提示词"
            assistants.any { it.hasSystemPrompt } -> "助手系统提示词；未填写的助手仅使用工具与记忆规则"
            else -> "助手未填写系统提示词，仅使用工具与记忆规则"
        }
        val memorySummary = if (assistants.isEmpty()) {
            "尚未绑定助手"
        } else {
            assistants.joinToString("；") { assistant ->
                val scope = when {
                    !assistant.memoryEnabled -> "记忆关闭"
                    assistant.writeToProjectMemory && !assistant.useGlobalMemory -> "写入项目库"
                    assistant.useGlobalMemory -> "使用全局共享库"
                    else -> "使用助手私有库"
                }
                "${assistant.name.ifBlank { "未命名助手" }}：$scope"
            }
        }
        val toolSummary = if (assistants.isEmpty()) {
            "尚未绑定助手；项目工具审批覆盖 ${workspace.toolApprovalOverrides} 项"
        } else {
            "技能 ${assistants.sumOf { it.enabledSkills }} · 本地工具 ${assistants.sumOf { it.localTools }} · " +
                "MCP ${assistants.sumOf { it.mcpServers }}；项目工具审批覆盖 ${workspace.toolApprovalOverrides} 项"
        }
        val workspacePrompt = when {
            !workspace.shellReady -> "工作区 shell 未就绪：不注入工作区提示"
            workspace.isSsh -> "SSH 工作区提示（不读取本机工作区指令）"
            else -> "工作区提示 + AGENTS.md（~/.agents → /workspace → 会话当前目录）"
        }
        return listOf(
            WorkspaceInheritanceItem(
                id = "system_prompt",
                title = "系统提示词",
                source = "会话 > 助手${if (names.isNotBlank()) "（$names）" else ""}",
                effectiveValue = promptSummary,
                changeImpact = "修改只影响之后发出的请求，已生成的历史消息与缓存前缀不回溯改写。",
            ),
            WorkspaceInheritanceItem(
                id = "workspace_prompt",
                title = "工作区提示词",
                source = "助手绑定的项目：${workspace.name.ifBlank { "未命名项目" }}",
                effectiveValue = workspacePrompt,
                changeImpact = "项目提示与 AGENTS.md 追加在系统提示末尾；变更影响所有绑定本项目的助手新请求。",
            ),
            WorkspaceInheritanceItem(
                id = "memory_scope",
                title = "记忆作用域",
                source = "助手开关 + 项目绑定",
                effectiveValue = memorySummary,
                changeImpact = "切换到项目库不会搬运旧私有记忆；关闭记忆只停止后续注入与整理。",
            ),
            WorkspaceInheritanceItem(
                id = "tool_permissions",
                title = "工具与权限",
                source = "助手授权 + 项目审批覆盖",
                effectiveValue = toolSummary,
                changeImpact = "项目审批覆盖优先于工具默认审批规则；仅影响本项目内后续工具调用。",
            ),
        )
    }
}
