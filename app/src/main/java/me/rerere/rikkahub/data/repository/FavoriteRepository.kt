package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import me.rerere.rikkahub.data.db.dao.FavoriteDAO
import me.rerere.rikkahub.data.db.entity.FavoriteEntity
import me.rerere.rikkahub.data.model.FavoriteType
import me.rerere.rikkahub.data.search.CrossScopeHit
import me.rerere.rikkahub.data.search.CrossScopeSearch
import me.rerere.rikkahub.data.model.FavoriteTags
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.data.model.NodeFavoriteTarget
import kotlin.uuid.Uuid

class FavoriteRepository(
    private val dao: FavoriteDAO,
) {
    fun listAll(): Flow<List<FavoriteEntity>> = dao.listAll()

    fun listByType(type: FavoriteType): Flow<List<FavoriteEntity>> = dao.listByType(type.value)

    suspend fun getByRefKey(refKey: String): FavoriteEntity? = dao.getByRefKey(refKey)

    /** 跨范围检索：收藏量有限，取全量后在内存里按标题/预览/标签匹配，避免 SQL 通配符注入。 */
    suspend fun searchByKeyword(keyword: String, limit: Int): List<CrossScopeHit> {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return emptyList()
        val entities = dao.listAll().first()
        return CrossScopeSearch.favoriteHits(trimmed, entities, ::decodeMetaForSearch).take(limit)
    }

    private fun decodeMetaForSearch(entity: FavoriteEntity): me.rerere.rikkahub.data.model.FavoriteMeta? =
        runCatching {
            me.rerere.rikkahub.utils.JsonInstant.decodeFromString<me.rerere.rikkahub.data.model.FavoriteMeta>(
                entity.metaJson ?: return null
            )
        }.getOrNull()

    suspend fun existsByRefKey(refKey: String): Boolean = dao.existsByRefKey(refKey)

    suspend fun deleteByRefKey(refKey: String): Int = dao.deleteByRefKey(refKey)

    suspend fun deleteById(id: String): Int = dao.deleteById(id)

    suspend fun upsert(entity: FavoriteEntity) = dao.upsert(entity)

    suspend fun addNodeFavorite(target: NodeFavoriteTarget): FavoriteEntity {
        val refKey = NodeFavoriteAdapter.buildRefKey(target)
        val existing = dao.getByRefKey(refKey)
        val favorite = NodeFavoriteAdapter.buildFavoriteEntity(
            target = target,
            existing = existing,
        )
        dao.upsert(favorite)
        return favorite
    }

    suspend fun removeNodeFavorite(conversationId: Uuid, nodeId: Uuid): Int {
        return dao.deleteByRefKey(NodeFavoriteAdapter.buildRefKey(conversationId.toString(), nodeId.toString()))
    }

    /** 更新收藏标签；只改 meta_json 与 updated_at，不触碰快照与创建时间。 */
    suspend fun updateNodeTags(refKey: String, rawTags: String): Boolean {
        val entity = dao.getByRefKey(refKey) ?: return false
        val meta = NodeFavoriteAdapter.decodeMeta(entity) ?: return false
        val updated = meta.copy(tags = FavoriteTags.normalize(listOf(rawTags)))
        dao.upsert(
            entity.copy(
                metaJson = JsonInstant.encodeToString(updated),
                updatedAt = System.currentTimeMillis(),
            )
        )
        return true
    }

    suspend fun isNodeFavorited(conversationId: Uuid, nodeId: Uuid): Boolean {
        return dao.existsByRefKey(NodeFavoriteAdapter.buildRefKey(conversationId.toString(), nodeId.toString()))
    }
}
