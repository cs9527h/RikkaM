package me.rerere.rikkahub.data.ai.transformers

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelPricing
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ProviderSetting
import me.rerere.rikkahub.data.model.ModelRoutingConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionTimeoutBudgetTest {
    private val provider = ProviderSetting.OpenAI()
    private val pricedVisionModel = Model(
        modelId = "vision-ocr-test",
        displayName = "Vision OCR Test",
        type = ModelType.CHAT,
        inputModalities = listOf(Modality.TEXT, Modality.IMAGE),
        contextLength = 64_000,
        pricing = ModelPricing(inputPerMillion = 2.0, outputPerMillion = 8.0),
    )

    @Test
    fun `vision timeout uses default and clamps configured seconds`() {
        assertEquals(90_000L, effectiveVisionTimeoutMs(null))
        assertEquals(90_000L, effectiveVisionTimeoutMs(ModelRoutingConfig()))
        assertEquals(120_000L, effectiveVisionTimeoutMs(ModelRoutingConfig(visionTimeoutSeconds = 120)))
        assertEquals(5_000L, effectiveVisionTimeoutMs(ModelRoutingConfig(visionTimeoutSeconds = 1)))
        assertEquals(300_000L, effectiveVisionTimeoutMs(ModelRoutingConfig(visionTimeoutSeconds = 9_999)))
        val legacy = Json.decodeFromString<ModelRoutingConfig>("""{"enabled":true}""")
        assertNull(legacy.visionTimeoutSeconds)
        assertEquals(90_000L, legacy.visionTimeoutMillis())
        val roundTrip = Json.decodeFromString<ModelRoutingConfig>(
            Json.encodeToString(ModelRoutingConfig(visionTimeoutSeconds = 45))
        )
        assertEquals(45, roundTrip.visionTimeoutSeconds)
    }

    @Test
    fun `explicit ocr model cannot bypass request budget and unpriced model is blocked`() {
        assertNull(ocrBudgetRejection(pricedVisionModel, provider, null, null))
        assertNull(ocrBudgetRejection(pricedVisionModel, provider, ModelRoutingConfig(), null))
        assertNull(ocrBudgetRejection(pricedVisionModel, provider, ModelRoutingConfig(budgetPerRequest = 10.0), null))
        val tight = ModelRoutingConfig(enabled = true, budgetPerRequest = 0.0001, budgetCurrency = Currency.USD)
        val rejected = ocrBudgetRejection(pricedVisionModel, provider, tight, null)
        assertNotNull(rejected)
        assertTrue(rejected!!.contains("超出预算"))
        val unpriced = pricedVisionModel.copy(pricing = null)
        val unpricedRejection = ocrBudgetRejection(unpriced, provider, tight, null)
        assertNotNull(unpricedRejection)
        assertTrue(unpricedRejection!!.contains("未配置价格"))
    }
}
