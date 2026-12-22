package me.rerere.rikkahub.data.ai.transformers

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderManager
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.common.cache.LruCache
import me.rerere.common.cache.SingleFileCacheStore
import me.rerere.common.util.formatExceptionForLog
import me.rerere.common.util.runCatchingCancellable
import me.rerere.rikkahub.data.ai.UsageRecorder
import me.rerere.rikkahub.data.ai.UsageSource
import me.rerere.rikkahub.data.ai.UsageTag
import me.rerere.rikkahub.data.ai.rm4.Rm4Budget
import me.rerere.rikkahub.data.ai.rm4.Rm4CapabilityRegistry
import me.rerere.rikkahub.data.ai.rm4.Rm4IntelligenceRouter
import me.rerere.rikkahub.data.ai.rm4.Rm4ModelEntry
import me.rerere.rikkahub.data.ai.rm4.Rm4RoutingMode
import me.rerere.rikkahub.data.ai.rm4.Rm4TaskKind
import me.rerere.rikkahub.data.ai.rm4.Rm4TaskRequest
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4LocalOcrEngine
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4OcrPackManager
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.findProvider
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.io.File
import kotlin.time.Duration.Companion.days

private const val TAG = "OcrTransformer"

object OcrTransformer : InputMessageTransformer, KoinComponent {
    private val cache by lazy {
        val context = get<Context>()
        val json = Json { allowStructuredMapKeys = true }
        val store = SingleFileCacheStore(
            file = File(context.cacheDir, "ocr_cache.json"),
            keySerializer = String.serializer(),
            valueSerializer = String.serializer(),
            json = json
        )
        LruCache(
            capacity = 64,
            store = store,
            deleteOnEvict = true,
            preloadFromStore = true,
            expireAfterWriteMillis = 3.days.inWholeMilliseconds,
        )
    }

    override suspend fun transform(
        ctx: TransformerContext,
        messages: List<UIMessage>,
    ): List<UIMessage> {
        if (ctx.model.inputModalities.contains(Modality.IMAGE)) {
            return messages
        }

        val hasImages = messages.any { message ->
            message.parts.any { it is UIMessagePart.Image && it.url.startsWith("file:") }
        }
        if (!hasImages) return messages

        return withContext(Dispatchers.IO) {
            try {
                ctx.processingStatus.value = "正在识别图片..."
                messages.map { message ->
                    message.copy(
                        parts = message.parts.map { part ->
                            when {
                                part is UIMessagePart.Image && part.url.startsWith("file:") -> {
                                    UIMessagePart.Text(performOcr(part, ctx))
                                }

                                else -> part
                            }
                        }
                    )
                }
            } finally {
                ctx.processingStatus.value = null
            }
        }
    }

    suspend fun performOcr(part: UIMessagePart.Image): String = performOcr(part, null)

    private suspend fun performOcr(part: UIMessagePart.Image, ctx: TransformerContext?): String = runCatchingCancellable {
        // Check cache first
        cache.get(part.url)?.let { cachedResult ->
            Log.i(TAG, "performOcr: using cached result")
            return cachedResult
        }

        // 已安装离线 OCR 资源包时优先本地识别：不联网、不消耗服务商额度；失败再回退远程模型。
        tryLocalOcr(part)?.let { localResult ->
            cache.put(part.url, localResult)
            return localResult
        }

        val settings = get<SettingsStore>().settingsFlow.value
        val selection = resolveOcrModel(settings, ctx) ?: return "[Image]"
        val model = selection.first
        val providerSetting = selection.second
        val provider = get<UsageRecorder>().wrap(
            get<ProviderManager>().getProviderByType(providerSetting),
            UsageTag(UsageSource.OCR),
        )
        val result = provider.generateText(
            providerSetting = providerSetting,
            messages = listOf(
                UIMessage.system(settings.ocrPrompt.ifBlank { me.rerere.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT }),
                UIMessage(
                    role = MessageRole.USER,
                    parts = listOf(UIMessagePart.Image(part.url))
                )
            ),
            params = TextGenerationParams(
                model = model,
                customHeaders = model.customHeaders,
                customBody = model.customBodies,
            ),
        )
        val content = result.message.toText().ifBlank { "[ERROR, OCR failed]" }
        Log.i(TAG, "performOcr: completed")
        val ocrResult = wrapOcrResult(content)

        // Cache the result
        cache.put(part.url, ocrResult)
        return ocrResult
    }.getOrElse {
        Log.w(TAG, formatExceptionForLog("ocr.generate", it))
        "[ERROR, OCR failed]"
    }

    private fun wrapOcrResult(content: String): String = """
        <image_file_ocr>
           $content
        </image_file_ocr>
        * The image_file_ocr tag contains a description of an image that the user uploaded to you, not the user's prompt.
    """.trimIndent()

    private suspend fun tryLocalOcr(part: UIMessagePart.Image): String? {
        if (!part.url.startsWith("file:")) return null
        val context = get<Context>()
        if (!Rm4OcrPackManager.isInstalled(context)) return null
        val file = Uri.parse(part.url).path?.let(::File) ?: return null
        if (!file.isFile) return null
        return Rm4LocalOcrEngine.recognize(context, file).fold(
            onSuccess = { result ->
                Log.i(TAG, "performOcr: local offline pack succeeded")
                wrapOcrResult(
                    "【本地 OCR · 离线】识别置信度 ${result.confidence}%（未调用云端模型）\n${result.text}"
                )
            },
            onFailure = { error ->
                Log.w(TAG, formatExceptionForLog("ocr.local", error))
                null
            },
        )
    }

    /**
     * 优先使用设置中显式指定的 OCR 模型；未指定或该模型已删除/不支持图片时，
     * 按 RM4 能力路由从已启用提供商里挑选一个具备 OCR/视觉能力的辅助模型。
     * PRIMARY_ONLY / MANUAL 模式不擅自调用辅助模型，保持用户的严格模型选择。
     */
    private fun resolveOcrModel(
        settings: Settings,
        ctx: TransformerContext?,
    ): Pair<Model, me.rerere.ai.provider.ProviderSetting>? {
        val configured = settings.findModelById(settings.ocrModelId)
        if (configured != null && Rm4CapabilityRegistry.capabilities(configured).let { it.ocr || it.vision }) {
            configured.findProvider(settings.providers)?.let { return configured to it }
        }
        val routing = ctx?.assistant?.modelRouting
        val mode = routing?.rm4Mode
        if (mode == Rm4RoutingMode.PRIMARY_ONLY || mode == Rm4RoutingMode.MANUAL) return null
        // 没有主请求上下文时无法确认隐私授权与主服务商，宁可不调用辅助模型。
        if (ctx == null) return null
        val mainProviderId = ctx.model.findProvider(settings.providers)?.id
        val allowCrossProvider = routing?.allowCrossProviderVision == true
        val entries = settings.providers
            .filter { it.enabled && (allowCrossProvider || it.id == mainProviderId) }
            .flatMap { provider ->
                provider.models
                    .filter { it.type == ModelType.CHAT }
                    .map { model -> Rm4ModelEntry(model, provider) }
            }
        if (entries.isEmpty()) return null
        val budget = ctx?.assistant?.modelRouting?.budgetPerRequest?.let {
            Rm4Budget(it, ctx.assistant.modelRouting.budgetCurrency)
        }
        val decision = Rm4IntelligenceRouter.route(
            entries = entries,
            mode = Rm4RoutingMode.AUTO,
            request = Rm4TaskRequest(
                kind = Rm4TaskKind.OCR,
                budget = budget,
                primaryModelId = ctx?.model?.id,
            ),
        )
        val selected = decision.selected ?: return null
        Log.i(TAG, "OCR model auto selection: ${decision.explanation}")
        return selected.model to selected.provider
    }
}
