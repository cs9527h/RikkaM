package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.agents.AgentPlan
import me.rerere.rikkahub.data.ai.agents.AgentPlanStore
import me.rerere.rikkahub.data.ai.agents.AgentPlanTrigger
import me.rerere.rikkahub.data.ai.agents.AgentPlanner
import me.rerere.rikkahub.data.ai.agents.AgentPlanStep
import me.rerere.rikkahub.data.ai.agents.AgentStepStatus

private val planJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

private fun planPayload(plan: AgentPlan?): String {
    if (plan == null) return buildJsonObject { put("plan", JsonNull) }.toString()
    return buildJsonObject {
        put("revision", plan.revision)
        put("readyStepIds", buildJsonArray { plan.readyStepIds.forEach { add(it) } })
        put("blockedStepIds", buildJsonArray { plan.blockedStepIds.forEach { add(it) } })
        put("plan", planJson.encodeToJsonElement(plan))
    }.toString()
}

private fun errorPayload(message: String) = buildJsonObject {
    put("error", message)
    put("ok", false)
}.toString()

/**
 * Agent planning tools: a durable DAG plan with explicit failure and user-change revisions.
 * Steps must be updated by id; dependencies are validated before the revision is persisted.
 */
fun createAgentPlanTools(conversationId: String, store: AgentPlanStore): List<Tool> = listOf(
    Tool(
        name = "agent_plan_read",
        description = "Read the current conversation plan, its revision history, ready steps and " +
            "steps blocked by failed or skipped dependencies.",
        parameters = { InputSchema.Obj(properties = buildJsonObject {}) },
        needsApproval = { false },
        execute = {
            listOf(UIMessagePart.Text(planPayload(store.load(conversationId))))
        },
    ),
    Tool(
        name = "agent_plan_update",
        description = "Create or revise the task plan. Provide the complete steps array; every step has " +
            "id, title, optional dependsOn ids, status (PENDING, IN_PROGRESS, DONE, FAILED, SKIPPED) and note. " +
            "Use trigger FAILURE when a step failed and USER_CHANGE when the user changes requirements, " +
            "with a reason so the replan is traceable.",
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("steps", buildJsonObject {
                        put("type", "array")
                        put("description", "Complete ordered DAG of plan steps")
                        put("items", buildJsonObject {
                            put("type", "object")
                            put("properties", buildJsonObject {
                                put("id", buildJsonObject { put("type", "string") })
                                put("title", buildJsonObject { put("type", "string") })
                                put("dependsOn", buildJsonObject {
                                    put("type", "array")
                                    put("items", buildJsonObject { put("type", "string") })
                                })
                                put("status", buildJsonObject { put("type", "string") })
                                put("note", buildJsonObject { put("type", "string") })
                            })
                            put("required", buildJsonArray { add("id"); add("title") })
                        })
                    })
                    put("trigger", buildJsonObject {
                        put("type", "string")
                        put("description", "MANUAL (default), FAILURE, or USER_CHANGE")
                    })
                    put("reason", buildJsonObject { put("type", "string") })
                },
                required = listOf("steps"),
            )
        },
        needsApproval = { false },
        execute = { element: JsonElement ->
            val args = element.jsonObject
            val text = runCatching {
                val steps = parsePlanSteps(args)
                val triggerText = args["trigger"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase().orEmpty()
                val trigger = if (triggerText.isBlank()) AgentPlanTrigger.MANUAL
                else AgentPlanTrigger.valueOf(triggerText)
                val reason = args["reason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val existing = store.load(conversationId)
                val updated = AgentPlanner.propose(existing, steps, trigger, reason).getOrThrow()
                if (updated != existing && !store.save(conversationId, updated)) {
                    error("无法保存计划（容量或文件权限限制）")
                }
                buildJsonObject {
                    put("ok", true)
                    put("revision", updated.revision)
                    put("readyStepIds", buildJsonArray { updated.readyStepIds.forEach { add(it) } })
                    put("blockedStepIds", buildJsonArray { updated.blockedStepIds.forEach { add(it) } })
                    put("summary", updated.events.lastOrNull()?.summary.orEmpty())
                }.toString()
            }.getOrElse { errorPayload(it.message ?: "计划更新失败") }
            listOf(UIMessagePart.Text(text))
        },
    ),
)

private fun parsePlanSteps(args: JsonObject): List<AgentPlanStep> {
    val array = args["steps"]?.jsonArray ?: error("steps 必须是数组")
    return array.map { element ->
        val obj = element.jsonObject
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val deps = obj["dependsOn"]?.jsonArray?.map { it.jsonPrimitive.content.trim() }.orEmpty()
        val statusText = obj["status"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase().orEmpty()
        val status = if (statusText.isBlank()) AgentStepStatus.PENDING else AgentStepStatus.valueOf(statusText)
        val note = obj["note"]?.jsonPrimitive?.contentOrNull.orEmpty()
        AgentPlanStep(id = id, title = title, dependsOn = deps, status = status, note = note)
    }
}
