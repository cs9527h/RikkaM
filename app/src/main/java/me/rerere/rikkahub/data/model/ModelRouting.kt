package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable
import me.rerere.ai.provider.Currency
import me.rerere.rikkahub.data.ai.rm4.Rm4RoutingMode
import kotlin.uuid.Uuid

/**
 * 助手的自动模型路由配置。
 *
 * 只保存「用户能控制的东西」：三个目标权重、单次预算和指定模型。候选列表不写死，
 * 每次从当前启用的提供商里读取，避免提供商/模型增删后配置变成孤儿。
 *
 * 权重会归一化；预算为 null 表示不限制。预算只约束单次请求的输入+输出估算费用，
 * 不是账户余额，也不做跨请求累计（累计费用由 UsageRecord 负责）。
 */
@Serializable
data class ModelRoutingConfig(
    val enabled: Boolean = false,
    val costWeight: Float = 0.5f,
    val speedWeight: Float = 0.25f,
    val qualityWeight: Float = 0.25f,
    val budgetPerRequest: Double? = null,
    val budgetCurrency: Currency = Currency.USD,
    /** 用户强制指定；只要它满足能力和预算，就排在最前面 */
    val preferredModelId: Uuid? = null,
    /** 质量/速度评分缺失时使用的兜底，0 表示按能力启发式 */
    val qualityFloor: Int = 3,
    val speedFloor: Int = 3,
    /**
     * RM4 任务能力调度模式。null 表示沿用 3.6.x 的加权路由，保证旧设置行为不变；
     * 非 null 时按任务类型做能力硬门禁与自动调度。
     */
    val rm4Mode: Rm4RoutingMode? = null,
    /**
     * 允许 RM4 为 OCR/视觉辅助任务自动选择与主模型不同服务商的模型。
     * 默认关闭：图片只发往主模型所在服务商；显式配置的 OCR 模型仍视为用户授权。
     */
    val allowCrossProviderVision: Boolean = false,
    /**
     * 辅助视觉/OCR 调用超时（秒）。null 使用默认 90 秒；实际生效范围 5..300 秒。
     * 不影响本地离线 OCR。
     */
    val visionTimeoutSeconds: Int? = null,
    /**
     * 允许图片生成/编辑工具在免确认的情况下发往配置的生图服务商。
     * 默认关闭时，每次付费生图/改图工具调用都会进入工具审批，确认后才会发送提示词/参考图。
     */
    val allowCrossProviderImageGeneration: Boolean = false,
) {
    fun visionTimeoutMillis(): Long = ((visionTimeoutSeconds ?: 90).coerceIn(5, 300)) * 1000L

    fun normalizedWeights(): Triple<Double, Double, Double> {
        val c = costWeight.coerceAtLeast(0f).toDouble()
        val s = speedWeight.coerceAtLeast(0f).toDouble()
        val q = qualityWeight.coerceAtLeast(0f).toDouble()
        val sum = c + s + q
        if (sum <= 0.0) return Triple(0.5, 0.25, 0.25)
        return Triple(c / sum, s / sum, q / sum)
    }
}
