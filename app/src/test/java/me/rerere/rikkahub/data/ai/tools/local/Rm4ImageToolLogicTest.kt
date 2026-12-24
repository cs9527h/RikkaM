package me.rerere.rikkahub.data.ai.tools.local

import me.rerere.ai.provider.Currency
import me.rerere.mediagen.model.MediaGenerationModel
import me.rerere.mediagen.model.MediaKind
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.rikkahub.data.ai.rm4.Rm4Budget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4ImageToolLogicTest {
    private fun provider(vararg models: MediaGenerationModel) = MediaGenerationProviderSetting.OpenAI(
        name = "Test",
        apiKey = "k",
        models = models.toList(),
    )

    @Test
    fun `edit prefers edit-capable model hint and honors explicit model`() {
        val p = provider(
            MediaGenerationModel(modelId = "gpt-image-2.5-sunburst", kind = MediaKind.IMAGE),
            MediaGenerationModel(modelId = "qwen-image-edit", kind = MediaKind.IMAGE),
        )
        val edit = imageCandidates(listOf(p), requestedModel = null, edit = true)
        assertEquals("qwen-image-edit", edit.first().model.modelId)
        val explicit = imageCandidates(listOf(p), requestedModel = "gpt-image-2.5-sunburst", edit = false)
        assertEquals("gpt-image-2.5-sunburst", explicit.single().model.modelId)
        assertTrue(imageCandidates(listOf(p), requestedModel = "missing", edit = false).isEmpty())
    }

    @Test
    fun `budget requires known cost and multiplies by image count`() {
        val unpriced = Rm4ImageCandidate(
            provider(),
            MediaGenerationModel(modelId = "unknown", kind = MediaKind.IMAGE),
        )
        val budget = Rm4Budget(0.20, Currency.USD)
        assertTrue(imageBudgetRejection(unpriced, 1, budget)!!.startsWith("BUDGET_COST_UNKNOWN"))
        assertNull(imageBudgetRejection(unpriced, 1, null))

        val priced = Rm4ImageCandidate(
            provider(),
            MediaGenerationModel(modelId = "priced", kind = MediaKind.IMAGE, estimatedCostPerImage = 0.08),
        )
        assertNull(imageBudgetRejection(priced, 2, budget))
        assertNotNull(imageBudgetRejection(priced, 3, budget))
        assertTrue(imageBudgetRejection(priced, 3, budget)!!.startsWith("BUDGET_EXCEEDED"))
    }
}