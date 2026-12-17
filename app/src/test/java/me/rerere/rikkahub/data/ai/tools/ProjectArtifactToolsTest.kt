package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.repository.ProjectArtifactRepository
import me.rerere.rikkahub.data.repository.ProjectArtifactStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectArtifactToolsTest {
    /** 必须按 workspaceId 分桶；共享一个 map 会把 w2 的成果错误地暴露给 w1。 */
    private class FakeStorage : ProjectArtifactStorage {
        val files = mutableMapOf<String, String>()
        private fun key(workspaceId: String, path: String) = "$workspaceId:$path"
        override suspend fun readText(workspaceId: String, path: String): String =
            files[key(workspaceId, path)] ?: error("File does not exist: $path")
        override suspend fun writeText(workspaceId: String, path: String, text: String, overwrite: Boolean) {
            val key = key(workspaceId, path)
            if (!overwrite) check(key !in files)
            files[key] = text
        }
    }

    @Test
    fun listsAndReadsOnlyCurrentWorkspaceArtifacts() = runTest {
        val storage = FakeStorage()
        storage.writeText("w1", "docs/spec.md", "hello artifact", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val artifact = repository.create("w1", "规格", "docs/spec.md", sourceTaskId = "task-42").artifacts.single()
        val tools = createProjectArtifactTools("w1", repository).associateBy { it.name }

        val listed = tools.getValue("workspace_list_artifacts").execute(buildJsonObject {})
        val listJson = (listed.single() as UIMessagePart.Text).text
        assertTrue(listJson.contains(artifact.id))
        assertTrue(listJson.contains("docs/spec.md"))
        assertTrue(listJson.contains("\"latestVersion\":1"))
        assertTrue(listJson.contains("\"sourceTaskId\":\"task-42\""))

        val filtered = tools.getValue("workspace_list_artifacts").execute(buildJsonObject {
            put("sourceTaskId", "task-42")
        })
        assertTrue((filtered.single() as UIMessagePart.Text).text.contains(artifact.id))
        val otherTask = tools.getValue("workspace_list_artifacts").execute(buildJsonObject {
            put("sourceTaskId", "task-other")
        })
        assertTrue(!(otherTask.single() as UIMessagePart.Text).text.contains(artifact.id))

        val read = tools.getValue("workspace_read_artifact").execute(buildJsonObject {
            put("artifactId", artifact.id)
        })
        val readJson = (read.single() as UIMessagePart.Text).text
        assertTrue(readJson.contains("hello artifact"))
        assertTrue(readJson.contains("\"version\":1"))
    }

    @Test
    fun readRejectsArtifactFromAnotherWorkspace() = runTest {
        val storage = FakeStorage()
        storage.writeText("w2", "docs/secret.md", "secret", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val artifact = repository.create("w2", "secret", "docs/secret.md").artifacts.single()
        val tool = createProjectArtifactTools("w1", repository).single { it.name == "workspace_read_artifact" }

        val error = runCatching {
            tool.execute(buildJsonObject { put("artifactId", artifact.id) })
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error!!.message!!.contains("not found", ignoreCase = true))
    }

    @Test
    fun explicitVersionIsReadable() = runTest {
        val storage = FakeStorage()
        storage.writeText("w", "a.txt", "v1", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val artifact = repository.create("w", "a", "a.txt").artifacts.single()
        storage.writeText("w", "a.txt", "v2", overwrite = true)
        repository.createVersion("w", artifact.id)

        val tool = createProjectArtifactTools("w", repository).single { it.name == "workspace_read_artifact" }
        val output = tool.execute(buildJsonObject {
            put("artifactId", artifact.id)
            put("version", 1)
        }).single() as UIMessagePart.Text
        val json = kotlinx.serialization.json.Json.parseToJsonElement(output.text).jsonObject
        assertEquals("v1", json["text"]!!.jsonPrimitive.content)
        assertEquals(1, json["version"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun verifiesArtifactAgainstRealSourceAndDetectsChangesAndCorruption() = runTest {
        val storage = FakeStorage()
        storage.writeText("w", "done.md", "finished", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val artifact = repository.create("w", "Done", "done.md").artifacts.single()
        val tool = createProjectArtifactTools("w", repository).single { it.name == "workspace_verify_artifact" }
        suspend fun run(): String = (tool.execute(buildJsonObject {
            put("artifactId", artifact.id)
        }).single() as UIMessagePart.Text).text

        val verified = kotlinx.serialization.json.Json.parseToJsonElement(run()).jsonObject
        assertEquals("VERIFIED", verified["status"]!!.jsonPrimitive.content)
        assertEquals("true", verified["verified"]!!.jsonPrimitive.content)
        assertEquals("1", verified["latestVersion"]!!.jsonPrimitive.content)

        storage.writeText("w", "done.md", "changed after snapshot", overwrite = true)
        val changed = kotlinx.serialization.json.Json.parseToJsonElement(run()).jsonObject
        assertEquals("SOURCE_CHANGED", changed["status"]!!.jsonPrimitive.content)
        assertEquals("false", changed["verified"]!!.jsonPrimitive.content)

        storage.files.remove("w:done.md")
        val missing = kotlinx.serialization.json.Json.parseToJsonElement(run()).jsonObject
        assertEquals("SOURCE_MISSING", missing["status"]!!.jsonPrimitive.content)
    }

    @Test
    fun verificationReportsSnapshotCorruption() = runTest {
        val storage = FakeStorage()
        storage.writeText("w", "a.txt", "content", overwrite = true)
        val repository = ProjectArtifactRepository(storage)
        val artifact = repository.create("w", "A", "a.txt").artifacts.single()
        val snapshotEntry = artifact.latestVersion!!
        storage.writeText("w", snapshotEntry.snapshotPath, "tampered", overwrite = true)
        val corrupted = repository.verify("w", artifact.id)
        assertEquals("SNAPSHOT_CORRUPT", corrupted.status)
        assertTrue(!corrupted.verified)
    }
}
