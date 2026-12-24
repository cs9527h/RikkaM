package me.rerere.rikkahub.data.ai.rm4

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ProviderSetting
import kotlin.math.max
import kotlin.time.Duration

/** RM4 调度模式。默认与 3.6.x 的加权路由兼容；4.0 新增按任务能力调度。 */
@Serializable
enum class Rm4RoutingMode {
    /** 优先主模型原生能力；主模型不满足任务能力时才调度辅助模型。 */
    AUTO,
    /** 在满足能力的模型里优先总价最低，主模型并列时优先主模型。 */
    ECONOMY,
    /** 在满足能力的模型里优先能力质量分最高。 */
    QUALITY,
    /** 只允许主模型，不调用任何辅助模型。 */
    PRIMARY_ONLY,
    /** 只允许用户显式指定的模型。 */
    MANUAL,
}

@Serializable
enum class Rm4TaskKind {
    TEXT_CHAT,
    DEEP_REASONING,
    VISION_ANALYSIS,
    OCR,
    IMAGE_GENERATION,
    IMAGE_EDIT,
    DOCUMENT_PARSING,
    WEB_SEARCH,
    IMAGE_SEARCH,
    LOCAL_DRAWING,
    STRUCTURED_UI,
}

/** 从真实 Model 字段推导的能力快照；不发起网络请求，不猜 API Key。 */
data class Rm4ModelCapabilities(
    val modelType: ModelType,
    val inputModalities: Set<Modality>,
    val outputModalities: Set<Modality>,
    val reasoning: Boolean,
    val tools: Boolean,
    val vision: Boolean,
    val ocr: Boolean,
    val imageGeneration: Boolean,
    val imageEditing: Boolean,
    val documentParsing: Boolean,
    val webSearch: Boolean,
    val structuredUi: Boolean,
) {
    fun supports(kind: Rm4TaskKind): Boolean = when (kind) {
        Rm4TaskKind.TEXT_CHAT, Rm4TaskKind.STRUCTURED_UI, Rm4TaskKind.LOCAL_DRAWING -> modelType == ModelType.CHAT
        Rm4TaskKind.DEEP_REASONING -> modelType == ModelType.CHAT && reasoning
        Rm4TaskKind.VISION_ANALYSIS -> modelType == ModelType.CHAT && vision
        Rm4TaskKind.OCR -> modelType == ModelType.CHAT && (ocr || vision)
        Rm4TaskKind.IMAGE_GENERATION -> imageGeneration
        Rm4TaskKind.IMAGE_EDIT -> imageEditing
        Rm4TaskKind.DOCUMENT_PARSING -> modelType == ModelType.CHAT && documentParsing
        Rm4TaskKind.WEB_SEARCH, Rm4TaskKind.IMAGE_SEARCH -> modelType == ModelType.CHAT && tools
    }
}

data class Rm4ModelEntry(val model: Model, val provider: ProviderSetting)

/**
 * 能力注册表：按模型字段与已知型号命名做确定性推导，并缓存结果。
 * 缓存键包含模型 id、型号、模态、能力、工具集合与上下文长度，模型被编辑后自动失效。
 */
object Rm4CapabilityRegistry {
    private data class CacheEntry(val fingerprint: String, val capabilities: Rm4ModelCapabilities)

    private val cache = java.util.concurrent.ConcurrentHashMap<String, CacheEntry>()

    fun capabilities(model: Model): Rm4ModelCapabilities {
        val key = model.id.toString()
        val fingerprint = fingerprint(model)
        cache[key]?.takeIf { it.fingerprint == fingerprint }?.let { return it.capabilities }
        val built = detect(model)
        cache[key] = CacheEntry(fingerprint, built)
        return built
    }

    fun clearCache() = cache.clear()

    private fun fingerprint(model: Model): String = buildString {
        append(model.modelId).append('|').append(model.displayName).append('|')
        append(model.type).append('|')
        append(model.inputModalities.joinToString(",") { it.name }).append('|')
        append(model.outputModalities.joinToString(",") { it.name }).append('|')
        append(model.abilities.joinToString(",") { it.name }).append('|')
        append(model.tools.joinToString(",") { it::class.simpleName.orEmpty() }).append('|')
        append(model.contextLength)
    }

    private fun detect(model: Model): Rm4ModelCapabilities {
        val name = "${model.modelId} ${model.displayName}".lowercase()
        val input = model.inputModalities.toSet()
        val output = model.outputModalities.toSet()
        val hasImageInput = Modality.IMAGE in input
        val nameIsVision = listOf(
            "deepseek-vl", "deepseek-vision", "deepseek-flash", "gpt-4o", "gpt-4.1", "gpt-5",
            "gemini", "claude-3", "claude-4", "qwen-vl", "qwen2.5-vl", "qwen3-vl", "qwen-omni",
            "glm-4v", "glm-4.1v", "kimi-vl", "internvl", "pixtral", "llava", "minicpm-v",
        ).any { name.contains(it) }
        val vision = hasImageInput || nameIsVision
        val ocr = vision || listOf("ocr", "paddleocr", "dots", "got-ocr", "nougat").any { name.contains(it) }
        val imageOutput = Modality.IMAGE in output || BuiltInTools.ImageGeneration in model.tools
        val nameIsImage = listOf(
            "dall-e", "gpt-image", "qwen-image", "wanx", "flux", "imagen", "seedream",
            "seededit", "cogview", "stable-diffusion", "midjourney",
        ).any { name.contains(it) }
        val imageGeneration = model.type == ModelType.IMAGE || imageOutput || nameIsImage
        val imageEditing = imageGeneration && listOf(
            "edit", "inpaint", "kontext", "qwen-image-edit", "seededit", "gpt-image-1",
        ).any { name.contains(it) }
        val documentParsing = vision || listOf("document", "pdf", "mineru", "docling", "qwen-vl", "gpt-4o", "gemini").any { name.contains(it) }
        val reasoning = ModelAbility.REASONING in model.abilities ||
            listOf("reasoner", "-r1", "o1", "o3", "o4", "thinking").any { name.contains(it) }
        val tools = model.type == ModelType.CHAT && (ModelAbility.TOOL in model.abilities || model.tools.isNotEmpty())
        return Rm4ModelCapabilities(
            modelType = model.type,
            inputModalities = input,
            outputModalities = output,
            reasoning = reasoning,
            tools = tools,
            vision = model.type == ModelType.CHAT && vision,
            ocr = model.type == ModelType.CHAT && ocr,
            imageGeneration = imageGeneration,
            imageEditing = imageEditing,
            documentParsing = model.type == ModelType.CHAT && documentParsing,
            webSearch = tools || BuiltInTools.Search in model.tools,
            structuredUi = model.type == ModelType.CHAT,
        )
    }
}

/** 无模型调用启发式：根据用户输入与附件识别任务类型。宁可判为通用文本，不无意义地并发多个模型。 */
object Rm4TaskDetector {
    private val imageEditPatterns = listOf(
        "改图", "修改图片", "编辑图片", "修图", "抠图", "去掉背景", "去背景", "消除", "换背景", "换个背景", "换一下背景",
        "edit image", "edit this image", "inpaint", "remove background", "outpaint",
    )
    private val imageGenPatterns = listOf(
        "生成图片", "画一张", "画一幅", "帮我画", "生成一张", "作图", "出图", "设计一张海报", "生成图像",
        "generate image", "draw me", "create an image", "make a picture", "text to image",
    )
    private val imageSearchPatterns = listOf(
        "搜图", "找一张图片", "找张图片", "图片搜索", "搜一张图", "reverse image", "image search", "find an image of",
    )
    private val ocrPatterns = listOf("识别文字", "提取文字", "ocr", "识别图中文字", "转写图片", "识别这张图里的字")
    private val documentPatterns = listOf("解析文档", "解析pdf", "总结这份pdf", "读取文档", "document parsing")
    private val reasoningPatterns = listOf(
        "证明", "推导", "详细推理", "逐步分析", "论证", "数学证明",
        "prove that", "derive ", "step by step reasoning",
    )

    fun detect(text: String, hasImageAttachment: Boolean = false, hasDocumentAttachment: Boolean = false): Rm4TaskKind {
        val normalized = text.trim().lowercase()
        return when {
            imageEditPatterns.any { normalized.contains(it) } ||
                (hasImageAttachment && imageGenPatterns.any { normalized.contains(it) }) -> Rm4TaskKind.IMAGE_EDIT
            imageGenPatterns.any { normalized.contains(it) } -> Rm4TaskKind.IMAGE_GENERATION
            imageSearchPatterns.any { normalized.contains(it) } -> Rm4TaskKind.IMAGE_SEARCH
            ocrPatterns.any { normalized.contains(it) } -> Rm4TaskKind.OCR
            documentPatterns.any { normalized.contains(it) } || hasDocumentAttachment -> Rm4TaskKind.DOCUMENT_PARSING
            hasImageAttachment -> Rm4TaskKind.VISION_ANALYSIS
            reasoningPatterns.any { normalized.contains(it) } -> Rm4TaskKind.DEEP_REASONING
            else -> Rm4TaskKind.TEXT_CHAT
        }
    }
}

data class Rm4Budget(val limit: Double, val currency: Currency)

data class Rm4TaskRequest(
    val kind: Rm4TaskKind,
    val estimatedInputTokens: Int = 0,
    val estimatedOutputTokens: Int = 1_024,
    val budget: Rm4Budget? = null,
    val primaryModelId: kotlin.uuid.Uuid? = null,
    val manualModelId: kotlin.uuid.Uuid? = null,
    val allowFallback: Boolean = true,
)

data class Rm4ModelCandidate(
    val model: Model,
    val provider: ProviderSetting,
    val capabilities: Rm4ModelCapabilities,
    val eligible: Boolean,
    val reasons: List<String>,
    val estimatedCost: Double?,
    val currency: Currency?,
    val qualityScore: Double,
    val score: Double,
)

data class Rm4RouteDecision(
    val selected: Rm4ModelCandidate?,
    val fallbacks: List<Rm4ModelCandidate>,
    val candidates: List<Rm4ModelCandidate>,
    val mode: Rm4RoutingMode,
    val explanation: String,
)

object Rm4IntelligenceRouter {
    fun route(
        entries: List<Rm4ModelEntry>,
        mode: Rm4RoutingMode,
        request: Rm4TaskRequest,
    ): Rm4RouteDecision {
        val candidates = entries.map { entry -> evaluate(entry, request) }.sortedWith(
            compareByDescending<Rm4ModelCandidate> { it.eligible }.thenByDescending { it.score }
        )
        val eligible = candidates.filter { it.eligible }
        val primary = eligible.firstOrNull { it.model.id == request.primaryModelId }
        val manual = eligible.firstOrNull { it.model.id == request.manualModelId }

        val selected = when (mode) {
            Rm4RoutingMode.PRIMARY_ONLY, Rm4RoutingMode.MANUAL -> when (mode) {
                Rm4RoutingMode.PRIMARY_ONLY -> eligible.firstOrNull { it.model.id == request.primaryModelId }
                else -> manual
            }
            Rm4RoutingMode.AUTO -> if (primary != null && primary.capabilities.supports(request.kind)) primary else {
                eligible.maxByOrNull { it.score }
            }
            Rm4RoutingMode.ECONOMY -> eligible.minWithOrNull(
                compareBy<Rm4ModelCandidate> { it.estimatedCost ?: Double.MAX_VALUE }
                    .thenByDescending { it.model.id == request.primaryModelId }
                    .thenByDescending { it.score }
            )
            Rm4RoutingMode.QUALITY -> eligible.maxWithOrNull(compareBy<Rm4ModelCandidate> { it.qualityScore }.thenBy { -(it.estimatedCost ?: 0.0) })
        }
        val fallbacks = if (request.allowFallback && mode != Rm4RoutingMode.PRIMARY_ONLY && mode != Rm4RoutingMode.MANUAL) {
            eligible.filter { it.model.id != selected?.model?.id }.take(3)
        } else emptyList()
        val explanation = when {
            selected == null && mode == Rm4RoutingMode.PRIMARY_ONLY -> "仅主模型模式：主模型不满足 ${request.kind} 能力"
            selected == null && mode == Rm4RoutingMode.MANUAL -> "手动指定模式：指定模型缺失或不满足 ${request.kind} 能力"
            selected == null -> "没有满足 ${request.kind} 能力的可用模型"
            else -> "选择 ${selected.model.displayName}（模式 $mode，任务 ${request.kind}）：${capabilitySummary(selected.capabilities)}" +
                (selected.estimatedCost?.let { "，估算费用 ${formatCost(it, selected.currency)}" } ?: "，费用未配置")
        }
        return Rm4RouteDecision(selected, fallbacks, candidates, mode, explanation)
    }

    private fun evaluate(entry: Rm4ModelEntry, request: Rm4TaskRequest): Rm4ModelCandidate {
        val caps = Rm4CapabilityRegistry.capabilities(entry.model)
        val reasons = mutableListOf<String>()
        if (!caps.supports(request.kind)) reasons += "不支持 ${request.kind}"
        if (request.kind != Rm4TaskKind.IMAGE_GENERATION && request.kind != Rm4TaskKind.IMAGE_EDIT) {
            val need = request.estimatedInputTokens + request.estimatedOutputTokens
            if (need > entry.model.contextLength) reasons += "上下文 $need 超过模型上限 ${entry.model.contextLength}"
        }
        val cost = estimateCost(entry.model, request)
        val currency = entry.model.pricing?.currency
        val budget = request.budget
        if (budget != null) {
            if (cost == null) reasons += "设置了预算但模型未配置价格"
            else if (currency != budget.currency) reasons += "价格币种 ${currency?.code} 与预算币种 ${budget.currency.code} 不一致"
            else if (cost > budget.limit) reasons += "估算费用 ${formatCost(cost, currency)} 超出预算 ${formatCost(budget.limit, budget.currency)}"
        }
        val quality = qualityScore(caps, request.kind)
        val costScore = if (cost == null || cost <= 0.0) 0.5 else max(0.0, 1.0 / (1.0 + cost * 10.0))
        return Rm4ModelCandidate(
            model = entry.model,
            provider = entry.provider,
            capabilities = caps,
            eligible = reasons.isEmpty(),
            reasons = reasons,
            estimatedCost = cost,
            currency = currency,
            qualityScore = quality,
            score = quality * 0.7 + costScore * 0.3,
        )
    }

    private fun estimateCost(model: Model, request: Rm4TaskRequest): Double? {
        val p = model.pricing ?: return null
        if (!p.isConfigured) return null
        return p.inputPerMillion * request.estimatedInputTokens / 1_000_000.0 +
            p.outputPerMillion * request.estimatedOutputTokens / 1_000_000.0
    }

    private fun qualityScore(caps: Rm4ModelCapabilities, kind: Rm4TaskKind): Double {
        var score = 3.0
        if (caps.reasoning) score += 0.8
        if (caps.tools) score += 0.5
        if (caps.vision) score += 0.5
        if (caps.imageEditing) score += 0.8
        if (caps.imageGeneration) score += 0.5
        if (caps.webSearch) score += 0.3
        when (kind) {
            Rm4TaskKind.DEEP_REASONING -> if (caps.reasoning) score += 1.5
            Rm4TaskKind.VISION_ANALYSIS, Rm4TaskKind.OCR, Rm4TaskKind.DOCUMENT_PARSING -> if (caps.vision) score += 1.0
            Rm4TaskKind.IMAGE_EDIT -> if (caps.imageEditing) score += 1.5
            Rm4TaskKind.IMAGE_GENERATION -> if (caps.imageGeneration) score += 1.0
            Rm4TaskKind.WEB_SEARCH, Rm4TaskKind.IMAGE_SEARCH -> if (caps.tools) score += 1.0
            else -> Unit
        }
        return score.coerceIn(0.0, 10.0)
    }

    private fun capabilitySummary(caps: Rm4ModelCapabilities): String = buildList {
        if (caps.vision) add("视觉")
        if (caps.ocr) add("OCR")
        if (caps.reasoning) add("推理")
        if (caps.tools) add("工具")
        if (caps.imageGeneration) add("生图")
        if (caps.imageEditing) add("改图")
        if (caps.documentParsing) add("文档")
    }.joinToString("/").ifBlank { "文本" }

    private fun formatCost(value: Double, currency: Currency?): String =
        "${currency?.symbol ?: ""}${"%.6f".format(value)}"
}

/** 费用台账：只在内存中按会话聚合已声明的估算费用，不替代真实 UsageRecorder。 */
class Rm4CostLedger {
    private val records = mutableListOf<Entry>()

    data class Entry(val key: String, val cost: Double, val currency: Currency)

    @Synchronized
    fun record(key: String, cost: Double?, currency: Currency?) {
        if (cost == null || currency == null) return
        records += Entry(key, cost, currency)
    }

    @Synchronized
    fun total(currency: Currency): Double = records.filter { it.currency == currency }.sumOf { it.cost }

    @Synchronized
    fun remaining(limit: Double, currency: Currency): Double = (limit - total(currency)).coerceAtLeast(0.0)

    @Synchronized
    fun clear() = records.clear()
}

sealed interface Rm4Coalesced<T> {
    data class Fresh<T>(val value: T) : Rm4Coalesced<T>
    data class Reused<T>(val value: T, val fromInFlight: Boolean) : Rm4Coalesced<T>
}

/**
 * 重复请求合并 + TTL 结果缓存。同一 key 的并发调用共享一次真实执行；
 * 失败/取消不缓存，下一次重新尝试。
 */
class Rm4RequestCoalescer<K, V>(
    private val maxEntries: Int = 64,
    private val ttl: Duration = Duration.ZERO,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private data class Cached<V>(val value: V, val expiresAt: Long)

    private val mutex = Mutex()
    private val inFlight = mutableMapOf<K, CompletableDeferred<V>>()
    private val cache = LinkedHashMap<K, Cached<V>>(16, 0.75f, true)

    private sealed interface Entry<out V> {
        data class Hit<V>(val value: V) : Entry<V>
        data class Wait<V>(val deferred: CompletableDeferred<V>) : Entry<V>
        data class Lead<V>(val deferred: CompletableDeferred<V>) : Entry<V>
    }

    suspend fun run(key: K, block: suspend () -> V): Rm4Coalesced<V> {
        val entry: Entry<V> = mutex.withLock {
            val cached = cache[key]?.takeIf { it.expiresAt > clock() }
            if (cached != null) {
                Entry.Hit(cached.value)
            } else {
                if (cache.containsKey(key)) cache.remove(key)
                val current = inFlight[key]
                if (current != null) {
                    Entry.Wait(current)
                } else {
                    val own = CompletableDeferred<V>()
                    inFlight[key] = own
                    Entry.Lead(own)
                }
            }
        }
        return when (entry) {
            is Entry.Hit -> Rm4Coalesced.Reused(entry.value, fromInFlight = false)
            is Entry.Wait -> Rm4Coalesced.Reused(entry.deferred.await(), fromInFlight = true)
            is Entry.Lead -> execute(key, block, entry.deferred)
        }
    }

    private suspend fun execute(
        key: K,
        block: suspend () -> V,
        own: CompletableDeferred<V>,
    ): Rm4Coalesced<V> {
        return try {
            val value = block()
            own.complete(value)
            mutex.withLock {
                inFlight.remove(key)
                if (ttl.inWholeMilliseconds > 0) {
                    cache[key] = Cached(value, clock() + ttl.inWholeMilliseconds)
                    while (cache.size > maxEntries) cache.remove(cache.entries.first().key)
                }
            }
            Rm4Coalesced.Fresh(value)
        } catch (e: CancellationException) {
            mutex.withLock { inFlight.remove(key) }
            own.cancel(e)
            throw e
        } catch (e: Throwable) {
            mutex.withLock { inFlight.remove(key) }
            own.completeExceptionally(e)
            throw e
        }
    }
}
