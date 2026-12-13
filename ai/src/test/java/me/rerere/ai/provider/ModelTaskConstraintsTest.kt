package me.rerere.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTaskConstraintsTest {
    private fun model(
        id: String = "m",
        input: List<Modality> = listOf(Modality.TEXT),
        output: List<Modality> = listOf(Modality.TEXT),
        abilities: List<ModelAbility> = emptyList(),
        context: Int = 128_000,
    ) = Model(
        modelId = id,
        displayName = id,
        inputModalities = input,
        outputModalities = output,
        abilities = abilities,
        contextLength = context,
    )

    @Test
    fun `text model is eligible for a plain chat task`() {
        val result = model().suitabilityFor(ModelTaskRequirements())
        assertTrue(result.eligible)
        assertTrue(result.reason.isEmpty())
    }

    @Test
    fun `missing image input is reported instead of silently dropping the attachment`() {
        val result = model().suitabilityFor(
            ModelTaskRequirements(inputModalities = setOf(Modality.IMAGE)),
        )
        assertFalse(result.eligible)
        assertEquals(
            listOf(ModelConstraintKind.INPUT_MODALITY),
            result.violations.map { it.kind },
        )
        assertEquals("IMAGE", result.violations.single().required)
    }

    @Test
    fun `image capable model passes the same requirement`() {
        val result = model(input = listOf(Modality.TEXT, Modality.IMAGE))
            .suitabilityFor(ModelTaskRequirements(inputModalities = setOf(Modality.IMAGE)))
        assertTrue(result.eligible)
    }

    @Test
    fun `output modality is checked separately from input`() {
        val result = model().suitabilityFor(
            ModelTaskRequirements(outputModalities = setOf(Modality.IMAGE)),
        )
        assertFalse(result.eligible)
        assertEquals(ModelConstraintKind.OUTPUT_MODALITY, result.violations.single().kind)
    }

    @Test
    fun `tool and reasoning requirements use declared abilities`() {
        val plain = model()
        val result = plain.suitabilityFor(
            ModelTaskRequirements(requiresTools = true, requiresReasoning = true),
        )
        assertEquals(
            listOf(ModelConstraintKind.TOOLS, ModelConstraintKind.REASONING),
            result.violations.map { it.kind },
        )

        val capable = model(abilities = listOf(ModelAbility.TOOL, ModelAbility.REASONING))
        assertTrue(
            capable.suitabilityFor(
                ModelTaskRequirements(requiresTools = true, requiresReasoning = true),
            ).eligible,
        )
    }

    @Test
    fun `context length must reach the task minimum`() {
        val result = model(context = 32_000)
            .suitabilityFor(ModelTaskRequirements(minContextLength = 100_000))
        assertFalse(result.eligible)
        val violation = result.violations.single()
        assertEquals(ModelConstraintKind.CONTEXT_LENGTH, violation.kind)
        assertEquals("100000", violation.required)
        assertEquals("32000", violation.available)
    }

    @Test
    fun `eligibleFor keeps declaration order and drops incompatible models`() {
        val models = listOf(
            model(id = "text-only"),
            model(id = "vision", input = listOf(Modality.TEXT, Modality.IMAGE)),
            model(id = "no-tools"),
            model(
                id = "vision-tools",
                input = listOf(Modality.TEXT, Modality.IMAGE),
                abilities = listOf(ModelAbility.TOOL),
            ),
            model(id = "tools", abilities = listOf(ModelAbility.TOOL)),
        )

        val eligible = models.eligibleFor(
            ModelTaskRequirements(
                inputModalities = setOf(Modality.IMAGE),
                requiresTools = true,
            ),
        )

        assertEquals(listOf("vision-tools"), eligible.map { it.modelId })
    }

    @Test
    fun `every violation carries both required and available values`() {
        val result = model(context = 8_000).suitabilityFor(
            ModelTaskRequirements(
                inputModalities = setOf(Modality.AUDIO),
                requiresTools = true,
                minContextLength = 32_000,
            ),
        )
        assertEquals(3, result.violations.size)
        result.violations.forEach { violation ->
            assertTrue(violation.required.isNotBlank())
            assertTrue(violation.available.isNotBlank())
        }
        assertTrue(result.reason.contains("INPUT_MODALITY"))
    }
}
