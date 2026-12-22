package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4ScienceExportTest {
    @Test
    fun `science calc export escapes strings and keeps status expression separation`() {
        val block = Rm4RichBlock(
            type = "science_calc",
            title = "欧姆 \"定律\" \\\\ 测试",
            expression = "I = \\frac{U}{R}",
            variables = listOf(
                Rm4ScienceVariable(name = "U", default = 12.0),
                Rm4ScienceVariable(name = "R", default = 4.0),
            ),
            outputs = listOf(Rm4ScienceOutput(name = "I", expression = "U/R", unit = "A")),
            dependencies = mapOf("R" to "2*2"),
            assumptions = listOf("R > 0"),
            plotExpressions = listOf("U/x"),
        )
        val json = Rm4ScienceExport.buildCalcJson(block, mapOf("U" to 12.0, "R" to 4.0)).toString()
        val decoded = Json.parseToJsonElement(json).jsonObject
        assertEquals("rm4.science.result/v1", decoded["schema"]!!.jsonPrimitive.content)
        assertEquals(block.title, decoded["title"]!!.jsonPrimitive.content)
        assertEquals("I = \\frac{U}{R}", decoded["display_latex"]!!.jsonPrimitive.content)
        assertEquals("COMPUTED", decoded["dependency_status"]!!.jsonPrimitive.content)
        assertEquals(4.0, decoded["variables"]!!.jsonObject["r"]!!.jsonPrimitive.doubleOrNull)
        val output = decoded["outputs"]!!.jsonArray.single().jsonObject
        assertEquals("I", output["name"]!!.jsonPrimitive.content)
        assertEquals("U/R", output["expression"]!!.jsonPrimitive.content)
        assertEquals(3.0, output["value"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("COMPUTED", output["status"]!!.jsonPrimitive.content)
        assertTrue(output["ok"]!!.jsonPrimitive.content.toBoolean())
    }

    @Test
    fun `science calc export reports dependency cycle and division by zero without fake values`() {
        val cyclic = Rm4RichBlock(
            type = "science_calc",
            variables = listOf(Rm4ScienceVariable(name = "a", default = 1.0)),
            outputs = listOf(Rm4ScienceOutput(name = "o", expression = "a")),
            dependencies = mapOf("a" to "b+1", "b" to "a+1"),
        )
        val cyclicJson = Rm4ScienceExport.buildCalcJson(cyclic, mapOf("a" to 1.0)).jsonObject
        assertEquals("ERROR", cyclicJson["dependency_status"]!!.jsonPrimitive.content)
        assertTrue(cyclicJson["dependency_message"]!!.jsonPrimitive.content.contains("循环依赖"))

        val divide = Rm4RichBlock(
            type = "science_calc",
            variables = listOf(Rm4ScienceVariable(name = "R", default = 0.0)),
            outputs = listOf(Rm4ScienceOutput(name = "I", expression = "12/R", unit = "A")),
        )
        val divideJson = Rm4ScienceExport.buildCalcJson(divide, mapOf("R" to 0.0)).jsonObject
        val output = divideJson["outputs"]!!.jsonArray.single().jsonObject
        assertFalse(output["ok"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("ERROR", output["status"]!!.jsonPrimitive.content)
        assertTrue(output["value"] is JsonNull)
        assertNull(output["value"]!!.jsonPrimitive.doubleOrNull)
    }
}
