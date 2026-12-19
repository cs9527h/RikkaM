package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.core.merge
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.ui.StreamChunk
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import kotlin.uuid.Uuid

/**
 * RM3-004 生产接线：把 [ParallelResponseCoordinator] 接到真实模型调用上。
 *
 * 每个分支独立流式、独立取消、独立用量；用量经 [UsageRecorder] 落库（来源 PARALLEL）。
 * 这里只做「同一提示词、多个模型」的回答对比，不写会话历史，也不触碰工具与执行守卫。
 */
class ParallelAnswerService(
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
    private val settingsStore: SettingsStore,
) {
    private val coordinator = ParallelResponseCoordinator()

    val states: StateFlow<Map<String, ParallelBranchState>> get() = coordinator.states

    fun cancel(branchId: String): Boolean = coordinator.cancel(branchId)

    fun cancelAll() = coordinator.cancelAll()

    fun comparison(specs: List<ParallelBranchSpec>): List<ParallelComparisonRow> = coordinator.comparison(specs)

    /**
     * 启动并行回答。模型不存在或没有可用提供商时抛错，调用方负责提示用户。
     * 同一批 [modelIds] 去重后按顺序生成分支，分支 id 稳定为 `branch-<modelId>`。
     */
    suspend fun start(
        scope: CoroutineScope,
        prompt: String,
        modelIds: List<Uuid>,
    ): List<ParallelBranchSpec> {
        val trimmed = prompt.trim()
        require(trimmed.isNotEmpty()) { "prompt must not be blank" }
        val settings = settingsStore.awaitLoaded()
        val specs = modelIds.distinct().mapNotNull { modelId ->
            val model = settings.findModelById(modelId) ?: return@mapNotNull null
            if (model.findProvider(settings.providers) == null) return@mapNotNull null
            ParallelBranchSpec(
                branchId = "branch-${model.id}",
                label = model.displayName.ifBlank { model.modelId },
                modelId = model.id.toString(),
            )
        }
        require(specs.isNotEmpty()) { "no usable model for parallel answers" }
        coordinator.start(scope, specs) { spec, onDelta ->
            runBranch(spec, trimmed, onDelta)
        }
        return specs
    }

    private suspend fun runBranch(
        spec: ParallelBranchSpec,
        prompt: String,
        onDelta: suspend (String) -> Unit,
    ): ParallelBranchOutcome {
        val settings = settingsStore.awaitLoaded()
        val model = settings.findModelById(Uuid.parse(spec.modelId))
            ?: error("model_missing")
        val provider = model.findProvider(settings.providers)
            ?: error("provider_missing")
        val wrapped = usageRecorder.wrap(
            providerManager.getProviderByType(provider),
            UsageTag(UsageSource.PARALLEL),
        )
        val text = StringBuilder()
        var usage: TokenUsage? = null
        wrapped.streamText(
            providerSetting = provider,
            messages = listOf(UIMessage.user(prompt)),
            params = backgroundTextGenerationParams(model, Uuid.random()),
        ).collect { chunk ->
            when (chunk) {
                is StreamChunk.TextDelta -> {
                    text.append(chunk.text)
                    onDelta(chunk.text)
                }
                is StreamChunk.Usage -> usage = usage.merge(chunk.usage)
                else -> Unit
            }
        }
        return ParallelBranchOutcome(
            text = text.toString(),
            usage = ParallelTokenUsage(
                inputTokens = usage?.promptTokens ?: 0,
                outputTokens = usage?.completionTokens ?: 0,
            ),
        )
    }
}
