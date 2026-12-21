package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.data.ai.UsageTag
import me.rerere.rikkahub.data.ai.agents.AgentConcurrencyGate
import me.rerere.rikkahub.data.ai.agents.AgentResourceLocks
import me.rerere.rikkahub.data.ai.agents.AgentRolePolicy
import me.rerere.rikkahub.data.ai.agents.AgentRoleProfile
import me.rerere.rikkahub.data.ai.agents.DelegatedTask
import me.rerere.rikkahub.data.ai.agents.DelegationRegistry
import me.rerere.rikkahub.data.ai.agents.DelegationStatus
import me.rerere.rikkahub.data.ai.agents.SubAgentDelegator
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.model.Assistant
import kotlin.uuid.Uuid

/** 内置角色：与父 Agent 同模型、无工具，用于不需要专门配置的委派。 */
const val SUB_AGENT_WORKER_ROLE = "worker"

private const val SUB_AGENT_SYSTEM_PROMPT =
    "You are a sub-agent executing one delegated objective. " +
        "You have NO tools: answer from the objective and input only. " +
        "Reply with a single JSON object and nothing else — no prose, no markdown fence. " +
        "Put the answer under \"result\" and any caveat under \"notes\"."

/**
 * RM3-054/055/057：把子 Agent 委派真正接进生产链路。
 *
 * 角色策略由用户已配置的助手派生：每个助手是一个角色，模型沿用该助手的模型，
 * **工具白名单恒为空**——子 Agent 只能推理，不能读写、不能发消息、不能调 MCP，
 * 这是最小权限，也避免子 Agent 绕过父 Agent 的审批与授权边界。
 *
 * 并发上限、角色级并发、共享资源锁、超时、结果大小与 JSON 校验都由
 * [SubAgentDelegator] / [AgentConcurrencyGate] / [AgentResourceLocks] 承担，
 * 这里只负责把「真实模型调用」作为执行器交给它们。
 */
/**
 * 从用户已配置的助手派生委派角色。
 *
 * 工具白名单恒为空：子 Agent 只能推理，不能读写、不能发消息、不能调 MCP。
 * 这是最小权限，也避免子 Agent 绕过父 Agent 的审批与授权边界。
 */
internal fun buildSubAgentRoleProfiles(
    settings: Settings,
    parentAssistant: Assistant,
): List<AgentRoleProfile> = buildList {
    add(
        AgentRoleProfile(
            roleId = SUB_AGENT_WORKER_ROLE,
            modelId = parentAssistant.chatModelId?.toString(),
            allowedTools = emptySet(),
            maxConcurrentTasks = 2,
        )
    )
    settings.assistants.forEach { assistant ->
        add(
            AgentRoleProfile(
                roleId = assistant.id.toString(),
                modelId = assistant.chatModelId?.toString(),
                allowedTools = emptySet(),
                maxConcurrentTasks = 1,
            )
        )
    }
}

fun createSubAgentTools(
    settings: Settings,
    parentAssistant: Assistant,
    parentConversationId: String,
    providerManager: ProviderManager,
    usageRecorder: UsageRecorder,
    gate: AgentConcurrencyGate = AgentConcurrencyGate(maxConcurrent = 4),
    registry: DelegationRegistry = DelegationRegistry(),
    locks: AgentResourceLocks = AgentResourceLocks(),
): List<Tool> {
    val policy = AgentRolePolicy(
        defaultModelId = null,
        roles = buildSubAgentRoleProfiles(settings, parentAssistant),
    )

    val executor: suspend (DelegatedTask) -> String = { task ->
        // 共享资源锁：同一角色的并发委派串行化，避免把同一个模型的配额打满。
        locks.withLock("subagent:${task.childRoleId}") {
            val modelId = policy.modelFor(task.childRoleId, parentAssistant.chatModelId?.toString())
                ?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                ?: settings.chatModelId
            val model = settings.providers.findModelById(modelId)
                ?: error("子 Agent 没有可用模型，请先在设置里选择模型")
            val provider = model.findProvider(settings.providers)
                ?: error("找不到所选模型的服务商")
            val prompt = buildString {
                append("Objective:\n").append(task.objective).append("\n\n")
                append("Input (JSON):\n").append(task.inputJson)
            }
            val result = usageRecorder.wrap(
                providerManager.getProviderByType(provider),
                UsageTag(UsageSource.CHAT),
            ).generateText(
                providerSetting = provider,
                messages = listOf(
                    UIMessage.system(SUB_AGENT_SYSTEM_PROMPT),
                    UIMessage.user(prompt),
                ),
                params = TextGenerationParams(model = model),
            )
            result.message.toText()
        }
    }

    val delegator = SubAgentDelegator(policy = policy, gate = gate, registry = registry, executor = executor)

    return listOf(
        Tool(
            name = "delegate_subagent",
            description = "Delegate one self-contained objective to a sub-agent and get a JSON result back. " +
                "The sub-agent has NO tools and cannot read or change anything: give it everything it needs " +
                "in objective and input. Use role \"$SUB_AGENT_WORKER_ROLE\" unless the user configured a " +
                "dedicated assistant role. allowedTools must be empty.",
            parameters = {
                InputSchema.Obj(
                    properties = buildJsonObject {
                        put("role", buildJsonObject {
                            put("type", "string")
                            put("description", "Role id: \"$SUB_AGENT_WORKER_ROLE\" or an assistant id")
                        })
                        put("objective", buildJsonObject {
                            put("type", "string")
                            put("description", "What the sub-agent must answer, ≤2000 characters")
                        })
                        put("inputJson", buildJsonObject {
                            put("type", "object")
                            put("description", "Structured input for the sub-agent; defaults to {}")
                        })
                        put("timeoutMs", buildJsonObject {
                            put("type", "integer")
                            put("description", "Timeout in milliseconds, 1..600000; defaults to 60000")
                        })
                        put("allowedTools", buildJsonObject {
                            put("type", "array")
                            put("description", "Must be empty: sub-agents never get tools")
                        })
                    },
                    required = listOf("role", "objective"),
                )
            },
            needsApproval = { false },
            execute = { args ->
                val params = args.jsonObject
                val role = params["role"]?.jsonPrimitive?.contentOrNullSafe().orEmpty()
                val objective = params["objective"]?.jsonPrimitive?.contentOrNullSafe().orEmpty()
                val inputJson = (params["inputJson"] as? JsonObject)?.toString() ?: "{}"
                val timeoutMs = params["timeoutMs"]?.jsonPrimitive?.contentOrNullSafe()?.toLongOrNull() ?: 60_000L
                val allowedTools = (params["allowedTools"] as? kotlinx.serialization.json.JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNullSafe() }
                    .orEmpty()

                val result = delegator.delegate(
                    DelegatedTask(
                        parentAgentId = parentConversationId,
                        childRoleId = role,
                        objective = objective,
                        inputJson = inputJson,
                        allowedTools = allowedTools,
                        timeoutMs = timeoutMs,
                    )
                )
                listOf(UIMessagePart.Text(buildJsonObject {
                    put("taskId", result.taskId)
                    put("status", result.status.name)
                    put("ok", result.status == DelegationStatus.COMPLETED)
                    result.outputJson?.let { put("output", it) }
                    result.error?.let { put("error", it) }
                    put("durationMs", result.durationMs)
                }.toString()))
            },
        )
    )
}

private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullSafe(): String? =
    runCatching { content }.getOrNull()
