package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4SymbolicRulesTest {
    @Test
    fun `built in simplification reduces basic algebra and rejects syntax errors`() {
        val result = Rm4Symbolic.simplifyExpression("(x * 1 + 0) / 1")
        assertEquals(Rm4ScienceStatus.EXACT, result.status)
        assertEquals("x", result.value)

        val syntax = Rm4Symbolic.simplifyExpression("x + ")
        assertEquals(Rm4ScienceStatus.ERROR, syntax.status)
        assertTrue(syntax.message.contains("语法错误"))
    }

    @Test
    fun `declarative rule pack simplifies pythagorean identity with sampled numeric consistency`() {
        val rules = listOf(
            Rm4Symbolic.Rm4SymbolicRule("sin(?a)^2 + cos(?a)^2", "1", "pythagorean"),
        )
        val result = Rm4Symbolic.simplifyExpression("sin(x)^2 + cos(x)^2", rules)
        assertEquals(Rm4ScienceStatus.COMPUTED, result.status)
        assertEquals("1", result.value)
        assertTrue(result.errorEstimate != null && result.errorEstimate!! < 1e-6)
        assertTrue(result.message.contains("不构成严格符号等价"))
        assertTrue(result.assumptions.any { it.contains("定义域") })
        assertTrue(result.assumptions.any { it.contains("未做形式化符号等价证明") })
    }

    @Test
    fun `rule application is bounded and rejects invalid or non-equivalent rules`() {
        val noWildcard = Rm4Symbolic.validateRules(listOf(Rm4Symbolic.Rm4SymbolicRule("x + x", "2*x")))
        assertTrue(noWildcard.isFailure)

        val unknownVar = Rm4Symbolic.validateRules(
            listOf(Rm4Symbolic.Rm4SymbolicRule("?a + 0", "?b"))
        )
        assertTrue(unknownVar.isFailure)

        val loop = Rm4Symbolic.simplifyExpression(
            "x",
            listOf(Rm4Symbolic.Rm4SymbolicRule("?a", "?a * 1")),
        )
        assertEquals(Rm4ScienceStatus.UNSUPPORTED, loop.status)

        val wrong = Rm4Symbolic.simplifyExpression(
            "sin(x)",
            listOf(Rm4Symbolic.Rm4SymbolicRule("sin(?a)", "cos(?a)")),
        )
        assertEquals(Rm4ScienceStatus.ERROR, wrong.status)
        assertTrue(wrong.message.contains("数值抽样点不一致"))
    }

    @Test
    fun `installed rule runtime activates capability and operation result`() {
        val rule = Rm4Symbolic.Rm4SymbolicRule("sin(?a)^2 + cos(?a)^2", "1")
        Rm4OptionalPackRuntime.update(
            listOf(
                Rm4OptionalPackRuntime.ActivePack(
                    packId = "symbolic-rules",
                    version = 1,
                    title = "Symbolic Rules",
                    capabilities = setOf("arbitrary_symbolic_algebra"),
                    rules = listOf(rule),
                )
            )
        )
        try {
            val capabilities = Rm4ScienceOperations.executeJson(
                """{"version":"1.0","operation":"capabilities"}"""
            )
            val result = capabilities["result"] as kotlinx.serialization.json.JsonObject
            val caps = result["capabilities"] as kotlinx.serialization.json.JsonArray
            val algebra = caps.first { (it as kotlinx.serialization.json.JsonObject)["id"]!!.toString().contains("arbitrary_symbolic_algebra") } as kotlinx.serialization.json.JsonObject
            assertEquals("\"optional_backend\"", algebra["state"].toString())
            assertTrue(algebra["operations"].toString().contains("symbolic_simplify"))
            assertTrue(result["optional_packs"].toString().contains("symbolic-rules"))

            val op = Rm4ScienceOperations.executeJson(
                """{"version":"1.0","operation":"symbolic_simplify","expression":"sin(x)^2+cos(x)^2"}"""
            )
            assertEquals("\"COMPUTED\"", op["status"].toString())
            assertTrue(op.toString().contains("不构成严格符号等价"))
            assertEquals("\"1\"", op["result"].toString())
            assertTrue(Rm4ScienceCapabilityRegistry.validate(Rm4ScienceOperations.operationNames, setOf("arbitrary_symbolic_algebra")).isEmpty())
        } finally {
            Rm4OptionalPackRuntime.resetForTest()
        }
    }
}
