package me.rerere.rikkahub.data.ai.routing

import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelPricing
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.ModelRoutingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRouterTest {
    private val cheap = Model(
        modelId = "cheap", displayName = "Cheap", type = ModelType.CHAT,
        contextLength = 32_768, abilities = listOf(ModelAbility.TOOL),
        pricing = ModelPricing(inputPerMillion = 0.1, outputPerMillion = 0.1),
    )
    private val premium = Model(
        modelId = "premium", displayName = "Premium", type = ModelType.CHAT,
        contextLength = 131_072, abilities = listOf(ModelAbility.TOOL, ModelAbility.REASONING),
        pricing = ModelPricing(inputPerMillion = 5.0, outputPerMillion = 5.0),
    )
    private val unknownPrice = Model(
        modelId = "unknown", displayName = "Unknown", type = ModelType.CHAT,
        contextLength = 32_768, abilities = listOf(ModelAbility.TOOL),
        pricing = null,
    )
    private val noTools = Model(
        modelId = "plain", displayName = "Plain", type = ModelType.CHAT,
        contextLength = 32_768, abilities = emptyList(),
        pricing = ModelPricing(inputPerMillion = 0.01, outputPerMillion = 0.01),
    )
    private val provider = ProviderSetting.OpenAI(
        enabled = true,
        models = listOf(cheap, premium, unknownPrice, noTools),
    )
    private val settings = Settings(providers = listOf(provider))
    private val requirements = ModelRouteRequirements(
        inputModalities = setOf(Modality.TEXT),
        requiresTools = true,
        estimatedInputTokens = 1_000,
        estimatedOutputTokens = 1_000,
    )

    private fun assistant(cost: Float = 1f, quality: Float = 0f, speed: Float = 0f, budget: Double? = null, preferred: kotlin.uuid.Uuid? = null) =
        Assistant(
            modelRouting = ModelRoutingConfig(
                enabled = true,
                costWeight = cost,
                qualityWeight = quality,
                speedWeight = speed,
                budgetPerRequest = budget,
                preferredModelId = preferred,
            ),
        )

    @Test
    fun `cost weight picks the cheapest eligible model`() {
        val decision = ModelRouter.route(settings, assistant(cost = 1f), requirements)
        assertEquals("cheap", decision.selected?.model?.modelId)
        assertTrue(decision.explanation.contains("成本"))
    }

    @Test
    fun `quality weight picks the strongest model despite higher cost`() {
        val decision = ModelRouter.route(settings, assistant(cost = 0f, quality = 1f), requirements)
        assertEquals("premium", decision.selected?.model?.modelId)
    }

    @Test
    fun `budget rejects over-budget and unknown-price models`() {
        val decision = ModelRouter.route(settings, assistant(cost = 1f, budget = 0.001), requirements)
        assertEquals("cheap", decision.selected?.model?.modelId)
        val premiumCandidate = decision.candidates.first { it.model.modelId == "premium" }
        val unknownCandidate = decision.candidates.first { it.model.modelId == "unknown" }
        assertFalse(premiumCandidate.eligible)
        assertFalse(unknownCandidate.eligible)
        assertTrue(unknownCandidate.reasons.any { it.contains("未配置价格") })
    }

    @Test
    fun `missing tool ability is rejected before scoring`() {
        val decision = ModelRouter.route(settings, assistant(cost = 1f), requirements)
        val plain = decision.candidates.first { it.model.modelId == "plain" }
        assertFalse(plain.eligible)
        assertTrue(plain.reasons.any { it.contains("TOOLS") })
    }

    @Test
    fun `preferred user override wins while still respecting eligibility`() {
        val decision = ModelRouter.route(
            settings,
            assistant(cost = 1f, preferred = premium.id.toString().let { java.util.UUID.fromString(it) }),
            requirements,
        )
        assertEquals("premium", decision.selected?.model?.modelId)
        assertTrue(decision.usedPreferredModel)
        assertTrue(decision.explanation.contains("用户指定"))
    }

    @Test
    fun `non-preferred preferred model that exceeds budget is not forced`() {
        val decision = ModelRouter.route(
            settings,
            assistant(cost = 1f, budget = 0.001, preferred = premium.id.toString().let { java.util.UUID.fromString(it) }),
            requirements,
        )
        assertEquals("cheap", decision.selected?.model?.modelId)
        assertFalse(decision.usedPreferredModel)
    }

    @Test
    fun `explanation lists rule weights and bounded speed quality heuristics`() {
        val decision = ModelRouter.route(settings, assistant(cost = 0.5f, speed = 0.25f, quality = 0.25f), requirements)
        assertNotNull(decision.selected)
        assertTrue(decision.explanation.contains("规则 成本50% / 速度25% / 质量25%"))
        assertTrue(decision.explanation.contains("启发式"))
        assertTrue(decision.candidates.size == 4)
    }
}
