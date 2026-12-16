package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import me.rerere.rikkahub.data.document.SelectionRewrite
import java.util.Locale
import kotlin.uuid.Uuid

/**
 * RM3-008 选区局部改写的模型调用。只把用户授权的选区文本和改写要求发给模型，
 * 返回值经 [SelectionRewrite.normalizeModelOutput] 清理后交给调用方做范围受限替换。
 */
class SelectionRewriteHandler(
    private val providerManager: ProviderManager,
    private val usageRecorder: UsageRecorder,
) {
    suspend fun rewriteSelection(
        settings: Settings,
        selectedText: String,
        instruction: String,
        modelId: Uuid = settings.chatModelId,
    ): String = withContext(Dispatchers.IO) {
        require(selectedText.isNotBlank()) { "选区为空，无法改写" }
        val model = settings.providers.findModelById(modelId)
            ?: error("请先选择可用于改写的模型")
        val provider = model.findProvider(settings.providers)
            ?: error("找不到所选模型的服务商")
        val prompt = SelectionRewrite.buildSelectionRewritePrompt(
            selectedText = selectedText,
            instruction = instruction,
            locale = Locale.getDefault().getDisplayName(Locale.ENGLISH),
        )
        val result = usageRecorder.wrap(
            providerManager.getProviderByType(provider),
            UsageTag(UsageSource.TRANSLATION),
        ).generateText(
            providerSetting = provider,
            messages = listOf(UIMessage.user(prompt)),
            params = TextGenerationParams(model = model),
        )
        val rewritten = SelectionRewrite.normalizeModelOutput(result.message.toText())
        check(rewritten.isNotBlank()) { "模型没有返回可用的改写结果" }
        rewritten
    }
}