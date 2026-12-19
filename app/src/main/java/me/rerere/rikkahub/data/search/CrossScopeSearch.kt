package me.rerere.rikkahub.data.search

import me.rerere.rikkahub.data.db.entity.FavoriteEntity
import me.rerere.rikkahub.data.db.entity.ManagedFileEntity
import me.rerere.rikkahub.data.model.FavoriteMeta
import me.rerere.rikkahub.data.model.FavoriteTags

/** 跨范围检索（RM3-010）：消息之外的收藏与文件命中。 */
enum class CrossScopeKind { FAVORITE, FILE }

data class CrossScopeHit(
    val kind: CrossScopeKind,
    val id: String,
    val title: String,
    val subtitle: String,
    val updatedAt: Long,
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
