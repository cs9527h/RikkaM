package me.rerere.rikkahub.data.ai.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.rerere.ai.diagnostics.RequestShape
import me.rerere.ai.diagnostics.classifyFailure
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import kotlin.uuid.Uuid

/**
 * 最近请求的脱敏诊断记录。只存在内存，最多 [MAX_ENTRIES] 条，不写盘、不上传。
 *
 * 记录来自真实生产链路（ChatRequestFactory.prepareStep / ChatService 的失败分支），
 * 不是模拟请求；页面只读这里。
 */
data class RequestDiagnosticEntry(
    val id: String = Uuid.random().toString(),
    val at: Long,
    val conversationId: String?,
    val source: String,
    val providerType: String,
    val modelId: String,
    val modelName: String?,
    val contextLength: Int,
    val abilities: List<String>,
    val inputModalities: List<String>,
    val outputModalities: List<String>,
    val shape: RequestShape,
    /** 固定分类码，例如 TIMEOUT / NETWORK / UNKNOWN；成功请求为 null */
    val failure: String? = null,
    /** 与同一会话上一次请求相比，第一条不同的消息下标（只存下标，不存正文） */
    val firstDivergence: Int? = null,
    /** 服务端返回的实际 prompt/completion token；未返回时为空 */
    val serverPromptTokens: Int? = null,
    val serverCompletionTokens: Int? = null,
    /** 分项上下文预算（图片/附件/工具/记忆），超限时带固定提示码 */
    val budget: ContextBudgetBreakdown? = null,
)

object RequestDiagnosticsStore {
    private const val MAX_ENTRIES = 30

    private val _entries = MutableStateFlow<List<RequestDiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<RequestDiagnosticEntry>> = _entries.asStateFlow()

    private val _lastRoutingExplanation = MutableStateFlow<String?>(null)
    /** RM3-106 的可解释路由结果；只保留最近一次，供诊断页查看 */
    val lastRoutingExplanation: StateFlow<String?> = _lastRoutingExplanation.asStateFlow()

    fun recordRouting(explanation: String) {
        _lastRoutingExplanation.value = explanation
    }

    fun record(
        source: String,
        conversationId: Uuid?,
        provider: ProviderSetting,
        model: Model,
        shape: RequestShape,
        at: Long = System.currentTimeMillis(),
        firstDivergence: Int? = null,
        budget: ContextBudgetBreakdown? = null,
    ) {
        val entry = RequestDiagnosticEntry(
            at = at,
            conversationId = conversationId?.toString(),
            source = source,
            providerType = provider::class.simpleName ?: "Provider",
            modelId = model.modelId,
            modelName = model.displayName,
            contextLength = model.contextLength,
            abilities = model.abilities.map { it.name },
            inputModalities = model.inputModalities.map { it.name },
            outputModalities = model.outputModalities.map { it.name },
            shape = shape,
            firstDivergence = firstDivergence,
            budget = budget,
        )
        _entries.update { (it + entry).takeLast(MAX_ENTRIES) }
    }

    /** 把失败分类挂到同一会话最近一条请求上；没有请求记录时单独留一条失败原因。 */
    fun recordFailure(
        conversationId: Uuid?,
        error: Throwable,
        at: Long = System.currentTimeMillis(),
    ) {
        val code = classifyFailure(error)
        var attached = false
        _entries.update { current ->
            val index = current.indexOfLast {
                it.conversationId == conversationId?.toString() && it.failure == null
            }
            if (index >= 0) {
                attached = true
                current.toMutableList().also { list ->
                    list[index] = list[index].copy(failure = code)
                }
            } else {
                current
            }
        }
        if (!attached) {
            _entries.update { current ->
                (current + RequestDiagnosticEntry(
                    at = at,
                    conversationId = conversationId?.toString(),
                    source = "FAILURE",
                    providerType = "Unknown",
                    modelId = "unknown",
                    modelName = null,
                    contextLength = 0,
                    abilities = emptyList(),
                    inputModalities = emptyList(),
                    outputModalities = emptyList(),
                    shape = RequestShape(
                        messageCount = 0,
                        roles = emptyMap(),
                        textParts = 0,
                        imageParts = 0,
                        documentParts = 0,
                        audioParts = 0,
                        videoParts = 0,
                        reasoningParts = 0,
                        toolCallParts = 0,
                        otherParts = 0,
                        textCharacters = 0,
                        toolDefinitionCount = 0,
                        approxTextTokens = 0,
                        maxOutputTokens = null,
                    ),
                    failure = code,
                )).takeLast(MAX_ENTRIES)
            }
        }
    }

    /**
     * 把服务端返回的实际 token 挂到同一会话最近一条还没有实测值的请求上。
     * 只记录数值，不记录任何请求内容。
     */
    fun recordActualUsage(conversationId: Uuid?, promptTokens: Int, completionTokens: Int) {
        val conversation = conversationId?.toString() ?: return
        _entries.update { current ->
            val index = current.indexOfLast {
                it.conversationId == conversation && it.serverPromptTokens == null
            }
            if (index < 0) current
            else current.toMutableList().also { list ->
                list[index] = list[index].copy(
                    serverPromptTokens = promptTokens,
                    serverCompletionTokens = completionTokens,
                )
            }
        }
    }

    fun clear() {
        _entries.value = emptyList()
    }
}
