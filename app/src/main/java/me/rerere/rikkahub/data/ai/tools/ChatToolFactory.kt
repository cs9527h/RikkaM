package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.agents.AgentPlanStore
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.ai.tools.local.buildWereadTools
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.utils.DiagnosticsMetrics
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceMemoryAccess
import me.rerere.rikkahub.data.repository.ProjectArtifactRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.repository.projectMemoryUnavailable
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.workspace.WorkspaceShellStatus
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "ChatToolFactory"
private const val MAX_TOOL_OUTPUT_CHARS = 32 * 1024
private const val TOOL_OUTPUT_PREVIEW_CHARS = 4 * 1024

// 搜索结果的体积由用户设置的结果数决定，且结果列表 UI 与引用跳转都依赖完整的 JSON 结构，不参与截断
// rich_media 的信封同样要原样保留：内联渲染从 output 反解 document，截断成文件指针后本地组件读不到、
// 会退化成普通工具步骤。文档本身已被 Rm4RichProtocol 的块数/字段/字节上限约束，不存在无界输出风险。
internal val TOOLS_WITHOUT_OUTPUT_TRUNCATION = setOf("search_web", "search_images", "rich_media")

internal fun shouldUseExternalWebSearch(assistant: Assistant, model: Model): Boolean {
    return assistant.enableWebSearch && BuiltInTools.Search !in model.tools
}

/** Keep the selected library fixed for the life of a tool set. No fallback on revocation. */
internal suspend fun createChatMemoryTools(
    assistant: Assistant,
    memoryRepository: MemoryRepository,
    projectMemoryAccess: WorkspaceMemoryAccess,
): List<Tool> {
    if (!assistant.enableMemory) return emptyList()
    // 项目模式但项目已被删除/未绑定：不注册任何记忆工具，尤其不能拿私有库顶上。
    if (assistant.projectMemoryUnavailable) return emptyList()
    val assignedProject = assistant.workspaceId?.takeUnless { assistant.useGlobalMemory }
    val writeProject = assignedProject?.takeIf { assistant.writeToProjectMemory }?.toString()
    val maxReadTokens = assistant.memoryRecallTokenBudget.coerceIn(500, 4_000)
    return buildList {
        if (writeProject == null || projectMemoryAccess.isLive(writeProject)) {
            val tools = buildMemoryTools(
                memoryRepository,
                assistant.memoryId,
                maxReadTokens = maxReadTokens,
                maxListedFiles = 40,
            )
            addAll(if (writeProject ==
                null) {
                tools
            } else {
                tools.map { it.whileProjectLive(writeProject, projectMemoryAccess) }
            })
        }
        if (assignedProject != null) {
            buildProjectMemoryReadToolIfAvailable(
                repository = memoryRepository,
                assistant = assistant,
                maxReadTokens = maxReadTokens,
                workspaceExists = { projectMemoryAccess.isLive(it.toString()) },
            )?.let { add(it.whileProjectLive(assignedProject.toString(), projectMemoryAccess)) }
        }
    }
}

private fun Tool.whileProjectLive(projectId: String, access: WorkspaceMemoryAccess): Tool =
    copy(execute = { args ->
        // Tool sets are frozen across steps and approval resumption. Order the bounded tool
        // operation with local project deletion, without redirecting to a different scope.
        access.whileLive(projectId) { execute(args) }
            ?: listOf(UIMessagePart.Text(buildJsonObject {
                put("error", "This workspace no longer exists. Its memory is unavailable.")
            }.toString()))
    })

class InvalidMcpServerNamesException(val names: List<String>) :
    IllegalStateException("Invalid MCP server names: ${names.joinToString(", ")}")

/** Creates the complete tool set for one generation run, including approval resumption. */
class ChatToolFactory(
    private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val conversationRepository: ConversationRepository,
    private val localTools: LocalTools,
    private val mcpManager: McpManager,
    private val skillManager: SkillManager,
    private val workspaceRepository: WorkspaceRepository,
    private val projectArtifactRepository: ProjectArtifactRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
) {
    suspend fun createTools(
        settings: Settings,
        assistant: Assistant,
        model: Model,
        conversationId: Uuid,
        workspaceCwd: String? = null,
    ): List<Tool> {
        val workspaceTools =
            createWorkspaceToolsIfReady(assistant.workspaceId?.toString(), workspaceCwd, conversationId)
        val tools = buildList {
            addAll(createChatMemoryTools(assistant, memoryRepository, workspaceRepository.memoryAccess))
            addAll(createAgentPlanTools(conversationId.toString(), AgentPlanStore(File(context.filesDir, "agent-plans"))))
            if (shouldUseExternalWebSearch(assistant, model)) {
                addAll(createSearchTools(settings))
            }
            val mediaBudget = assistant.modelRouting.budgetPerRequest?.let {
                me.rerere.rikkahub.data.ai.rm4.Rm4Budget(it, assistant.modelRouting.budgetCurrency)
            }
            addAll(localTools.getTools(
                options = assistant.localTools,
                mediaBudget = mediaBudget,
                requireImageApproval = !assistant.modelRouting.allowCrossProviderImageGeneration,
                imageUsageTag = me.rerere.rikkahub.data.ai.UsageTag(
                    source = me.rerere.rikkahub.data.ai.UsageSource.IMAGE_GENERATION,
                    assistantId = assistant.id,
                    conversationId = conversationId,
                ),
                richMediaEnabled = settings.displaySetting.enableRichUi,
            ))
            // 微信读书：只有在该助手的技能列表里启用了 weread、且用户已填 API Key 才装配。
            // 未授权时 buildWereadTools 返回空列表——未授权工具不进入模型上下文（不白占前缀 token）。
            if ("weread" in assistant.enabledSkills) {
                addAll(buildWereadTools { settings.wereadApiKey })
            }
            if (assistant.enableRecentChatsReference) {
                addAll(createConversationTools(conversationRepository, assistant.id))
            }
            addAll(workspaceTools)
            // RM3-054/055/057：只有显式开启的助手才拿到委派工具；关闭时模型上下文里没有它。
            if (assistant.enableSubAgents) {
                addAll(
                    createSubAgentTools(
                        settings = settings,
                        parentAssistant = assistant,
                        parentConversationId = conversationId.toString(),
                        providerManager = providerManager,
                        usageRecorder = usageRecorder,
                    )
                )
            }
            if (assistant.enabledSkills.isNotEmpty()) {
                addAll(
                    createSkillTools(
                        enabledSkills = assistant.enabledSkills,
                        allSkills = skillManager.listSkills(),
                    )
                )
            }

            val mcpTools = mcpManager.getAllAvailableTools(assistant)
            val invalidNames = mcpTools
                .map { it.second }
                .distinct()
                .filter { name -> name.isEmpty() || !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
            if (invalidNames.isNotEmpty()) {
                throw InvalidMcpServerNamesException(invalidNames)
            }
            val orderedMcpTools = McpToolInjectionPolicy.stableOrder(
                tools = mcpTools,
                serverName = { it.second },
                toolName = { it.third.name },
            )
            when (McpToolInjectionPolicy.mode(orderedMcpTools.size)) {
                McpToolInjectionPolicy.Mode.FULL -> uniqueMcpToolNames(orderedMcpTools).forEach { (fullName, entry) ->
                    val (serverId, _, tool) = entry
                    add(
                        Tool(
                            name = fullName,
                            description = tool.description ?: "",
                            parameters = { tool.inputSchema },
                            needsApproval = { tool.needsApproval },
                            // 远端 MCP 工具可能写库、发消息或改账号；恢复时不能把同一次调用重跑一遍
                            sideEffects = true,
                            execute = { mcpManager.callTool(serverId, tool.name, it.jsonObject) },
                        )
                    )
                }
                // 工具太多时不再把几十份 JSON Schema 塞进请求，改成两个元工具按需发现与调用
                McpToolInjectionPolicy.Mode.ON_DEMAND -> addAll(buildMcpOnDemandTools(mcpManager, assistant))
            }
        }
        // 过长的输出存成文件让模型用 shell 按需读取；没有 shell 时模型读不到文件，只能原样返回。
        // 文件放在本机, 只有本地 Rootfs 挂载了 /tool_outputs, 远程工作区同样读不到
        val canReadToolOutputs = workspaceTools.isNotEmpty() &&
            assistant.workspaceId?.let { workspaceRepository.getById(it.toString()) }?.capabilities()?.rootfs == true
        return if (canReadToolOutputs) tools.map(::withOutputTruncation) else tools
    }

    private fun withOutputTruncation(tool: Tool): Tool {
        if (tool.name in TOOLS_WITHOUT_OUTPUT_TRUNCATION) return tool
        val execute = tool.execute
        return tool.copy(
            execute = { args ->
                try {
                    truncateOutput(execute(args))
                } catch (t: Throwable) {
                    // #638：成功/失败次数统一由 Agent 的 ToolExecuted 事件统计（一处一次），
                    // 这里再记一遍会把每个本地工具的调用算成两次。这里只补固定错误码。
                    if (t !is kotlinx.coroutines.CancellationException) {
                        DiagnosticsMetrics.recordError(DiagnosticsMetrics.ErrorCode.TOOL_ERROR)
                    }
                    throw t
                }
            },
        )
    }

    private fun truncateOutput(output: List<UIMessagePart>): List<UIMessagePart> {
        val textParts = output.filterIsInstance<UIMessagePart.Text>()
        val totalChars = textParts.sumOf { it.text.length }
        if (totalChars <= MAX_TOOL_OUTPUT_CHARS) return output

        val fileName = "${Uuid.random()}.txt"
        Log.i(TAG, "truncateOutput: saving $totalChars chars to $fileName")
        val fullText = textParts.joinToString("\n") { it.text }
        val outputDir = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() }
        File(outputDir, fileName).writeText(fullText)

        return listOf(
            UIMessagePart.Text(
                buildString {
                    appendLine("[Tool output truncated: $totalChars characters total]")
                    appendLine("Full output saved to: /tool_outputs/$fileName")
                    appendLine("Use shell to read: `cat /tool_outputs/$fileName`")
                    appendLine("Use shell to search: `grep \"pattern\" /tool_outputs/$fileName`")
                    appendLine()
                    append(fullText.take(TOOL_OUTPUT_PREVIEW_CHARS))
                }
            )
        ) + output.filter { it !is UIMessagePart.Text }
    }

    private suspend fun createWorkspaceToolsIfReady(
        workspaceId: String?,
        cwd: String?,
        conversationId: Uuid,
    ): List<Tool> {
        if (workspaceId.isNullOrBlank()) return emptyList()
        val workspace = workspaceRepository.getById(workspaceId) ?: return emptyList()
        if (workspace.shellStatus != WorkspaceShellStatus.READY.name) {
            Log.d(
                TAG,
                "createWorkspaceToolsIfReady: skip workspace tools, workspace=$workspaceId, status=${workspace.shellStatus}"
            )
            return emptyList()
        }
        return createWorkspaceTools(
            workspaceId = workspaceId,
            workspaceRepository = workspaceRepository,
            projectArtifactRepository = projectArtifactRepository,
            cwd = cwd,
            conversationId = conversationId,
            backgroundShellManager = backgroundShellManager,
        )
    }
}
