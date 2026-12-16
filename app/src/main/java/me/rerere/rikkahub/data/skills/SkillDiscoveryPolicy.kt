package me.rerere.rikkahub.data.skills

import me.rerere.ai.ui.estimateTokenCount

/** 系统提示里技能清单的默认 Token 预算；超出时按相关度截断，避免所有技能常驻吃掉前缀。 */
const val DEFAULT_SKILL_DISCOVERY_BUDGET_TOKENS = 1200

data class SkillSelection(
    val selected: List<SkillMetadata>,
    val excludedNames: List<String>,
    val estimatedTokens: Int,
)

private val TOKEN_SPLIT = Regex("[\\p{L}\\p{N}]+")

private fun queryTokens(query: String): Set<String> {
    val result = LinkedHashSet<String>()
    TOKEN_SPLIT.findAll(query.lowercase()).forEach { match ->
        val token = match.value
        if (token.isNotEmpty()) {
            // 中文没有空格分词：连续串退化为二元组，避免整句只算一个词。
            if (token.any { it.code > 0x2E80 } && token.length > 2) {
                for (i in 0 until token.length - 1) result.add(token.substring(i, i + 2))
            } else if (token.length >= 2 || token.any { it.code > 0x2E80 }) {
                result.add(token)
            }
        }
    }
    return result
}

private fun relevance(skill: SkillMetadata, queryLower: String, tokens: Set<String>): Int {
    val name = skill.name.lowercase()
    val description = skill.description.lowercase()
    var score = 0
    if (name.isNotBlank() && queryLower.contains(name)) score += 100
    val haystack = "$name $description"
    tokens.forEach { token ->
        if (haystack.contains(token)) score += 3
    }
    // 技能名自身切成子串/二元组后再补一点分，避免 query 包含完整名字之外的形式时完全落选。
    if (name.length >= 2) {
        for (i in 0 until name.length - 1) {
            val gram = name.substring(i, i + 2)
            if (gram.isNotBlank() && queryLower.contains(gram)) score += 1
        }
    }
    return score
}

fun estimateSkillListingTokens(skill: SkillMetadata): Int =
    estimateTokenCount(skill.name) + estimateTokenCount(skill.description.take(1024)) + 8

/**
 * 按当前用户请求筛选技能并套用 Token 预算。
 * - 请求为空（工具探测/首轮装配前）保持原有行为：按名字稳定排序并尽量列出所有启用技能。
 * - 请求非空：只保留与名字/描述有词面重合的技能，相关度高的优先，总和不超过 [maxTokens]。
 * - 返回顺序始终稳定：同分按名字排序，保证提示词前缀可缓存。
 */
fun selectSkillsForTurn(
    skills: List<SkillMetadata>,
    query: String,
    maxTokens: Int = DEFAULT_SKILL_DISCOVERY_BUDGET_TOKENS,
): SkillSelection {
    val budget = maxTokens.coerceAtLeast(1)
    val normalizedQuery = query.trim().lowercase()
    val sorted = skills.sortedBy { it.name }
    val ranked = if (normalizedQuery.isBlank()) {
        sorted
    } else {
        val tokens = queryTokens(normalizedQuery)
        sorted.map { it to relevance(it, normalizedQuery, tokens) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<SkillMetadata, Int>> { it.second }.thenBy { it.first.name })
            .map { it.first }
    }
    var remaining = budget
    val selected = mutableListOf<SkillMetadata>()
    val excluded = mutableListOf<String>()
    ranked.forEach { skill ->
        val cost = estimateSkillListingTokens(skill)
        if (cost <= remaining) {
            selected += skill
            remaining -= cost
        } else {
            excluded += skill.name
        }
    }
    if (normalizedQuery.isNotBlank()) {
        val selectedNames = selected.mapTo(HashSet()) { it.name }
        sorted.forEach { if (it.name !in selectedNames && it.name !in excluded) excluded += it.name }
    }
    val estimated = selected.sumOf(::estimateSkillListingTokens)
    return SkillSelection(selected = selected, excludedNames = excluded.sorted(), estimatedTokens = estimated)
}
