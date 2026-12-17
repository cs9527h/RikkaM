package me.rerere.rikkahub.data.presets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetUpdateDiffTest {
    private fun item(id: String, kind: PresetKind = PresetKind.SKILL, version: Int = 2, dependency: String? = null, available: Boolean = true) =
        PresetDefinition(
            id = id, kind = kind, name = id, description = "desc", version = version,
            skillName = if (kind == PresetKind.SKILL) id else null,
            transport = if (kind == PresetKind.MCP) "streamable_http" else null,
            url = if (kind == PresetKind.MCP) "https://example.test/$id" else null,
            dependency = dependency, available = available,
        )

    @Test
    fun `reports install update skip dependency and removed actions without mutating settings`() {
        val catalog = PresetCatalog(items = listOf(
            item("skill.new"),
            item("skill.update"),
            item("skill.modified"),
            item("skill.dep", version = 1, dependency = "python"),
            item("skill.off", available = false),
            item("skill.removed"),
        ))
        val states = listOf(
            PresetExtensionState(id = "skill.update", installedVersion = 1),
            PresetExtensionState(id = "skill.modified", installedVersion = 1, userModified = true),
            PresetExtensionState(id = "skill.dep", installedVersion = 1),
            PresetExtensionState(id = "skill.off", installedVersion = 1),
            PresetExtensionState(id = "skill.removed", installedVersion = 1, removed = true),
        )
        val before = states
        val diff = PresetUpdatePlanner.diff(catalog, states, emptySet(), existingSkills = setOf("skill.update", "skill.modified", "skill.dep", "skill.off", "skill.removed")) { it == "python" }
        fun action(id: String) = diff.entries.first { it.presetId == id }.action
        assertEquals(PresetUpdateAction.INSTALL, action("skill.new"))
        assertEquals(PresetUpdateAction.UPDATE, action("skill.update"))
        assertEquals(PresetUpdateAction.SKIPPED_USER_MODIFIED, action("skill.modified"))
        assertEquals(PresetUpdateAction.NONE, action("skill.dep"))
        assertEquals(PresetUpdateAction.UNAVAILABLE_DISABLED, action("skill.off"))
        assertEquals(PresetUpdateAction.REMOVED, action("skill.removed"))
        assertTrue(diff.entries.first { it.presetId == "skill.update" }.changes.any { it.field == "version" && it.before == "1" && it.after == "2" })
        assertEquals(2, diff.actionable.size)
        assertEquals(before, states)
        val missingDep = PresetUpdatePlanner.diff(catalog, states, emptySet(), setOf("skill.update", "skill.modified", "skill.dep", "skill.off", "skill.removed")) { false }
        assertEquals(PresetUpdateAction.SKIPPED_DEPENDENCY_MISSING, missingDep.entries.first { it.presetId == "skill.dep" }.action)
    }
}
