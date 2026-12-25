package me.rerere.rikkahub.data.ai.rm4

import java.math.BigDecimal
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class Rm4ScienceLimitsTest {
    @Test
    fun decimalScaleIsBoundedBeforeArithmeticAndPlainFormatting() {
        val engine = Rm4ScienceEngine
        assertNull(engine.evaluateHighPrecision("x", mapOf("x" to BigDecimal("1e50000"))))
        assertNull(engine.evaluateHighPrecision("x + 1", mapOf("x" to BigDecimal("1e-50000"))))
        assertNull(engine.evaluateHighPrecision("(10^100)^100"))
        assertEquals("1000", engine.evaluateHighPrecision("10^3"))
    }

    @Test
    fun intermediateOverflowCannotBecomeValidThroughAnotherOperation() {
        assertFalse(Rm4ScienceEngine.evaluateReal("1/(1e308*2)").ok)
        assertFalse(Rm4ScienceEngine.evaluateReal("min(1e308+1e308,1)").ok)
        assertFalse(Rm4ScienceEngine.evaluateComplex("0^-1").ok)
        assertFalse(Rm4ScienceEngine.evaluateComplex("0^i").ok)
        assertFalse(Rm4ScienceEngine.evaluateComplex("(1/0)^0").ok)
        assertEquals(Rm4Complex(1.0), Rm4ScienceEngine.evaluateComplex("0^0").value)
    }

    @Test
    fun polynomialExpansionIsBoundedBeforeConvolution() {
        assertNull(Rm4ScienceEngine.parsePolynomial("((x+1)^20)^20"))
        assertNull(Rm4ScienceEngine.parsePolynomial("(x^20)^10*(x^20)^10"))
        assertEquals(20, Rm4ScienceEngine.parsePolynomial("(x+1)^20")!!.coeffs.keys.maxOrNull())
    }

    @Test
    fun complexDivisionIsInvariantUnderCommonScaling() {
        val edge = Rm4Complex(Double.MAX_VALUE) / Rm4Complex(0.75, 0.75)
        assertEquals(2.0 / 3.0, edge.re / Double.MAX_VALUE, 1e-14)
        val rng = Random(410)
        repeat(40) {
            val scale = Math.scalb(1.0, rng.nextInt(-1000, 1001))
            val ratio = Rm4Complex(scale, scale) / Rm4Complex(scale, -scale)
            assertEquals(0.0, ratio.re, 1e-14)
            assertEquals(1.0, ratio.im, 1e-14)
        }
    }

    @Test
    fun cdfIsInvariantUnderCommonScaling() {
        // Standard normal table Phi(1), Phi(2).
        val max = Double.MAX_VALUE
        assertEquals(0.8413447460685429, Rm4ScienceEngine.normalCdf(max, 0.0, max), 1.5e-7)
        assertEquals(0.9772498680518208, Rm4ScienceEngine.normalCdf(max, -max, max), 1.5e-7)
    }

    @Test
    fun tinyNonConstantObservationsDoNotInventPerfectFit() {
        val x = listOf(-1.0, 0.0, 1.0)
        val y = listOf(1e-14, 0.0, 1e-14)
        assertEquals(0.0, Rm4ScienceEngine.linearRegression(x, y).value!!.getValue("r2"), 1e-12)
        assertFalse(Rm4ScienceEngine.describeResult(listOf(-1e300, 1e300)).ok)
    }
}
