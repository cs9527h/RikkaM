package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 科学交互块的可复制/可导出快照。使用结构化 JSON 构造，避免手工拼接引号导致非法 JSON。
 * 导出内容同时保留显示用 LaTeX、实际求值表达式、依赖结果与诚实状态，不把近似值标成已验证。
 */
object Rm4ScienceExport {
    const val SCHEMA = "rm4.science.result/v1"

    fun buildCalcJson(block: Rm4RichBlock, env: Map<String, Double>): JsonObject {
        val dependencyResult = Rm4ScienceEngine.resolveVariablesDetailed(
            block.variables.associate { it.name to (env[it.name] ?: it.default) },
            block.dependencies,
        )
        val resolvedEnv = dependencyResult.value ?: env
        val outputs = buildJsonArray {
            block.outputs.forEach { output ->
                val result = Rm4ScienceEngine.evaluateReal(output.expression, resolvedEnv)
                add(buildJsonObject {
                    put("name", output.name)
                    put("expression", output.expression)
                    put("unit", output.unit)
                    put("description", output.description)
                    put("primary", output.primary)
                    put("value", result.value?.takeIf { it.isFinite() }?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("status", result.status.name)
                    put("ok", result.ok)
                    put("message", result.message)
                    put("precision", result.precision)
                    put("error_estimate", result.errorEstimate?.takeIf { it.isFinite() }?.let { JsonPrimitive(it) } ?: JsonNull)
                })
            }
        }
        return buildJsonObject {
            put("schema", SCHEMA)
            put("title", block.title)
            put("display_latex", block.expression)
            put("variables", buildJsonObject {
                resolvedEnv.toSortedMap().forEach { (name, value) ->
                    if (value.isFinite()) put(name, value)
                }
            })
            put("dependencies", buildJsonObject {
                block.dependencies.toSortedMap().forEach { (name, expression) -> put(name, expression) }
            })
            put("dependency_status", dependencyResult.status.name)
            put("dependency_message", dependencyResult.message)
            put("assumptions", buildJsonArray { block.assumptions.forEach { add(JsonPrimitive(it)) } })
            put("outputs", outputs)
            put("plot_expressions", buildJsonArray { block.plotExpressions.forEach { add(JsonPrimitive(it)) } })
        }
    }
}
