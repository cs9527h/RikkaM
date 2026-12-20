package me.rerere.rikkahub.data.search

import me.rerere.rikkahub.data.db.entity.FavoriteEntity
import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.db.entity.MemoryFileEntity
import me.rerere.rikkahub.data.model.FavoriteMeta
import me.rerere.rikkahub.data.model.FavoriteTags
import me.rerere.rikkahub.data.model.ProjectTaskStatus
import me.rerere.rikkahub.data.repository.ProjectTaskSearchHit

/** 跨范围检索（RM3-010）：消息之外的收藏与文件命中。 */
enum class CrossScopeKind { FAVORITE, FILE, MEMORY, TASK }

data class CrossScopeHit(
    val kind: CrossScopeKind,
    val id: String,
    val title: String,
    val subtitle: String,
    val updatedAt: Long,
    /** 记忆命中的作用域与路径；其他类型为 null。 */
    val scope: String? = null,
    val path: String? = null,
    /** 任务命中归属的项目与任务 id；其他类型为 null。 */
    val workspaceId: String? = null,
    val taskId: String? = null,
)

/** 纯逻辑部分：LIKE 通配符转义与命中构造，便于单测覆盖。 */
object CrossScopeSearch {
    const val MAX_HITS = 50

    fun escapeLike(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")

    fun likePattern(raw: String): String = "%" + escapeLike(raw.trim()) + "%"

    fun favoriteHits(query: String, entities: List<FavoriteEntity>, decode: (FavoriteEntity) -> FavoriteMeta?): List<CrossScopeHit> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return entities.asSequence()
            .mapNotNull { entity ->
                val meta = decode(entity) ?: return@mapNotNull null
                if (!FavoriteTags.matches(trimmed, meta.title, meta.previewText, meta.tags)) return@mapNotNull null
                CrossScopeHit(
                    kind = CrossScopeKind.FAVORITE,
                    id = entity.refKey,
                    title = meta.title?.takeIf { it.isNotBlank() } ?: entity.refKey,
                    subtitle = meta.previewText.orEmpty().ifBlank { meta.tags.joinToString(" ") },
                    updatedAt = entity.updatedAt,
                )
            }
            .take(MAX_HITS)
            .toList()
    }

    /**
     * RM3-010：记忆命中也进入跨范围搜索。
     * 只接受全局库与助手私有库；项目/会话/共享作用域需要各自的授权上下文，不能在全局搜索里直接暴露。
     */
    fun memoryHits(entities: List<MemoryFileEntity>): List<CrossScopeHit> = entities
        .asSequence()
        .filter { entity ->
            entity.deletedAt == 0L &&
                !entity.assistantId.startsWith("project:") &&
                !entity.assistantId.startsWith("session:") &&
                !entity.assistantId.startsWith("shared:")
        }
        .take(MAX_HITS)
        .map { entity ->
            val body = entity.content.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && it != "---" && !it.startsWith("#") }
                .orEmpty()
            CrossScopeHit(
                kind = CrossScopeKind.MEMORY,
                id = "memory:${entity.assistantId}:${entity.path}",
                title = entity.path.substringAfterLast('/').removeSuffix(".md").ifBlank { entity.path },
                subtitle = body.ifBlank { entity.path },
                updatedAt = entity.updatedAt,
                scope = entity.assistantId,
                path = entity.path,
            )
        }
        .toList()

    /** RM3-010：项目任务命中，副标题保留所属项目与完成状态。 */
    fun taskHits(hits: List<ProjectTaskSearchHit>): List<CrossScopeHit> = hits.take(MAX_HITS).map { hit ->
        val state = if (hit.task.status == ProjectTaskStatus.DONE) "已完成" else "待办"
        CrossScopeHit(
            kind = CrossScopeKind.TASK,
            id = "task:${hit.workspaceId}:${hit.task.id}",
            title = hit.task.title,
            subtitle = listOf(hit.workspaceName, state, hit.task.detail).filter { it.isNotBlank() }.joinToString(" · "),
            updatedAt = hit.task.updatedAt,
            workspaceId = hit.workspaceId,
            taskId = hit.task.id,
        )
    }

    fun fileHits(entities: List<ManagedFileEntity>): List<CrossScopeHit> = entities.take(MAX_HITS).map { file ->
        CrossScopeHit(
            kind = CrossScopeKind.FILE,
            id = file.id.toString(),
            title = file.displayName.ifBlank { file.relativePath },
            subtitle = file.relativePath,
            updatedAt = file.updatedAt,
        )
    }
}
