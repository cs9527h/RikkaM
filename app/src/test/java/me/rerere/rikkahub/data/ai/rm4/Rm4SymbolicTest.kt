package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4SymbolicTest {
    @Test
    fun chainProductQuotientPowerAndInverseTrigDerivativesVerifyNumerically() {
        val cases = listOf(
            "sin(x)" to "cos(x)",
            "x*sin(x)" to "sin(x)",
            "exp(sin(x^2))" to "exp(",
            "ln(x)" to "1/x",
            "sqrt(1+x^2)" to "sqrt(1 + x^2)",
            "tan(x)" to "cos(x)",
            "atan(x)" to "1 + x^2",
            "x/(1+x^2)" to "1 + x^2",
            "pow(x,3)" to "x^2",
            "2^x" to "2^x",
            "e^(x*ln(x))" to "ln(x)",
        )
        cases.forEach { (input, expected) ->
            val result = Rm4ScienceEngine.symbolicDerivative(input)
            assertTrue("$input -> ${result.status} ${result.message}", result.ok)
            assertEquals("$input should be numerically verified", Rm4ScienceStatus.VERIFIED, result.status)
            assertTrue("$input -> ${result.value}", result.value!!.contains(expected))
        }
    }

    @Test
    fun partialDerivativeTreatsOtherSymbolsAsConstantsAndUnsupportedStaysHonest() {
        val partial = Rm4ScienceEngine.symbolicDerivative("x^2*y + sin(y)", "x")
        assertTrue(partial.ok)
        assertTrue(partial.value!!.contains("y"))
        assertTrue(partial.value!!.contains("2"))
        val abs = Rm4ScienceEngine.symbolicDerivative("abs(x)")
        assertEquals(Rm4ScienceStatus.UNSUPPORTED, abs.status)
        val bad = Rm4ScienceEngine.symbolicDerivative("sin(")
        assertEquals(Rm4ScienceStatus.ERROR, bad.status)
        val empty = Rm4ScienceEngine.symbolicDerivative("   ")
        assertEquals(Rm4ScienceStatus.ERROR, empty.status)
    }

    @Test
    fun formattedDerivativeEvaluatesToExpectedValues() {
        val d = Rm4ScienceEngine.symbolicDerivative("x^3 - 2*x^2 + sin(x)").value!!
        val x = 1.25
        val actual = Rm4Expression.evaluate(d, mapOf("x" to x)) ?: error("cannot evaluate $d")
        val expected = 3 * x * x - 4 * x + kotlin.math.cos(x)
        assertEquals(expected, actual, 1e-9)
    }
}
