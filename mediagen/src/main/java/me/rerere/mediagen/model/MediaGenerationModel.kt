package me.rerere.mediagen.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

/** 模型产出的媒体类型。 */
@Serializable
enum class MediaKind {
    IMAGE,
    VIDEO,
}

/**
 * 厂商下的一个模型。[modelId] 是下发给接口的模型名，[kind] 决定适配器走图像还是视频协议。
 */
@Serializable
data class MediaGenerationModel(
    val modelId: String,
    val kind: MediaKind,
    val displayName: String = "",
    val id: Uuid = Uuid.random(),
    /**
     * RM4：单张图片的预计费用，用于和助手「单次请求预算」比较。
     * null 表示未配置价格；在用户启用预算且币种按预算币种理解时，价格未知的模型不会被自动调用。
     */
    val estimatedCostPerImage: Double? = null,
)
