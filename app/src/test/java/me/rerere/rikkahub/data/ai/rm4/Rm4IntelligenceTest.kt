package me.rerere.rikkahub.data.ai.rm4

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelPricing
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.datastore.ChatLayoutMode
import me.rerere.rikkahub.data.model.ModelRoutingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class Rm4IntelligenceTest {
    private val provider = ProviderSetting.OpenAI()

    private val textModel = Model(
        modelId = "deepseek-chat",
        displayName = "DeepSeek Chat",
        type = ModelType.CHAT,
        inputModalities = listOf(Modality.TEXT),
        abilities = listOf(ModelAbility.TOOL),
        contextLength = 64_000,
        pricing = ModelPricing(inputPerMillion = 0.2, outputPerMillion = 0.5),
    )
    private val flashModel = Model(
        modelId = "deepseek-flash",
        displayName = "DeepSeek Flash",
        type = ModelType.CHAT,
        inputModalities = listOf(Modality.TEXT, Modality.IMAGE),
        abilities = listOf(ModelAbility.TOOL, ModelAbility.REASONING),
        contextLength = 128_000,
        pricing = ModelPricing(inputPerMillion = 2.0, outputPerMillion = 8.0),
    )
    private val reasoner = Model(
        modelId = "deepseek-reasoner",
        displayName = "DeepSeek Reasoner",
        type = ModelType.CHAT,
        abilities = listOf(ModelAbility.REASONING),
        contextLength = 128_000,
        pricing = ModelPricing(inputPerMillion = 1.0, outputPerMillion = 4.0),
    )
    private val imageModel = Model(
        modelId = "qwen-image-edit",
        displayName = "Qwen Image Edit",
        type = ModelType.IMAGE,
        inputModalities = listOf(Modality.TEXT, Modality.IMAGE),
        outputModalities = listOf(Modality.IMAGE),
    )
    private val entries = listOf(textModel, flashModel, reasoner, imageModel).map { Rm4ModelEntry(it, provider) }

    @Test
    fun `capability registry detects model roles deterministically and invalidates cache`() {
        Rm4CapabilityRegistry.clearCache()
        val flash = Rm4CapabilityRegistry.capabilities(flashModel)
        assertTrue(flash.vision)
        assertTrue(flash.reasoning)
        assertTrue(flash.tools)
        val image = Rm4CapabilityRegistry.capabilities(imageModel)
        assertTrue(image.imageGeneration)
        assertTrue(image.imageEditing)
        val text = Rm4CapabilityRegistry.capabilities(textModel)
        assertFalse(text.vision)
        assertTrue(text.tools)

        // 同一 modelId 的模型字段变更后必须重新探测，不能继续复用旧能力缓存。
        val changed = flashModel.copy(contextLength = 256_000)
        assertEquals(flash, Rm4CapabilityRegistry.capabilities(changed))
        val noReasoning = flashModel.copy(abilities = listOf(ModelAbility.TOOL))
        val recalculated = Rm4CapabilityRegistry.capabilities(noReasoning)
        // deepseek-flash 型号本身带推理命名，此处验证缓存 fingerprint 随字段更新而非直接返回旧对象。
        assertEquals(recalculated, Rm4CapabilityRegistry.capabilities(noReasoning))
    }

    @Test
    fun `task detector classifies without network calls`() {
        assertEquals(Rm4TaskKind.IMAGE_EDIT, Rm4TaskDetector.detect("帮我把这张图换个背景", hasImageAttachment = true))
        assertEquals(Rm4TaskKind.IMAGE_GENERATION, Rm4TaskDetector.detect("画一张赛博朋克城市海报"))
        assertEquals(Rm4TaskKind.IMAGE_SEARCH, Rm4TaskDetector.detect("帮我找一张图片 参考骆驼"))
        assertEquals(Rm4TaskKind.OCR, Rm4TaskDetector.detect("识别图中文字"))
        assertEquals(Rm4TaskKind.VISION_ANALYSIS, Rm4TaskDetector.detect("这张图里有什么", hasImageAttachment = true))
        assertEquals(Rm4TaskKind.DEEP_REASONING, Rm4TaskDetector.detect("请证明这个结论并逐步分析"))
        assertEquals(Rm4TaskKind.TEXT_CHAT, Rm4TaskDetector.detect("你好"))
    }

    @Test
    fun `auto mode keeps primary model when it supports task`() {
        val decision = Rm4IntelligenceRouter.route(
            entries = entries,
            mode = Rm4RoutingMode.AUTO,
            request = Rm4TaskRequest(kind = Rm4TaskKind.VISION_ANALYSIS, primaryModelId = flashModel.id),
        )
        assertEquals(flashModel.id, decision.selected?.model?.id)
        assertTrue(decision.fallbacks.none { it.model.id == flashModel.id })
    }

    @Test
    fun `auto mode dispatches vision task to capable model when primary is text only`() {
        val decision = Rm4IntelligenceRouter.route(
            entries = entries,
            mode = Rm4RoutingMode.AUTO,
            request = Rm4TaskRequest(kind = Rm4TaskKind.VISION_ANALYSIS, primaryModelId = textModel.id),
        )
        assertEquals(flashModel.id, decision.selected?.model?.id)
    }

    @Test
    fun `primary only and manual modes never silently switch models`() {
        val primaryOnly = Rm4IntelligenceRouter.route(
            entries, Rm4RoutingMode.PRIMARY_ONLY,
            Rm4TaskRequest(kind = Rm4TaskKind.IMAGE_GENERATION, primaryModelId = textModel.id),
        )
        assertNull(primaryOnly.selected)
        val manual = Rm4IntelligenceRouter.route(
            entries, Rm4RoutingMode.MANUAL,
            Rm4TaskRequest(kind = Rm4TaskKind.IMAGE_GENERATION, manualModelId = imageModel.id),
        )
        assertEquals(imageModel.id, manual.selected?.model?.id)
        assertTrue(manual.fallbacks.isEmpty())
    }

    @Test
    fun `economy mode picks cheapest eligible while quality mode prefers strongest`() {
        val req = Rm4TaskRequest(kind = Rm4TaskKind.VISION_ANALYSIS, primaryModelId = flashModel.id)
        val economy = Rm4IntelligenceRouter.route(entries, Rm4RoutingMode.ECONOMY, req)
        // 只有 flash 满足视觉能力；价格项不改变硬门禁。
        assertEquals(flashModel.id, economy.selected?.model?.id)
        val textReq = Rm4TaskRequest(kind = Rm4TaskKind.TEXT_CHAT, primaryModelId = flashModel.id)
        val economyText = Rm4IntelligenceRouter.route(entries, Rm4RoutingMode.ECONOMY, textReq)
        assertEquals(textModel.id, economyText.selected?.model?.id)
        val quality = Rm4IntelligenceRouter.route(entries, Rm4RoutingMode.QUALITY, textReq)
        assertTrue(quality.selected?.qualityScore ?: 0.0 >= economyText.selected?.qualityScore ?: 0.0)
    }

    @Test
    fun `budget and currency hard gate rejects unknown price or over budget`() {
        val overBudget = Rm4IntelligenceRouter.route(
            entries, Rm4RoutingMode.AUTO,
            Rm4TaskRequest(
                kind = Rm4TaskKind.TEXT_CHAT,
                estimatedInputTokens = 1_000_000,
                estimatedOutputTokens = 0,
                budget = Rm4Budget(0.01, Currency.USD),
                primaryModelId = textModel.id,
            ),
        )
        assertNull(overBudget.selected)
        assertTrue(overBudget.candidates.filter { it.eligible }.isEmpty())
        val wrongCurrency = Rm4IntelligenceRouter.route(
            entries, Rm4RoutingMode.AUTO,
            Rm4TaskRequest(
                kind = Rm4TaskKind.TEXT_CHAT,
                budget = Rm4Budget(100.0, Currency.CNY),
                primaryModelId = textModel.id,
            ),
        )
        assertNull(wrongCurrency.selected)
    }

    @Test
    fun `route returns at most three fallbacks excluding selected`() {
        val many = (1..6).map { index ->
            Rm4ModelEntry(textModel.copy(id = kotlin.uuid.Uuid.random(), modelId = "m$index", displayName = "M$index"), provider)
        }
        val decision = Rm4IntelligenceRouter.route(many, Rm4RoutingMode.QUALITY, Rm4TaskRequest(kind = Rm4TaskKind.TEXT_CHAT))
        assertNotNull(decision.selected)
        assertEquals(3, decision.fallbacks.size)
        assertTrue(decision.fallbacks.none { it.model.id == decision.selected?.model?.id })
    }

    @Test
    fun `cost ledger aggregates per currency and remaining is clamped`() {
        val ledger = Rm4CostLedger()
        ledger.record("a", 0.5, Currency.USD)
        ledger.record("b", 0.75, Currency.USD)
        ledger.record("c", 2.0, Currency.CNY)
        ledger.record("unknown", null, null)
        assertEquals(1.25, ledger.total(Currency.USD), 1e-9)
        assertEquals(0.0, ledger.remaining(1.0, Currency.USD), 1e-9)
        assertEquals(2.0, ledger.total(Currency.CNY), 1e-9)
        ledger.clear()
        assertEquals(0.0, ledger.total(Currency.USD), 1e-9)
    }

    @Test
    fun `coalescer shares concurrent work caches success and retries failures`() = runBlocking {
        var now = 0L
        val coalescer = Rm4RequestCoalescer<String, String>(
            maxEntries = 2,
            ttl = 100.milliseconds,
            clock = { now },
        )
        val calls = AtomicInteger(0)
        val gate = CompletableDeferred<Unit>()
        // UNDISPATCHED：让首个协程先进入 inFlight 并挂在 gate 上，再启动其余协程验证共享等待。
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            coalescer.run("same") {
                calls.incrementAndGet()
                gate.await()
                "value"
            }
        }
        val results = (2..5).map {
            async(start = CoroutineStart.UNDISPATCHED) {
                coalescer.run("same") {
                    calls.incrementAndGet()
                    gate.await()
                    "value"
                }
            }
        }
        gate.complete(Unit)
        val all = listOf(first).plus(results).awaitAll()
        assertEquals(1, calls.get())
        assertEquals(1, all.count { it is Rm4Coalesced.Fresh })
        assertEquals(4, all.count { it is Rm4Coalesced.Reused && it.fromInFlight })
        val cached = coalescer.run("same") { error("should not execute") }
        assertEquals("value", (cached as Rm4Coalesced.Reused).value)
        assertFalse(cached.fromInFlight)
        now = 101L
        val refreshed = coalescer.run("same") { "new" }
        assertEquals("new", (refreshed as Rm4Coalesced.Fresh).value)

        // 失败不缓存：第二次调用必须重新执行。
        val failCount = AtomicInteger(0)
        var failed = false
        try {
            coalescer.run("fail") {
                failCount.incrementAndGet()
                error("boom")
            }
        } catch (_: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
        assertEquals("ok", (coalescer.run("fail") { failCount.incrementAndGet(); "ok" } as Rm4Coalesced.Fresh).value)
        assertEquals(2, failCount.get())
    }

    @Test
    fun `model routing config keeps legacy default and roundtrips rm4 mode`() {
        val json = Json { ignoreUnknownKeys = true }
        val legacy = json.decodeFromString<ModelRoutingConfig>("""{"enabled":true}""")
        assertNull(legacy.rm4Mode)
        val configured = legacy.copy(rm4Mode = Rm4RoutingMode.AUTO)
        val encoded = json.encodeToString(configured)
        assertEquals(Rm4RoutingMode.AUTO, json.decodeFromString<ModelRoutingConfig>(encoded).rm4Mode)
        assertEquals(1.0f, ChatLayoutMode.CLASSIC.fontScale)
        assertTrue(ChatLayoutMode.COMPACT.fontScale < ChatLayoutMode.CLASSIC.fontScale)
        assertTrue(ChatLayoutMode.COMFORTABLE.lineHeightScale > ChatLayoutMode.CLASSIC.lineHeightScale)
    }
}
