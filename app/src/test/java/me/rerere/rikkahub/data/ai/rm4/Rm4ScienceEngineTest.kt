package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class Rm4ScienceEngineTest {
    private fun rich(json: String): String = "```rm4-ui\n$json\n```"

    private fun assertClose(expected: Double, actual: Double?, tolerance: Double = 1e-6) {
        assertNotNull(actual)
        assertTrue("expected $expected got $actual", abs(expected - actual!!) <= tolerance)
    }

    @Test
    fun `real and high precision evaluation use known exact values`() {
        val r = Rm4ScienceEngine.evaluateReal("R*2", mapOf("R" to 3.5))
        assertEquals(Rm4ScienceStatus.COMPUTED, r.status)
        assertClose(7.0, r.value)
        assertEquals("0.3", Rm4ScienceEngine.evaluateHighPrecision("0.1 + 0.2"))
        assertEquals("1024", Rm4ScienceEngine.evaluateHighPrecision("2^10"))
        assertNull("high precision trig is honestly unsupported", Rm4ScienceEngine.evaluateHighPrecision("sin(1)"))
        val unknown = Rm4ScienceEngine.evaluateReal("sin(x)", mapOf("x" to Double.NaN))
        assertFalse(unknown.ok)
    }

    @Test
    fun `complex arithmetic matches independent analytic results`() {
        val multiply = Rm4ScienceEngine.evaluateComplex("(1+2*i)*(3-4*i)")
        assertTrue(multiply.ok)
        assertClose(11.0, multiply.value!!.re, 1e-9)
        assertClose(2.0, multiply.value!!.im, 1e-9)
        val inverseI = Rm4ScienceEngine.evaluateComplex("1/i")
        assertClose(0.0, inverseI.value!!.re, 1e-9)
        assertClose(-1.0, inverseI.value!!.im, 1e-9)
        val sqrtNeg = Rm4ScienceEngine.evaluateComplex("sqrt(-1)")
        assertClose(0.0, sqrtNeg.value!!.re, 1e-9)
        assertClose(1.0, sqrtNeg.value!!.im, 1e-9)
        val magnitude = Rm4ScienceEngine.evaluateComplex("abs(3+4*i)")
        assertClose(5.0, magnitude.value!!.re, 1e-9)
        assertTrue(Rm4ScienceEngine.evaluateComplex("1/(0)").status == Rm4ScienceStatus.ERROR)
    }

    @Test
    fun `matrix determinant inverse and transpose are verified`() {
        val m = Rm4Matrix.parse("[[2,1],[1,3]]")
        assertNotNull(m)
        assertClose(5.0, m!!.determinant())
        val inv = m.inverse()
        assertNotNull(inv)
        val product = inv!! * m
        assertNotNull(product)
        assertClose(1.0, product!!.rows[0][0], 1e-9)
        assertClose(0.0, product.rows[0][1], 1e-9)
        assertClose(0.0, product.rows[1][0], 1e-9)
        assertClose(1.0, product.rows[1][1], 1e-9)
        assertEquals(listOf(listOf(2.0, 1.0), listOf(1.0, 3.0)), m.transpose().rows)
        assertNull(Rm4Matrix.parse("[[1,2],[3,4],[5,6]]")!!.inverse())
        assertNull(Rm4Matrix.parse("[[1,2],[2,4]]")!!.inverse())
        val solved = m.solve(listOf(5.0, 10.0))
        assertEquals(listOf(1.0, 3.0), solved)
        assertNull(m.solve(listOf(1.0)))
        assertNull(Rm4Matrix.parse("[[1,2],[2,4]]")!!.solve(listOf(1.0, 2.0)))
    }

    @Test
    fun `symbolic polynomial solve derivative integral and unsupported cubic`() {
        val roots = Rm4ScienceEngine.solvePolynomialEquation("x^2 - 5*x + 6", "0")
        assertTrue(roots.ok)
        assertEquals(listOf(2.0, 3.0), roots.value!!.map { Math.round(it * 1e9) / 1e9 })
        val linear = Rm4ScienceEngine.solvePolynomialEquation("2*x+3", "7")
        assertEquals(listOf(2.0), linear.value)
        val noReal = Rm4ScienceEngine.solvePolynomialEquation("x^2+1", "0")
        assertTrue(noReal.ok)
        assertTrue(noReal.value!!.isEmpty())
        val deriv = Rm4ScienceEngine.symbolicDerivative("x^3 - 2*x")
        assertTrue(deriv.ok)
        assertTrue(deriv.value!!.contains("3*x^2"))
        val integral = Rm4ScienceEngine.symbolicIntegral("3*x^2")
        assertTrue(integral.ok)
        assertTrue(integral.value!!.contains("x^3"))
        val sinDeriv = Rm4ScienceEngine.symbolicDerivative("sin(x)")
        assertTrue(sinDeriv.ok)
        assertEquals(Rm4ScienceStatus.VERIFIED, sinDeriv.status)
        assertTrue(sinDeriv.value!!.contains("cos(x)"))
        val unsupported = Rm4ScienceEngine.symbolicDerivative("abs(x)")
        assertEquals(Rm4ScienceStatus.UNSUPPORTED, unsupported.status)
        val cubic = Rm4ScienceEngine.solvePolynomialEquation("x^3-1", "0")
        assertEquals(Rm4ScienceStatus.UNSUPPORTED, cubic.status)
    }

    @Test
    fun `numerical calculus and ODE match reference solutions`() {
        val dSin0 = Rm4ScienceEngine.numericalDerivative("sin(x)", "x", 0.0)
        assertEquals(Rm4ScienceStatus.APPROXIMATE, dSin0.status)
        assertClose(1.0, dSin0.value, 1e-5)
        val integral = Rm4ScienceEngine.numericalIntegral("x^2", "x", 0.0, 3.0, 1000)
        assertClose(9.0, integral.value, 1e-6)
        val ode = Rm4ScienceEngine.solveOde("y", 0.0, 1.0, 1.0, 400)
        assertTrue(ode.ok)
        assertClose(Math.E, ode.value!!.last().second, 1e-5)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.solveOde("y", 0.0, 1.0, 0.0).status)
        val singular = Rm4ScienceEngine.numericalIntegral("1/(x-1)", "x", 0.0, 2.0, 100)
        assertFalse(singular.ok)
        val adaptive = Rm4ScienceEngine.adaptiveIntegral("sin(x)", "x", 0.0, Math.PI)
        assertEquals(Rm4ScienceStatus.APPROXIMATE, adaptive.status)
        assertClose(2.0, adaptive.value, 1e-5)
        val reversed = Rm4ScienceEngine.adaptiveIntegral("x^2", "x", 3.0, 0.0)
        assertClose(-9.0, reversed.value, 1e-4)
        val partial = Rm4ScienceEngine.partialDerivative("2*x+3*y", "y", 4.0, mapOf("x" to 5.0))
        assertClose(3.0, partial.value, 1e-5)
        val adaptiveSingular = Rm4ScienceEngine.adaptiveIntegral("1/(x-1)", "x", 0.0, 2.0)
        assertFalse(adaptiveSingular.ok)
    }

    @Test
    fun `statistics regression interpolation and probability match hand computed values`() {
        val desc = Rm4ScienceEngine.describe(listOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0))!!
        assertClose(5.0, desc["mean"])
        assertClose(4.5, desc["median"])
        assertClose(32.0 / 7.0, desc["variance"])
        assertClose(0.5, Rm4ScienceEngine.normalCdf(0.0), 1e-9)
        assertClose(0.975, Rm4ScienceEngine.normalCdf(1.96), 2e-3)
        val reg = Rm4ScienceEngine.linearRegression(listOf(0.0, 1.0, 2.0, 3.0), listOf(1.0, 3.0, 5.0, 7.0))
        assertTrue(reg.ok)
        assertClose(2.0, reg.value!!["slope"])
        assertClose(1.0, reg.value!!["intercept"])
        assertClose(1.0, reg.value!!["r2"])
        assertClose(9.0, Rm4ScienceEngine.lagrangeInterpolate(listOf(0.0 to 0.0, 1.0 to 1.0, 2.0 to 4.0), 3.0))
        assertNull(Rm4ScienceEngine.lagrangeInterpolate(listOf(0.0 to 0.0, 0.0 to 1.0), 3.0))
    }

    @Test
    fun `unit conversion and dimension checks reject mismatched dimensions`() {
        assertClose(1000.0, Rm4ScienceEngine.convertUnit(1.0, "km", "m").value)
        assertClose(3600.0, Rm4ScienceEngine.convertUnit(1.0, "h", "s").value)
        assertClose(1.0, Rm4ScienceEngine.convertUnit(1.0, "V", "V").value)
        val mismatch = Rm4ScienceEngine.convertUnit(1.0, "km", "s")
        assertEquals(Rm4ScienceStatus.ERROR, mismatch.status)
        val unknown = Rm4ScienceEngine.convertUnit(1.0, "furlong", "m")
        assertEquals(Rm4ScienceStatus.UNSUPPORTED, unknown.status)
        assertEquals(2, Rm4ScienceEngine.dimensionOf("V")!![0])
    }

    @Test
    fun `dependency resolution propagates derived variables`() {
        val env = Rm4ScienceEngine.resolveVariables(mapOf("a" to 2.0, "b" to 0.0), mapOf("b" to "2*a", "c" to "b+1"))
        assertClose(4.0, env["b"])
        assertClose(5.0, env["c"])
        val cyclic = Rm4ScienceEngine.resolveVariables(mapOf("a" to 1.0, "b" to 2.0), mapOf("a" to "b+1", "b" to "a+1"))
        assertNotNull(cyclic)
    }

    @Test
    fun `sampling covers functions implicit parametric polar vector and surface`() {
        val fn = Rm4ScienceEngine.sampleFunction("x^2", -2.0, 2.0, 20)
        assertEquals(21, fn.size)
        assertClose(4.0, fn.first().second)
        val parametric = Rm4ScienceEngine.sampleParametric("cos(t)", "sin(t)", 0.0, Math.PI, 20)
        assertEquals(21, parametric.size)
        assertClose(-1.0, parametric.last().first, 1e-9)
        val polar = Rm4ScienceEngine.samplePolar("2", 0.0, Math.PI / 2, 10)
        assertEquals(11, polar.size)
        assertClose(2.0, polar.first().first, 1e-9)
        assertClose(0.0, polar.first().second, 1e-9)
        val implicit = Rm4ScienceEngine.sampleImplicitSegments("x^2+y^2-1", -1.5, 1.5, -1.5, 1.5, 16)
        assertTrue(implicit.isNotEmpty())
        val contours = Rm4ScienceEngine.sampleImplicitSegments("x*y-0.5", -2.0, 2.0, -2.0, 2.0, 12)
        assertTrue(contours.isNotEmpty())
        val vectors = Rm4ScienceEngine.sampleVectorField("-y", "x", -1.0, 1.0, -1.0, 1.0, 4)
        assertEquals(25, vectors.size)
        val surface = Rm4ScienceEngine.sampleSurface("x^2+y^2", -1.0, 1.0, -1.0, 1.0, 4)
        assertEquals(5, surface.size)
        assertClose(2.0, surface.first().first())
        assertTrue(Rm4ScienceEngine.detectSingularities("1/x", "x", -1.0, 1.0, 20).isNotEmpty())
    }

    @Test
    fun `protocol accepts valid science calc and plot and rejects malformed`() {
        val valid = """{"version":1,"blocks":[{"type":"science_calc","title":"欧姆定律","expression":"I = U/R","variables":[{"name":"U","min":1,"max":24,"default":12,"control":"slider"},{"name":"mode","min":0,"max":1,"default":0,"control":"switch"},{"name":"pick","min":0,"max":2,"default":1,"control":"select","options":["a","b","c"]}],"outputs":[{"name":"I","expression":"U/R","unit":"A"}],"dependencies":{"R":"12"},"assumptions":["R > 0"],"plotExpressions":["U/x"]},{"type":"science_plot","kind":"function","plotExpressions":["x^2","sin(x)"],"xMin":-3,"xMax":3}]}"""
        val parsed = Rm4RichProtocol.parse(rich(valid))
        assertTrue(parsed.hasProtocol)
        val documents = parsed.segments.filterIsInstance<Rm4RichSegment.Component>().map { it.document }
        assertEquals(1, documents.size)
        assertEquals(2, documents[0].blocks.size)
        assertEquals("slider", documents[0].blocks[0].variables[0].control)
        assertEquals(3, documents[0].blocks[0].variables[2].options.size)
        assertEquals(2, documents[0].blocks[1].plotExpressions.size)

        val duplicate = """{"version":1,"blocks":[{"type":"science_calc","variables":[{"name":"a"},{"name":"a"}],"outputs":[{"name":"o","expression":"a"}]}]}"""
        assertFalse(Rm4RichProtocol.parse(rich(duplicate)).errors.isEmpty())
        val badControl = """{"version":1,"blocks":[{"type":"science_calc","variables":[{"name":"a","control":"magic"}],"outputs":[{"name":"o","expression":"a"}]}]}"""
        assertFalse(Rm4RichProtocol.parse(rich(badControl)).errors.isEmpty())
        val badSelect = """{"version":1,"blocks":[{"type":"science_calc","variables":[{"name":"a","control":"select","options":["only"]}],"outputs":[{"name":"o","expression":"a"}]}]}"""
        assertFalse(Rm4RichProtocol.parse(rich(badSelect)).errors.isEmpty())
        val badPlot = """{"version":1,"blocks":[{"type":"science_plot","kind":"unknown","plotExpressions":["x"]}]}"""
        assertFalse(Rm4RichProtocol.parse(rich(badPlot)).errors.isEmpty())
        val badOutput = """{"version":1,"blocks":[{"type":"science_calc","outputs":[{"name":"o","expression":""}]}]}"""
        assertFalse(Rm4RichProtocol.parse(rich(badOutput)).errors.isEmpty())
        val noOutput = """{"version":1,"blocks":[{"type":"science_calc","variables":[{"name":"a"}]}]}"""
        assertFalse(Rm4RichProtocol.parse(rich(noOutput)).errors.isEmpty())
    }

    @Test
    fun `expression precedence handles unary minus negative powers and undefined variables`() {
        assertClose(-4.0, Rm4ScienceEngine.evaluateReal("-2^2").value)
        assertClose(4.0, Rm4ScienceEngine.evaluateReal("(-2)^2").value)
        assertClose(0.25, Rm4ScienceEngine.evaluateReal("2^-2").value)
        assertClose(512.0, Rm4ScienceEngine.evaluateReal("2^3^2").value)
        assertEquals("COMPUTED", Rm4ScienceEngine.evaluateReal("1+2").status.name)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.evaluateReal("x").status)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.evaluateReal("sqrt(-1)").status)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.evaluateReal("1/0").status)
        assertEquals(Rm4ScienceStatus.UNSUPPORTED, Rm4ScienceEngine.evaluateReal("unknown_fn(1)").status)
        assertEquals("-4", Rm4ScienceEngine.evaluateHighPrecision("-2^2"))
        assertEquals("0.25", Rm4ScienceEngine.evaluateHighPrecision("2^-2"))
        val complex = Rm4ScienceEngine.evaluateComplex("-i^2")
        assertTrue(complex.ok)
        assertClose(1.0, complex.value!!.re, 1e-9)
        assertClose(0.0, complex.value!!.im, 1e-9)
    }

    @Test
    fun `matrix pivoting rejects near singular and solves systems with zero leading pivot`() {
        val swap = Rm4Matrix.parse("[[0,1],[1,0]]")!!
        assertClose(-1.0, swap.determinant())
        assertEquals(listOf(3.0, 2.0), swap.solve(listOf(2.0, 3.0)))
        assertEquals(listOf(listOf(0.0, 1.0), listOf(1.0, 0.0)), swap.inverse()!!.rows)
        assertNull(Rm4Matrix.parse("[[1e-13,0],[0,1]]")!!.inverse())
        assertNull(Rm4Matrix.parse("[[1,2],[2,4]]")!!.determinant()?.takeIf { it > 1e-6 })
    }

    @Test
    fun `units support seven SI bases prefixes composite expressions and temperature offsets`() {
        assertClose(273.15, Rm4ScienceEngine.convertUnit(0.0, "degC", "K").value, 1e-9)
        assertClose(212.0, Rm4ScienceEngine.convertUnit(100.0, "degC", "degF").value, 1e-9)
        assertClose(0.0, Rm4ScienceEngine.convertUnit(32.0, "degF", "degC").value, 1e-9)
        assertClose(1.0 / 3.6, Rm4ScienceEngine.convertUnit(1.0, "km/h", "m/s").value, 1e-12)
        assertClose(1000.0, Rm4ScienceEngine.convertUnit(1.0, "kPa", "Pa").value, 1e-9)
        assertClose(3.6e6, Rm4ScienceEngine.convertUnit(1.0, "kWh", "J").value, 1e-3)
        assertClose(1.0, Rm4ScienceEngine.convertUnit(1.0, "mL", "cm^3").value, 1e-12)
        assertEquals(Rm4ScienceEngine.dimensionOf("kg*m/s^2"), Rm4ScienceEngine.dimensionOf("N"))
        assertEquals(1, Rm4ScienceEngine.dimensionOf("cd")!![6])
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.convertUnit(1.0, "m", "s").status)
        assertNull(Rm4ScienceEngine.dimensionOf("degC*m"))
    }

    @Test
    fun `expression level dimensional analysis checks operations functions and target units`() {
        val force = Rm4ScienceEngine.checkDimensions("m*a", mapOf("m" to "kg", "a" to "m/s^2"))
        assertTrue(force.ok)
        assertEquals(Rm4ScienceEngine.dimensionOf("N"), force.value)
        val energy = Rm4ScienceEngine.checkDimensions("F*x", mapOf("F" to "N", "x" to "m"), "J")
        assertTrue(energy.ok)
        val mismatch = Rm4ScienceEngine.checkDimensions("m+s", mapOf("m" to "kg", "s" to "s"))
        assertEquals(Rm4ScienceStatus.ERROR, mismatch.status)
        assertTrue(mismatch.message.contains("量纲"))
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.checkDimensions("sin(x)", mapOf("x" to "m")).status)
        val sqrtDim = Rm4ScienceEngine.checkDimensions("sqrt(m*m)", mapOf("m" to "m"))
        assertTrue(sqrtDim.ok)
        assertEquals(listOf(1, 0, 0, 0, 0, 0, 0), sqrtDim.value)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.checkDimensions("x", emptyMap()).status)
        val minDim = Rm4ScienceEngine.checkDimensions("min(2*m, 3*m)", mapOf("m" to "m"), "m")
        assertTrue(minDim.ok)
        assertEquals(Rm4ScienceEngine.dimensionOf("m"), minDim.value)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.checkDimensions("max(2*m, 3*s)", mapOf("m" to "m", "s" to "s")).status)
    }

    @Test
    fun `dependency resolution detects cycles missing variables invalid expressions and orders topologically`() {
        val ok = Rm4ScienceEngine.resolveVariablesDetailed(mapOf("a" to 2.0), mapOf("c" to "b+1", "b" to "2*a"))
        assertTrue(ok.ok)
        assertClose(4.0, ok.value!!["b"])
        assertClose(5.0, ok.value!!["c"])
        val cyclic = Rm4ScienceEngine.resolveVariablesDetailed(mapOf("a" to 1.0, "b" to 2.0), mapOf("a" to "b+1", "b" to "a+1"))
        assertEquals(Rm4ScienceStatus.ERROR, cyclic.status)
        assertTrue(cyclic.message.contains("循环依赖"))
        val missing = Rm4ScienceEngine.resolveVariablesDetailed(mapOf("a" to 1.0), mapOf("b" to "a+c"))
        assertEquals(Rm4ScienceStatus.ERROR, missing.status)
        assertTrue(missing.message.contains("未定义"))
        val invalid = Rm4ScienceEngine.resolveVariablesDetailed(mapOf("a" to 1.0), mapOf("b" to "1/0"))
        assertEquals(Rm4ScienceStatus.ERROR, invalid.status)
    }

    @Test
    fun `adaptive integration ODE stats and regression report convergence and reject non finite data`() {
        val adaptive = Rm4ScienceEngine.adaptiveIntegral("1/(1+x^2)", "x", 0.0, 1.0, tolerance = 1e-10)
        assertTrue(adaptive.ok)
        assertClose(Math.PI / 4.0, adaptive.value, 1e-8)
        assertEquals(true, adaptive.converged)
        assertNotNull(adaptive.errorEstimate)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.adaptiveIntegral("x", "x", 0.0, 1.0, tolerance = -1.0).status)
        val ode = Rm4ScienceEngine.solveOde("y", 0.0, 1.0, 1.0, 100)
        assertTrue(ode.ok)
        assertNotNull(ode.errorEstimate)
        assertEquals(true, ode.converged)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.describeResult(emptyList()).status)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.describeResult(listOf(1.0, Double.NaN)).status)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.linearRegression(listOf(0.0, Double.NaN), listOf(1.0, 2.0)).status)
        assertEquals(Rm4ScienceStatus.ERROR, Rm4ScienceEngine.linearRegression(listOf(1.0, 1.0), listOf(1.0, 2.0)).status)
        assertEquals(Rm4ScienceStatus.COMPUTED, Rm4ScienceEngine.linearRegression(listOf(0.0, 1.0), listOf(1.0, 3.0)).status)
        assertEquals(Rm4ScienceStatus.EXACT, Rm4ScienceEngine.symbolicDerivative("x^2").status)
        assertEquals(Rm4ScienceStatus.VERIFIED, Rm4ScienceEngine.symbolicIntegral("2*x").status)
    }

    @Test
    fun `plot sampling propagates external parameters splits discontinuities and respects bounds`() {
        val segments = Rm4ScienceEngine.sampleFunctionSegments("1/x", -1.0, 1.0, 81)
        assertTrue("expected discontinuity split, got ${segments.size}", segments.size >= 2)
        val smooth = Rm4ScienceEngine.sampleFunctionSegments("a*x^2", -2.0, 2.0, 40, mapOf("a" to 2.0))
        assertEquals(1, smooth.size)
        assertClose(8.0, smooth.first().last().second)
        val parametric = Rm4ScienceEngine.sampleParametric("a*cos(t)", "a*sin(t)", 0.0, Math.PI / 2, 10, mapOf("a" to 3.0))
        assertClose(3.0, parametric.first().first, 1e-9)
        assertClose(3.0, parametric.last().second, 1e-9)
        val polar = Rm4ScienceEngine.samplePolar("a", 0.0, Math.PI / 2, 10, mapOf("a" to 2.0))
        assertClose(2.0, polar.first().first, 1e-9)
        val implicit = Rm4ScienceEngine.sampleImplicitSegments("x^2+y^2-a^2", -2.0, 2.0, -2.0, 2.0, 16, mapOf("a" to 1.0))
        assertTrue(implicit.isNotEmpty())
        val vectors = Rm4ScienceEngine.sampleVectorField("a*-y", "a*x", -1.0, 1.0, -1.0, 1.0, 4, mapOf("a" to 2.0))
        assertTrue(vectors.any { abs(hypot(it.u, it.v) - 2.0 * hypot(it.x, it.y)) < 1e-9 })
        val surface = Rm4ScienceEngine.sampleSurface("a*x^2+y^2", -1.0, 1.0, -1.0, 1.0, 4, mapOf("a" to 2.0))
        assertClose(3.0, surface.first().first())
    }

}
