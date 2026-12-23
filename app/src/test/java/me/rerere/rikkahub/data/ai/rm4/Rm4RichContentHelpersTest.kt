package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Test

class Rm4RichContentHelpersTest {
    @Test
    fun `equation refs number nested math blocks and resolve supported syntax`() {
        val doc = Rm4RichDocument(
            blocks = listOf(
                Rm4RichBlock(type = "math", id = "energy", text = "E=mc^2"),
                Rm4RichBlock(
                    type = "details",
                    items = listOf(Rm4RichBlock(type = "math", id = "quad", text = "x^2=1")),
                ),
            ),
        )
        val refs = Rm4EquationReferences.collect(doc)
        assertEquals(mapOf("energy" to 1, "quad" to 2), refs)
        assertEquals("由 (1) 与 (2) 可知，未知 [[eq:missing]] 保留", Rm4EquationReferences.resolveText("由 \\ref{energy} 与 \\eqref{quad} 可知，未知 [[eq:missing]] 保留", refs))
        assertEquals("no refs", Rm4EquationReferences.resolveText("no refs", emptyMap()))
    }

    @Test
    fun `chemistry formatter handles subscripts charges arrows and leading coefficients`() {
        val water = Rm4ChemistryFormatter.tokenize("2H2 + O2 -> 2H2O")
        assertEquals("2H2 + O2 → 2H2O", water.joinToString("") { it.text })
        assertTrue(water.any { it.text == "2" && it.script == Rm4ChemScript.SUB })
        val tokens = Rm4ChemistryFormatter.tokenize("2H2O + Fe^3+ <=> SO4^2-")
        assertEquals("2", tokens[0].text)
        assertEquals(Rm4ChemScript.NONE, tokens[0].script)
        assertEquals(Rm4ChemToken("H", Rm4ChemScript.NONE), tokens[1])
        assertEquals(Rm4ChemToken("2", Rm4ChemScript.SUB), tokens[2])
        assertEquals(Rm4ChemToken("3+", Rm4ChemScript.SUPER), tokens.first { it.text == "3+" })
        assertEquals(Rm4ChemToken("⇌", Rm4ChemScript.NONE), tokens.first { it.text == "⇌" })
        assertEquals(Rm4ChemToken("2-", Rm4ChemScript.SUPER), tokens.first { it.text == "2-" })
    }

    @Test
    fun `ocr cache key changes with content pack model and prompt`() {
        val base = Rm4OcrCachePolicy.cacheKey("file:///a.png", "abc", "pack-1", "m1", "prompt")
        assertEquals(base, Rm4OcrCachePolicy.cacheKey("file:///a.png", "abc", "pack-1", "m1", "prompt"))
        assertNotEquals(base, Rm4OcrCachePolicy.cacheKey("file:///a.png", "def", "pack-1", "m1", "prompt"))
        assertNotEquals(base, Rm4OcrCachePolicy.cacheKey("file:///a.png", "abc", "pack-2", "m1", "prompt"))
        assertNotEquals(base, Rm4OcrCachePolicy.cacheKey("file:///a.png", "abc", "pack-1", "m2", "prompt"))
        assertNotEquals(base, Rm4OcrCachePolicy.cacheKey("file:///a.png", "abc", "pack-1", "m1", "other"))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Rm4OcrCachePolicy.contentDigest("abc".toByteArray()))
    }
}
