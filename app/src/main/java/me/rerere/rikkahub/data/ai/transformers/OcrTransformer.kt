package me.rerere.rikkahub.data.ai.transformers

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4LocalOcrResult
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4OcrFusionPolicy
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
private const val OCR_REMOTE_TIMEOUT_MS = 90_000L

/**
 * 视觉/OCR 辅助调用的有效超时时间。配置缺省为 90 秒，限制在 5..300 秒，防止误配导致长时间挂起或立即取消。
 */
internal fun effectiveVisionTimeoutMs(routing: me.rerere.rikkahub.data.model.ModelRoutingConfig?): Long =
    routing?.visionTimeoutMillis() ?: OCR_REMOTE_TIMEOUT_MS

/**
 * 视觉/OCR 辅助模型调用前的费用预算硬门禁（含手动指定 OCR 模型，不能绕过单请求预算）。
 * 返回 null 表示允许调用，否则返回拒绝原因。
 */
internal fun ocrBudgetRejection(
    model: me.rerere.ai.provider.Model,
    provider: me.rerere.ai.provider.ProviderSetting,
    routing: me.rerere.rikkahub.data.model.ModelRoutingConfig?,
    primaryModelId: kotlin.uuid.Uuid?,
): String? {
    val limit = routing?.budgetPerRequest ?: return null
    val decision = Rm4IntelligenceRouter.route(
        entries = listOf(Rm4ModelEntry(model, provider)),
        mode = Rm4RoutingMode.AUTO,
        request = Rm4TaskRequest(
            kind = Rm4TaskKind.OCR,
            estimatedInputTokens = 1_024,
            estimatedOutputTokens = 1_024,
            budget = Rm4Budget(limit, routing.budgetCurrency),
            primaryModelId = primaryModelId,
        ),
    )
    if (decision.selected != null) return null
    val reasons = decision.candidates.firstOrNull()?.reasons?.joinToString("；").orEmpty()
    return if (reasons.isNotBlank()) reasons else decision.explanation
}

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

        // 已安装离线 OCR 资源包时优先本地识别：不联网、不消耗服务商额度。
        val local = tryLocalOcr(part)
        if (local != null) {
            val localOutput = formatLocalOcr(local)
            if (!Rm4OcrFusionPolicy.needsRemoteVision(local.confidence)) {
                cache.put(part.url, localOutput)
                return localOutput
            }
            // 本地置信度不足时，仅在存在已授权 OCR/视觉模型时做联合校正；失败仍回退本地结果。
            Log.i(TAG, "performOcr: local confidence=${local.confidence}, trying remote vision fusion")
            val fused = remoteOcr(part, ctx, localOutput, local.confidence)
            val output = fused ?: localOutput
            cache.put(part.url, output)
            return output
        }

        val remote = remoteOcr(part, ctx, null, null) ?: "[Image]"
        cache.put(part.url, remote)
        return remote
    }.getOrElse {
        Log.w(TAG, formatExceptionForLog("ocr.generate", it))
        "[ERROR, OCR failed]"
    }

    private suspend fun remoteOcr(
        part: UIMessagePart.Image,
        ctx: TransformerContext?,
        localText: String?,
        localConfidence: Int?,
    ): String? {
        val settings = get<SettingsStore>().settingsFlow.value
        val selection = resolveOcrModel(settings, ctx) ?: return if (localText == null) "[Image]" else null
        val model = selection.first
        val providerSetting = selection.second
        val routing = ctx?.assistant?.modelRouting
        val rejection = ocrBudgetRejection(model, providerSetting, routing, ctx?.model?.id)
        if (rejection != null) {
            Log.w(TAG, "ocr.remote blocked by budget: $rejection")
            return if (localText == null) "[Image]" else null
        }
        val timeoutMs = effectiveVisionTimeoutMs(routing)
        val provider = get<UsageRecorder>().wrap(
            get<ProviderManager>().getProviderByType(providerSetting),
            UsageTag(UsageSource.OCR),
        )
        val basePrompt = settings.ocrPrompt.ifBlank { me.rerere.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT }
        val prompt = if (localText != null) {
            "$basePrompt\n\n以下为本地离线 OCR 的低置信度结果（置信度 ${localConfidence ?: 0}%），仅供参考；请对照图片校正文字、公式、表格与电路，并说明低置信度或无法确认的区域：\n$localText"
        } else {
            basePrompt
        }
        val response = try {
            withTimeoutOrNull(timeoutMs) {
                provider.generateText(
                    providerSetting = providerSetting,
                    messages = listOf(
                        UIMessage.system(prompt),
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
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: kotlin.Throwable) {
            Log.w(TAG, formatExceptionForLog("ocr.remote", e))
            null
        }
        if (response == null) {
            Log.w(TAG, "ocr.remote timeout after ${timeoutMs}ms")
            return null
        }
        val content = response.message.toText().trim()
        if (content.isBlank()) {
            return if (localText == null) "[ERROR, OCR failed]" else null
        }
        Log.i(TAG, "performOcr: completed")
        return if (localText != null) {
            wrapOcrResult("【本地 OCR + 辅助视觉联合分析】本地 OCR 置信度 ${localConfidence ?: 0}%，已由辅助视觉模型复核\n$content")
        } else {
            wrapOcrResult(content)
        }
    }

    private fun formatLocalOcr(result: Rm4LocalOcrResult): String = buildString {
        append("【本地 OCR · 离线】识别置信度 ${result.confidence}%（未调用云端模型）")
        append("\n${result.text}")
        if (result.lines.isNotEmpty()) {
            append("\n逐行定位（像素坐标 x1,y1-x2,y2")
            if (result.imageWidth > 0 && result.imageHeight > 0) {
                append("，图像 ${result.imageWidth}x${result.imageHeight}")
            }
            append("，按自上而下顺序）：")
            result.lines.take(80).forEach { line ->
                append("\n[${line.left},${line.top}-${line.right},${line.bottom} · ${line.confidence}%] ")
                append(line.text.replace('\n', ' '))
            }
        }
    }

    private fun wrapOcrResult(content: String): String = """
        <image_file_ocr>
           $content
        </image_file_ocr>
        * The image_file_ocr tag contains a description of an image that the user uploaded to you, not the user's prompt.
    """.trimIndent()

    private suspend fun tryLocalOcr(part: UIMessagePart.Image): Rm4LocalOcrResult? {
        if (!part.url.startsWith("file:")) return null
        val context = get<Context>()
        if (!Rm4OcrPackManager.isInstalled(context)) return null
        val file = Uri.parse(part.url).path?.let(::File) ?: return null
        if (!file.isFile) return null
        return Rm4LocalOcrEngine.recognize(context, file).fold(
            onSuccess = { result ->
                Log.i(TAG, "performOcr: local offline pack succeeded")
                result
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
