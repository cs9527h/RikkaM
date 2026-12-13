package me.rerere.ai.provider

/**
 * 一次任务对模型的最低能力要求。
 *
 * 只描述「任务需要什么」，不负责挑选具体模型；调用方用它过滤候选，避免把图片、
 * 工具调用或长上下文请求发给一个明确不支持的模型。
 */
data class ModelTaskRequirements(
    val inputModalities: Set<Modality> = emptySet(),
    val outputModalities: Set<Modality> = emptySet(),
    val requiresTools: Boolean = false,
    val requiresReasoning: Boolean = false,
    val minContextLength: Int = 0,
)

enum class ModelConstraintKind {
    INPUT_MODALITY,
    OUTPUT_MODALITY,
    TOOLS,
    REASONING,
    CONTEXT_LENGTH,
}

data class ModelConstraintViolation(
    val kind: ModelConstraintKind,
    val required: String,
    val available: String,
)

data class ModelSuitability(
    val modelId: String,
    val eligible: Boolean,
    val violations: List<ModelConstraintViolation>,
) {
    /** 给日志或界面用的一句话原因；合格时为空串 */
    val reason: String
        get() = violations.joinToString("; ") { "${it.kind}: need ${it.required}, have ${it.available}" }
}

/**
 * 模型是否满足任务要求。纯函数，不读设置、不发请求，调用方可以放心在请求前做门禁。
 */
fun Model.suitabilityFor(requirements: ModelTaskRequirements): ModelSuitability {
    val violations = buildList {
        (requirements.inputModalities - inputModalities.toSet()).forEach { modality ->
            add(
                ModelConstraintViolation(
                    kind = ModelConstraintKind.INPUT_MODALITY,
                    required = modality.name,
                    available = inputModalities.joinToString("+") { it.name },
                )
            )
        }
        (requirements.outputModalities - outputModalities.toSet()).forEach { modality ->
            add(
                ModelConstraintViolation(
                    kind = ModelConstraintKind.OUTPUT_MODALITY,
                    required = modality.name,
                    available = outputModalities.joinToString("+") { it.name },
                )
            )
        }
        if (requirements.requiresTools && ModelAbility.TOOL !in abilities) {
            add(
                ModelConstraintViolation(
                    kind = ModelConstraintKind.TOOLS,
                    required = ModelAbility.TOOL.name,
                    available = abilities.joinToString("+") { it.name }.ifEmpty { "none" },
                )
            )
        }
        if (requirements.requiresReasoning && ModelAbility.REASONING !in abilities) {
            add(
                ModelConstraintViolation(
                    kind = ModelConstraintKind.REASONING,
                    required = ModelAbility.REASONING.name,
                    available = abilities.joinToString("+") { it.name }.ifEmpty { "none" },
                )
            )
        }
        if (requirements.minContextLength > contextLength) {
            add(
                ModelConstraintViolation(
                    kind = ModelConstraintKind.CONTEXT_LENGTH,
                    required = requirements.minContextLength.toString(),
                    available = contextLength.toString(),
                )
            )
        }
    }
    return ModelSuitability(
        modelId = modelId,
        eligible = violations.isEmpty(),
        violations = violations,
    )
}

fun List<Model>.eligibleFor(requirements: ModelTaskRequirements): List<Model> =
    filter { it.suitabilityFor(requirements).eligible }
