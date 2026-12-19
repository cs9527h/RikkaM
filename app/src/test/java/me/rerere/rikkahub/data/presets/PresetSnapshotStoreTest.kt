package me.rerere.rikkahub.data.presets

import me.rerere.rikkahub.data.ai.mcp.McpCommonOptions
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.datastore.Settings
import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetSnapshotStoreTest {
    private fun tempDir(): File = Files.createTempDirectory("preset-snapshot-test").toFile()

    private fun skillItem(version: Int = 2) = PresetDefinition(
        id = "skill.demo",
        kind = PresetKind.SKILL,
        name = "Demo",
        description = "d",
        skillName = "demo",
        version = version,
    )

    @Test
    fun `records snapshot with skill files and restores atomically`() {
        val root = tempDir()
        val skills = File(root, "skills")
        val store = PresetSnapshotStore(File(root, "history"), skills, clockMs = { 1_000L })
        File(skills, "demo").apply { mkdirs() }.resolve("SKILL.md").writeText("v1")
        val state = PresetExtensionState(id = "skill.demo", installedVersion = 1)
        val snapshot = store.record(
            "skill.demo", skillItem(version = 2), state, null, PresetSnapshotReason.UPDATE
        )
        assertNotNull(snapshot)
        val loaded = store.load("skill.demo", snapshot!!.snapshotId)!!
        assertEquals(1, loaded.version)
        assertEquals(listOf(snapshot.snapshotId), store.list("skill.demo").map { it.snapshotId })

        File(skills, "demo").resolve("SKILL.md").writeText("v2")
        assertTrue(store.restoreSkillFiles(loaded))
        assertEquals("v1", File(skills, "demo").resolve("SKILL.md").readText())
        assertFalse(File(skills, ".demo.rollback-staging").exists())
        assertFalse(File(skills, ".demo.rollback-backup").exists())
    }

    @Test
    fun `prunes old snapshots and ignores corrupt entries`() {
        val root = tempDir()
        val store = PresetSnapshotStore(File(root, "history"), File(root, "skills"))
        val state = PresetExtensionState(id = "skill.demo", installedVersion = 1)
        repeat(PresetSnapshotStore.MAX_SNAPSHOTS_PER_PRESET + 3) { i ->
            val recorded = PresetSnapshotStore(File(root, "history"), File(root, "skills"), clockMs = { i.toLong() + 10 })
            recorded.record("skill.demo", skillItem(), state, null, PresetSnapshotReason.UPDATE)
        }
        assertEquals(PresetSnapshotStore.MAX_SNAPSHOTS_PER_PRESET, store.list("skill.demo").size)
        assertTrue(store.list("skill.demo").first().createdAtMs > store.list("skill.demo").last().createdAtMs)

        val corrupt = File(root, "history/skill.demo/bad.json")
        corrupt.writeText("{not-json")
        assertEquals(PresetSnapshotStore.MAX_SNAPSHOTS_PER_PRESET, store.list("skill.demo").size)
        corrupt.delete()
    }

    @Test
    fun `rejects unsafe preset and snapshot ids`() {
        val root = tempDir()
        val store = PresetSnapshotStore(File(root, "history"), File(root, "skills"))
        val state = PresetExtensionState(id = "skill.demo", installedVersion = 1)
        assertEquals(null, store.record("../escape", skillItem(), state, null, PresetSnapshotReason.UPDATE))
        assertEquals(null, store.load("../escape", "x"))
        assertTrue(store.list("../escape").isEmpty())
    }

    @Test
    fun `rolled back pinned preset is not upgraded automatically`() {
        val item = skillItem(version = 3)
        val pinned = PresetExtensionState(id = "skill.demo", installedVersion = 1, pinnedVersion = 1)
        val plan = computeInstallPlan(PresetCatalog(items = listOf(item)), Settings(presetExtensions = listOf(pinned)), setOf("demo"))
        assertTrue("固定回滚版本不得被 sync 自动升级", plan.skillsToInstall.isEmpty())
        assertEquals(1, plan.nextStates.single().installedVersion)

        val diff = PresetUpdatePlanner.diff(
            PresetCatalog(items = listOf(item)),
            listOf(pinned),
            installedServerIds = emptySet(),
            existingSkills = setOf("demo"),
        )
        assertEquals(PresetUpdateAction.SKIPPED_ROLLED_BACK, diff.entries.single().action)
    }

    @Test
    fun `server config survives snapshot json round trip`() {
        val root = tempDir()
        val store = PresetSnapshotStore(File(root, "history"), File(root, "skills"))
        val server = McpServerConfig.StreamableHTTPServer(
            id = Uuid.parse("11111111-1111-1111-1111-111111111111"),
            commonOptions = McpCommonOptions(name = "Demo", presetAuth = PresetAuthApi()),
            url = "https://example.test/mcp",
        )
        val state = PresetExtensionState(id = "mcp.demo", installedVersion = 2, serverId = server.id.toString())
        val snap = store.record("mcp.demo", null, state, server, PresetSnapshotReason.REMOVE)!!
        val loaded = store.load("mcp.demo", snap.snapshotId)!!
        assertEquals(server.id, loaded.server?.id)
        assertEquals("https://example.test/mcp", (loaded.server as McpServerConfig.StreamableHTTPServer).url)
    }

    private fun PresetAuthApi() = me.rerere.rikkahub.data.ai.mcp.McpPresetAuth(
        presetId = "mcp.demo",
        mode = me.rerere.rikkahub.data.ai.mcp.McpPresetAuth.MODE_NONE,
    )
}
