package me.rerere.rikkahub.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

@Serializable
enum class FavoriteType(val value: String) {
    @SerialName("node")
    NODE("node"),

    // Keep old value for compatibility with existing data.
    @SerialName("message")
    MESSAGE("message");

    companion object {
        fun fromValue(value: String): FavoriteType? = entries.firstOrNull { it.value == value }
    }
}

@Serializable
data class FavoriteMeta(
    val title: String? = null,
    val subtitle: String? = null,
    val previewText: String? = null,
    /** 用户可编辑标签；旧备份没有该字段时默认为空，重启和恢复后保持。 */
    val tags: List<String> = emptyList(),
)

/** 收藏标签的规范化与匹配规则，纯函数便于备份恢复与 UI 共用。 */
object FavoriteTags {
    const val MAX_TAGS = 12

    fun normalize(raw: Iterable<String>): List<String> = raw
        .asSequence()
        .flatMap { it.split(',', '，', ';', '；').asSequence() }
        .map { it.trim().removePrefix("#").take(24) }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAX_TAGS)
        .toList()

    fun parse(raw: String): List<String> = normalize(listOf(raw))

    fun matches(query: String, title: String?, preview: String?, tags: List<String>): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return title.orEmpty().lowercase().contains(q) ||
            preview.orEmpty().lowercase().contains(q) ||
            tags.any { it.lowercase().contains(q) || q.split(' ', '，', ',').any { token -> token.isNotBlank() && it.lowercase().contains(token) } }
    }
}

@Serializable
data class NodeFavoriteRef(
    val conversationId: Uuid,
    val nodeId: Uuid,
)

data class NodeFavoriteTarget(
    val conversationId: Uuid,
    val conversationTitle: String,
    val nodeId: Uuid,
    val node: MessageNode,
)

fun UIMessage.buildFavoritePreview(maxLength: Int = 160): String {
    val plainText = parts
        .filterIsInstance<UIMessagePart.Text>()
        .joinToString("\n") { it.text.trim() }
        .trim()
    if (plainText.isNotBlank()) {
        return plainText.take(maxLength)
    }
    return when (role) {
        MessageRole.USER -> "[User Message]"
        MessageRole.ASSISTANT -> "[Assistant Message]"
        MessageRole.SYSTEM -> "[System Message]"
        MessageRole.TOOL -> "[Tool Message]"
    }
}

fun MessageNode.buildFavoritePreview(maxLength: Int = 160): String {
    return currentMessage.buildFavoritePreview(maxLength)
}
