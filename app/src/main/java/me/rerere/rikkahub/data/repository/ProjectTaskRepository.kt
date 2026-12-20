package me.rerere.rikkahub.data.repository

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.data.model.ProjectTask
import me.rerere.rikkahub.data.model.ProjectTaskBoard
import me.rerere.rikkahub.utils.JsonInstant

/** 跨项目任务检索的一条命中；带工作区信息便于结果跳回对应任务板。 */
data class ProjectTaskSearchHit(
    val workspaceId: String,
    val workspaceName: String,
    val task: ProjectTask,
)

/**
 * 项目任务板的唯一持久化入口。
 *
 * 数据放在工作区文件里，跟着工作区一起备份/迁移；不新建 Room 表，避免 2.x 数据迁移
 * 与“项目”概念在 3.0 初期就分裂成两套模型。
 */
class ProjectTaskRepository(
    private val workspaceRepository: WorkspaceRepository,
) {
    suspend fun load(workspaceId: String): ProjectTaskBoard {
        val raw = runCatching { workspaceRepository.readText(workspaceId, TASKS_PATH) }
            .getOrElse { error ->
                // 新工作区还没有任务文件；只有“文件不存在”可以当空板，其余错误继续上抛。
                if (error.message?.contains("File does not exist", ignoreCase = true) == true) {
                    return ProjectTaskBoard()
                }
                throw error
            }
        if (raw.isBlank()) return ProjectTaskBoard()
        return JsonInstant.decodeFromString<ProjectTaskBoard>(raw).normalized()
    }

    suspend fun save(workspaceId: String, board: ProjectTaskBoard) {
        val normalized = board.normalized()
        workspaceRepository.writeText(
            id = workspaceId,
            path = TASKS_PATH,
            text = JsonInstant.encodeToString(normalized),
            overwrite = true,
        )
    }

    /** RM3-010：跨项目只读搜索任务；跳过归档项目与无法读取的工作区，按任务更新时间倒序并限制条数。 */
    suspend fun searchByKeyword(query: String, limit: Int): List<ProjectTaskSearchHit> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty() || limit <= 0) return emptyList()
        val hits = mutableListOf<ProjectTaskSearchHit>()
        workspaceRepository.listAll()
            .filter { it.archivedAt == null }
            .forEach { workspace ->
                val board = runCatching { load(workspace.id) }.getOrNull() ?: return@forEach
                board.tasks.forEach { task ->
                    if (task.title.lowercase().contains(needle) || task.detail.lowercase().contains(needle)) {
                        hits += ProjectTaskSearchHit(workspace.id, workspace.name, task)
                    }
                }
            }
        return hits.sortedByDescending { it.task.updatedAt }.take(limit)
    }

    companion object {
        const val TASKS_PATH = ".rikkahub/project-tasks.json"
    }
}
