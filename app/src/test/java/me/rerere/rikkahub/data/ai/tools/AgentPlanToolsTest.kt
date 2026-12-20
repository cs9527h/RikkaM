package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.InputSchema
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.agents.AgentPlanStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentPlanToolsTest {
    private val conversationId = "00000000-0000-0000-0000-000000000001"

    @Test
    fun `plan update schema exposes required as a json array`() {
        val dir = Files.createTempDirectory("agent-plan-tools-schema").toFile()
        try {
            val tool = createAgentPlanTools(conversationId, AgentPlanStore(dir))
                .single { it.name == "agent_plan_update" }
            val schema = tool.parameters() as InputSchema.Obj
            val items = schema.properties["steps"]!!.jsonObject["items"]!!.jsonObject
            val required = items["required"]
            assertTrue("required 必须是 JSON 数组而不是字符串", required is JsonArray)
            assertEquals(
                listOf("id", "title"),
                required!!.jsonArray.map { it.jsonPrimitive.content },
            )
            assertEquals(listOf("steps"), schema.required)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `plan tools return structured arrays and object payloads`() = runBlocking {
        val dir = Files.createTempDirectory("agent-plan-tools-exec").toFile()
        try {
            val tools = createAgentPlanTools(conversationId, AgentPlanStore(dir))
            val update = tools.single { it.name == "agent_plan_update" }
            val args = Json.parseToJsonElement(
                """{"steps":[{"id":"a","title":"第一步"},{"id":"b","title":"第二步","dependsOn":["a"]}]}""",
            )
            val updateText = (update.execute(args).single() as UIMessagePart.Text).text
            val updated = Json.parseToJsonElement(updateText).jsonObject
            assertEquals(true, updated["ok"]!!.jsonPrimitive.content.toBoolean())
            assertTrue(updated["readyStepIds"] is JsonArray)
            assertEquals(listOf("a"), updated["readyStepIds"]!!.jsonArray.map { it.jsonPrimitive.content })

            val read = tools.single { it.name == "agent_plan_read" }
            val readText = (read.execute(Json.parseToJsonElement("{}")).single() as UIMessagePart.Text).text
            val payload = Json.parseToJsonElement(readText).jsonObject
            assertTrue(payload["readyStepIds"] is JsonArray)
            assertTrue(payload["blockedStepIds"] is JsonArray)
            assertEquals(2, payload["plan"]!!.jsonObject["steps"]!!.jsonArray.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
