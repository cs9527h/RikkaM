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
) {
    fun normalizedWeights(): Triple<Double, Double, Double> {
        val c = costWeight.coerceAtLeast(0f).toDouble()
        val s = speedWeight.coerceAtLeast(0f).toDouble()
        val q = qualityWeight.coerceAtLeast(0f).toDouble()
        val sum = c + s + q
        if (sum <= 0.0) return Triple(0.5, 0.25, 0.25)
        return Triple(c / sum, s / sum, q / sum)
    }
}
