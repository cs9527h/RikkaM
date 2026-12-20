package me.rerere.rikkahub.ui.pages.parallel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import me.rerere.ai.provider.Model
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.ParallelAnswerService
import me.rerere.rikkahub.data.ai.ParallelAnswerTranscript
import me.rerere.rikkahub.data.ai.ParallelBranchSpec
import me.rerere.rikkahub.data.ai.ParallelBranchState
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.data.repository.ConversationRepository
import kotlin.uuid.Uuid

/** RM3-004 并行回答页面状态：提示词、模型选择、分支规格与错误提示。 */
class ParallelAnswerVM(
    private val service: ParallelAnswerService,
    private val settingsStore: SettingsStore,
    private val conversationRepository: ConversationRepository,
) : ViewModel() {
    val states = service.states

    var prompt by mutableStateOf("")
        private set
    var models by mutableStateOf<List<Model>>(emptyList())
        private set
    var selectedModelIds by mutableStateOf<List<Uuid>>(emptyList())
        private set
    var specs by mutableStateOf<List<ParallelBranchSpec>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var isRunning by mutableStateOf(false)
        private set

    /** 写回会话的结果：非空即已成功，UI 用它显示「打开会话」。 */
    var savedConversationId by mutableStateOf<Uuid?>(null)
        private set
    var saveError by mutableStateOf<String?>(null)
        private set
    var isSaving by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { settings ->
                val available = settings.providers.flatMap { it.models }
                models = available
                selectedModelIds = selectedModelIds.filter { id -> available.any { it.id == id } }
            }
        }
    }

    fun onPromptChange(value: String) {
        prompt = value
    }

    fun toggleModel(modelId: Uuid) {
        selectedModelIds = if (modelId in selectedModelIds) {
            selectedModelIds - modelId
        } else {
            selectedModelIds + modelId
        }
    }

    fun start() {
        if (isRunning) return
        error = null
        saveError = null
        savedConversationId = null
        viewModelScope.launch {
            isRunning = true
            try {
                specs = service.start(viewModelScope, prompt, selectedModelIds)
            } catch (failure: Throwable) {
                error = failure.message ?: failure::class.java.simpleName
            } finally {
                isRunning = false
            }
        }
    }

    fun cancel(branchId: String) {
        service.cancel(branchId)
    }

    fun cancelAll() {
        service.cancelAll()
    }

    fun comparison() = service.comparison(specs)

    /**
     * 当前这批分支的会话文本形态。状态来自协调器，规格（标签/模型）来自本次启动，
     * 按 branchId 对齐；缺规格的分支丢弃，不造假标签。
     */
    fun transcript(): List<ParallelAnswerTranscript.Branch> {
        val byId = specs.associateBy { it.branchId }
        return service.states.value.values
            .sortedBy { it.startedAtMs }
            .mapNotNull { state ->
                val spec = byId[state.branchId] ?: return@mapNotNull null
                when (state) {
                    is ParallelBranchState.Running -> ParallelAnswerTranscript.Branch(
                        label = spec.label,
                        modelId = spec.modelId,
                        status = "RUNNING",
                        text = state.partialText,
                    )

                    is ParallelBranchState.Completed -> ParallelAnswerTranscript.Branch(
                        label = spec.label,
                        modelId = spec.modelId,
                        status = "COMPLETED",
                        text = state.text,
                        usageTokens = state.usage.totalTokens,
                        durationMs = state.durationMs,
                    )

                    is ParallelBranchState.Failed -> ParallelAnswerTranscript.Branch(
                        label = spec.label,
                        modelId = spec.modelId,
                        status = "FAILED",
                        text = "",
                        durationMs = state.durationMs,
                    )

                    is ParallelBranchState.Cancelled -> ParallelAnswerTranscript.Branch(
                        label = spec.label,
                        modelId = spec.modelId,
                        status = "CANCELLED",
                        text = state.partialText,
                        durationMs = state.durationMs,
                    )
                }
            }
    }

    fun canSave(): Boolean = ParallelAnswerTranscript.saveable(transcript()).isNotEmpty()

    /**
     * RM3-004：把对比结果写回一条新会话——用户提示词 + 每个有内容的分支一条助手消息。
     *
     * 失败/取消且没有正文的分支不写入，免得聊天页出现空气泡；分支头里带着模型与状态，
     * 用户回看时能分清每段回答是谁给的。
     */
    fun saveToConversation() {
        if (isSaving || savedConversationId != null) return
        val branches = ParallelAnswerTranscript.saveable(transcript())
        if (branches.isEmpty()) {
            saveError = "没有可用内容"
            return
        }
        val text = prompt
        viewModelScope.launch {
            isSaving = true
            saveError = null
            try {
                val settings = settingsStore.awaitLoaded()
                val messageNodes = buildList {
                    add(
                        UIMessage(
                            role = MessageRole.USER,
                            parts = listOf(UIMessagePart.Text(text.trim())),
                        ).toMessageNode()
                    )
                    branches.forEach { branch ->
                        add(
                            UIMessage(
                                role = MessageRole.ASSISTANT,
                                parts = listOf(
                                    UIMessagePart.Text(ParallelAnswerTranscript.branchText(branch))
                                ),
                            ).toMessageNode()
                        )
                    }
                }
                val conversation = Conversation(
                    assistantId = settings.getCurrentAssistant().id,
                    title = ParallelAnswerTranscript.title(text),
                    messageNodes = messageNodes,
                )
                conversationRepository.insertConversation(conversation)
                savedConversationId = conversation.id
            } catch (failure: Throwable) {
                saveError = failure.message ?: failure::class.java.simpleName
            } finally {
                isSaving = false
            }
        }
    }
}
