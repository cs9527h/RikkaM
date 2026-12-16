package me.rerere.rikkahub.data.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkillDiscoveryPolicyTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun skill(name: String, description: String): SkillMetadata =
        SkillMetadata(name = name, description = description, skillDir = tempFolder.newFolder(name.replace(' ', '_')))

    @Test
    fun `blank query keeps all enabled skills in stable name order`() {
        val skills = listOf(skill("zeta", "z"), skill("alpha", "a"))
        val selection = selectSkillsForTurn(skills, "   ")
        assertEquals(listOf("alpha", "zeta"), selection.selected.map { it.name })
        assertTrue(selection.excludedNames.isEmpty())
    }

    @Test
    fun `unrelated skills are excluded for a concrete request`() {
        val pdf = skill("pdf", "Read and create PDF documents")
        val music = skill("music", "Compose and play songs")
        val selection = selectSkillsForTurn(listOf(pdf, music), "帮我编辑这个 PDF 文件")
        assertEquals(listOf("pdf"), selection.selected.map { it.name })
        assertEquals(listOf("music"), selection.excludedNames)
    }

    @Test
    fun `token budget truncates lower ranked skills and reports exclusion`() {
        val a = skill("pdf-tool", "pdf document handling pdf")
        val b = skill("pdf-helper", "pdf helper utility for documents")
        val c = skill("unrelated", "music lyrics")
        val cap = estimateSkillListingTokens(a) + 1
        val selection = selectSkillsForTurn(
            skills = listOf(a, b, c),
            query = "pdf-tool document",
            maxTokens = cap,
        )
        assertTrue(selection.estimatedTokens <= cap)
        assertEquals(listOf("pdf-tool"), selection.selected.map { it.name })
        assertTrue("pdf-helper" in selection.excludedNames)
        assertTrue("unrelated" in selection.excludedNames)
    }

    @Test
    fun `name match ranks above description-only match`() {
        val named = skill("spreadsheet", "tables")
        val described = skill("other", "spreadsheet helper")
        val selection = selectSkillsForTurn(listOf(described, named), "spreadsheet")
        assertEquals(listOf("spreadsheet", "other"), selection.selected.map { it.name })
    }
}
