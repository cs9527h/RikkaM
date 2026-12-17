package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.repository.ProjectArtifactRepository

private const val MAX_ARTIFACT_TOOL_CHARS = 200_000

/**
 * 项目成果的只读工具。
 *
 * 作用域由 workspaceId 固定：只能看到当前助手绑定项目登记的成果快照，不能借 artifactId
 * 读取其他项目或工作区任意路径。工具不提供写/删/分享，避免模型在无人确认时把成果发出去。
 */
fun createProjectArtifactTools(
    workspaceId: String,
    repository: ProjectArtifactRepository,
): List<Tool> = listOf(
    Tool(
        name = "workspace_list_artifacts",
        description = "List project artifacts registered in the current workspace. " +
            "Returns id, title, source path, source task and latest version metadata. " +
            "Optionally filter by sourceTaskId to inspect deliverables of one task. Read-only.",
        parameters = {
            InputSchema.Obj(properties = buildJsonObject {
                put("sourceTaskId", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional source task id filter")
                })
            })
        },
        needsApproval = { false },
        execute = {
            val filterTaskId = it.jsonObject["sourceTaskId"]?.jsonPrimitive?.content?.trim().orEmpty()
            val board = repository.load(workspaceId)
            val visible = if (filterTaskId.isEmpty()) board.artifacts
                else board.artifacts.filter { it.sourceTaskId == filterTaskId }
            val payload = buildJsonObject {
                put("artifacts", buildJsonArray {
                    visible.forEach { artifact ->
                        add(buildJsonObject {
                            put("id", artifact.id)
                            put("title", artifact.title)
                            put("sourcePath", artifact.sourcePath)
                            put("sourceTaskId", artifact.sourceTaskId)
                            put("versionCount", artifact.versions.size)
                            artifact.latestVersion?.let { latest ->
                                put("latestVersion", latest.version)
                                put("sizeBytes", latest.sizeBytes)
                                put("sha256", latest.sha256)
                                put("updatedAt", latest.createdAt)
                            }
                        })
                    }
                })
            }
            listOf(UIMessagePart.Text(payload.toString()))
        },
    ),
    Tool(
        name = "workspace_read_artifact",
        description = "Read a project artifact snapshot from the current workspace by artifactId. " +
            "Omit version to read the latest. Long text is truncated with a flag. Read-only.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("artifactId", buildJsonObject {
                        put("type", "string")
                        put("description", "Artifact id from workspace_list_artifacts")
                    })
                    put("version", buildJsonObject {
                        put("type", "integer")
                        put("description", "Optional snapshot version; defaults to latest")
                    })
                },
                required = listOf("artifactId"),
            )
        },
        needsApproval = { false },
        execute = {
            val params = it.jsonObject
            val artifactId = params["artifactId"]?.jsonPrimitive?.content?.trim().orEmpty()
            require(artifactId.isNotEmpty()) { "artifactId is required" }
            val board = repository.load(workspaceId)
            val artifact = board.find(artifactId) ?: error("Artifact not found in this workspace: $artifactId")
            val requested = params["version"]?.jsonPrimitive?.intOrNull
            val version = requested
                ?: artifact.latestVersion?.version
                ?: error("Artifact has no snapshot yet")
            val text = repository.readVersion(workspaceId, artifactId, version)
            val truncated = text.length > MAX_ARTIFACT_TOOL_CHARS
            val payload = buildJsonObject {
                put("id", artifact.id)
                put("title", artifact.title)
                put("sourcePath", artifact.sourcePath)
                put("sourceTaskId", artifact.sourceTaskId)
                put("version", version)
                put("truncated", truncated)
                put("text", if (truncated) text.take(MAX_ARTIFACT_TOOL_CHARS) else text)
            }
            listOf(UIMessagePart.Text(payload.toString()))
        },
    ),
    Tool(
        name = "workspace_verify_artifact",
        description = "Verify that a project artifact has an intact latest snapshot and whether its source " +
            "file currently matches the snapshot SHA-256. Returns VERIFIED, NO_SNAPSHOT, SNAPSHOT_CORRUPT, " +
            "SOURCE_MISSING or SOURCE_CHANGED as evidence instead of treating a plan as complete.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("artifactId", buildJsonObject {
                        put("type", "string")
                        put("description", "Artifact id from workspace_list_artifacts")
                    })
                },
                required = listOf("artifactId"),
            )
        },
        needsApproval = { false },
        execute = {
            val artifactId = it.jsonObject["artifactId"]?.jsonPrimitive?.content?.trim().orEmpty()
            require(artifactId.isNotEmpty()) { "artifactId is required" }
            val verification = repository.verify(workspaceId, artifactId)
            val payload = buildJsonObject {
                put("artifactId", verification.artifactId)
                put("title", verification.title)
                put("sourcePath", verification.sourcePath)
                put("latestVersion", verification.latestVersion)
                put("snapshotIntact", verification.snapshotIntact)
                put("sourceExists", verification.sourceExists)
                put("sourceMatchesLatest", verification.sourceMatchesLatest)
                put("status", verification.status)
                put("verified", verification.verified)
            }
            listOf(UIMessagePart.Text(payload.toString()))
        },
    ),
)
