package me.rerere.rikkahub.data.ai.routing

import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelTaskRequirements
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.provider.suitabilityFor
import me.rerere.rikkahub.data.ai.UsageCost
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.ModelRoutingConfig
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.datastore.Settings
import kotlin.math.max

/**
 * 一次路由需要知道的任务条件。全部由本轮真实请求推导，不由用户手填：
 * 输入模态来自最后一条用户消息，工具/推理要求来自助手配置，上下文长度来自历史估算。
 */
data class ModelRouteRequirements(
    val inputModalities: Set<Modality> = emptySet(),
    val requiresTools: Boolean = false,
    val requiresReasoning: Boolean = false,
    val estimatedInputTokens: Int = 0,
    val estimatedOutputTokens: Int = 1_024,
)

data class ModelRouteCandidate(
    val model: Model,
    val provider: ProviderSetting,
    val eligible: Boolean,
    val reasons: List<String>,
    val estimatedCost: Double?,
    val currency: Currency?,
    val costScore: Double,
    val speedScore: Double,
    val qualityScore: Double,
    val score: Double,
)

data class ModelRouteDecision(
    val selected: ModelRouteCandidate?,
    val candidates: List<ModelRouteCandidate>,
    val explanation: String,
    val usedPreferredModel: Boolean,
)

/**
 * RM3-106：成本、速度、质量的可解释路由。
 *
 * 规则固定且可复现：
 * 1. 先做硬门禁：输入/输出模态、工具、推理、上下文长度不满足的模型直接淘汰；
 * 2. 预算只按「单次输入+输出估算费用」判断，价格未配置或币种不同一律视为无法校验，直接淘汰；
 * 3. 淘汰后按归一化权重给成本/速度/质量打分，成本分是相对本轮最贵候选的 1-cost/maxCost；
 * 4. 用户指定的模型只要仍然合格就强制胜出，其余候选仍保留分数，便于解释「为什么不选更便宜的」。
 *
 * 速度分和质量分是启发式：质量看推理/工具能力，速度看上下文窗口规模。它们不是实测延迟
 * 或评测分数，界面上必须如实标注，避免把启发式当成真实能力。
 */
object ModelRouter {
    fun route(
        settings: Settings,
        assistant: Assistant,
        requirements: ModelRouteRequirements,
    ): ModelRouteDecision {
        val policy = assistant.modelRouting
        val (costWeight, speedWeight, qualityWeight) = policy.normalizedWeights()
        val providers = settings.providers.filter { it.enabled }
        val all = providers.flatMap { provider -> provider.models.map { model -> model to provider } }
            .filter { (model, _) -> model.type == ModelType.CHAT }
        if (all.isEmpty()) {
            return ModelRouteDecision(
                selected = null,
                candidates = emptyList(),
                explanation = "没有启用中的聊天模型，无法路由",
                usedPreferredModel = false,
            )
        }

        val task = ModelTaskRequirements(
            inputModalities = requirements.inputModalities,
            outputModalities = setOf(Modality.TEXT),
            requiresTools = requirements.requiresTools,
            requiresReasoning = requirements.requiresReasoning,
            minContextLength = requirements.estimatedInputTokens + requirements.estimatedOutputTokens,
        )
        val priced = all.map { (model, _) -> model to estimateCost(model, requirements) }
        val maxCost = priced.mapNotNull { it.second }.maxOrNull() ?: 0.0

        val candidates = priced.map { (model, cost) ->
            val suitability = model.suitabilityFor(task)
            val reasons = mutableListOf<String>()
            if (!suitability.eligible) reasons += suitability.reason
            val currency = model.pricing?.currency
            if (policy.budgetPerRequest != null) {
                when {
                    cost == null -> reasons += "预算已设置，但该模型未配置价格，无法校验"
                    currency != policy.budgetCurrency -> reasons += "价格币种 ${currency?.code} 与预算币种 ${policy.budgetCurrency.code} 不同"
                    cost > policy.budgetPerRequest -> reasons += "估算费用 ${formatMoney(cost, currency)} 超出预算 ${formatMoney(policy.budgetPerRequest, policy.budgetCurrency)}"
                }
            }
            val eligible = reasons.isEmpty()
            val costScore = when {
                cost == null -> 0.0
                maxCost <= 0.0 -> 1.0
                else -> (1.0 - cost / maxCost).coerceIn(0.0, 1.0)
            }
            val qualityScore = qualityHeuristic(model, policy.qualityFloor)
            val speedScore = speedHeuristic(model, policy.speedFloor)
            val score = if (eligible) {
                costWeight * costScore + speedWeight * speedScore + qualityWeight * qualityScore
            } else {
                0.0
            }
            ModelRouteCandidate(
                model = model,
                provider = providers.first { p -> p.models.any { it.id == model.id } },
                eligible = eligible,
                reasons = reasons,
                estimatedCost = cost,
                currency = currency,
                costScore = costScore,
                speedScore = speedScore,
                qualityScore = qualityScore,
                score = score,
            )
        }.sortedWith(compareByDescending<ModelRouteCandidate> { it.eligible }.thenByDescending { it.score })

        val preferred = policy.preferredModelId?.let { id ->
            candidates.firstOrNull { it.model.id == id && it.eligible }
        }
        val best = preferred ?: candidates.firstOrNull { it.eligible }
        val explanation = buildExplanation(best, candidates.take(4), policy, costWeight, speedWeight, qualityWeight, requirements)
        return ModelRouteDecision(
            selected = best,
            candidates = candidates,
            explanation = explanation,
            usedPreferredModel = preferred != null,
        )
    }

    private fun estimateCost(model: Model, requirements: ModelRouteRequirements): Double? {
        val pricing = model.pricing ?: return null
        if (!pricing.isConfigured) return null
        return UsageCost.of(
            promptTokens = requirements.estimatedInputTokens.toLong(),
            completionTokens = requirements.estimatedOutputTokens.toLong(),
            cachedTokens = 0,
            cacheWriteTokens = 0,
            pricing = pricing,
        )
    }

    internal fun qualityHeuristic(model: Model, floor: Int): Double {
        val base = when {
            ModelAbility.REASONING in model.abilities -> 5
            ModelAbility.TOOL in model.abilities -> 4
            else -> 3
        }
        return max(base, floor.coerceIn(1, 5)).toDouble()
    }

    internal fun speedHeuristic(model: Model, floor: Int): Double {
        val base = when {
            model.contextLength <= 32_768 -> 5
            model.contextLength <= 131_072 -> 4
            model.contextLength <= 262_144 -> 3
            else -> 2
        }
        return max(base, floor.coerceIn(1, 5)).toDouble()
    }

    private fun buildExplanation(
        best: ModelRouteCandidate?,
        top: List<ModelRouteCandidate>,
        policy: ModelRoutingConfig,
        cw: Double,
        sw: Double,
        qw: Double,
        requirements: ModelRouteRequirements,
    ): String {
        if (best == null) {
            val rejected = top.firstOrNull()
            return buildString {
                append("没有满足条件的模型")
                rejected?.reasons?.takeIf { it.isNotEmpty() }?.let {
                    append("；例如 ${rejected.model.displayName}: ${it.joinToString("; ")}")
                }
            }
        }
        return buildString {
            append("选择 ${best.model.displayName}")
            if (policy.preferredModelId == best.model.id) append("（用户指定）")
            append("：成本 ${best.estimatedCost?.let { formatMoney(it, best.currency) } ?: "未知"}，")
            append("速度 ${best.speedScore.toInt()}/5（上下文规模启发式），")
            append("质量 ${best.qualityScore.toInt()}/5（能力启发式），")
            append("加权得分 ${"%.2f".format(best.score)}")
            append("；规则 成本${(cw * 100).toInt()}% / 速度${(sw * 100).toInt()}% / 质量${(qw * 100).toInt()}%")
            append("，输入约 ${requirements.estimatedInputTokens} tokens")
            val alternatives = top.filter { it.model.id != best.model.id && it.eligible }.take(2)
            if (alternatives.isNotEmpty()) {
                append("；备选 " + alternatives.joinToString("，") {
                    "${it.model.displayName} ${"%.2f".format(it.score)}"
                })
            }
        }
    }

    private fun formatMoney(value: Double, currency: Currency?): String {
        val symbol = currency?.symbol ?: ""
        return "$symbol${"%.4f".format(value)}"
    }
}

/**
 * 从会话和助手配置推导路由条件。只读内存数据，不发请求。
 * 输入 Token 是字符数/4 的粗略估算（图片/音视频按固定额度），仅用于上下文门禁和预算估算，
 * 不冒充精确 usage；真正的 usage 仍由 UsageRecord 记录。
 */
object ModelRoutePlanner {
    fun requirements(assistant: Assistant, conversation: Conversation): ModelRouteRequirements {
        val nodes = conversation.messageNodes.takeLast(20)
        val messages = nodes.mapNotNull { it.messages.getOrNull(it.selectIndex) }
        val lastUser = nodes.asReversed().firstNotNullOfOrNull { node ->
            node.messages.getOrNull(node.selectIndex)?.takeIf { it.role == MessageRole.USER }
        }?.parts.orEmpty()
        val modalities = buildSet {
            add(Modality.TEXT)
            lastUser.forEach { part ->
                when (part) {
                    is UIMessagePart.Image -> add(Modality.IMAGE)
                    is UIMessagePart.Audio -> add(Modality.AUDIO)
                    is UIMessagePart.Video -> add(Modality.VIDEO)
                    else -> Unit
                }
            }
        }
        var estimate = 0
        messages.forEach { message ->
            message.parts.forEach { part ->
                estimate += when (part) {
                    is UIMessagePart.Text -> part.text.length / 4
                    is UIMessagePart.Image -> 1_024
                    is UIMessagePart.Audio -> 512
                    is UIMessagePart.Video -> 2_048
                    is UIMessagePart.Document -> 1_024
                    else -> 16
                }
            }
        }
        return ModelRouteRequirements(
            inputModalities = modalities,
            requiresTools = assistant.localTools.isNotEmpty() ||
                assistant.enableWebSearch ||
                assistant.mcpServers.isNotEmpty(),
            requiresReasoning = assistant.reasoningLevel != ReasoningLevel.OFF &&
                assistant.reasoningLevel != ReasoningLevel.AUTO,
            estimatedInputTokens = estimate.coerceAtMost(200_000),
            estimatedOutputTokens = (assistant.maxTokens ?: 1_024).coerceIn(1, 32_768),
        )
    }
}
