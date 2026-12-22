package me.rerere.rikkahub.data.ai.tools.local

import me.rerere.mediagen.model.MediaGenerationModel
import me.rerere.mediagen.model.MediaKind
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.mediagen.provider.capabilities
import me.rerere.rikkahub.data.ai.rm4.Rm4Budget

/**
 * 生图/改图工具与 UI 无关的候选选择和预算判断，便于单元测试。
 */
internal data class Rm4ImageCandidate(
    val provider: MediaGenerationProviderSetting,
    val model: MediaGenerationModel,
)

private val EDIT_HINTS = listOf(
    "edit", "inpaint", "kontext", "qwen-image-edit", "seededit", "gpt-image-1", "flux-kontext",
)

internal fun imageCandidates(
    providers: List<MediaGenerationProviderSetting>,
    requestedModel: String?,
    edit: Boolean,
): List<Rm4ImageCandidate> {
    val all = providers.flatMap { provider ->
        provider.models
            .filter { it.kind == MediaKind.IMAGE }
            .map { model -> Rm4ImageCandidate(provider, model) }
    }.filter { (provider, model) ->
        if (requestedModel != null) {
            model.modelId == requestedModel
        } else {
            val caps = provider.capabilities(MediaKind.IMAGE) ?: return@filter false
            !edit || (caps.imageRoles.isNotEmpty() && EDIT_HINTS.any { model.modelId.lowercase().contains(it) })
        }
    }
    if (!edit) return all
    // 改图时优先真正支持 edit/inpaint 命名的模型，再退回其他支持参考图的模型。
    return all.sortedByDescending { (_, model) ->
        EDIT_HINTS.any { model.modelId.lowercase().contains(it) }
    }
}

/**
 * 返回预算拒绝原因；null 表示允许调用。
 * 预算只约束本次调用估算费用 = 单张预估费用 * 张数，不读取账户余额。
 */
internal fun imageBudgetRejection(
    candidate: Rm4ImageCandidate,
    count: Int,
    budget: Rm4Budget?,
): String? {
    if (budget == null) return null
    val unit = candidate.model.estimatedCostPerImage
    if (unit == null || !unit.isFinite() || unit < 0.0) {
        return "BUDGET_COST_UNKNOWN：已设置单次预算 ${budget.limit} ${budget.currency.code}，" +
            "但模型 ${candidate.model.modelId} 未配置预计单张费用；请先在媒体生成设置中填写费用或关闭单次预算。"
    }
    val total = unit * count
    if (total > budget.limit) {
        return "BUDGET_EXCEEDED：本次预计费用 ${"%.4f".format(total)} ${budget.currency.code} " +
            "超过单次预算 ${budget.limit} ${budget.currency.code}。"
    }
    return null
}