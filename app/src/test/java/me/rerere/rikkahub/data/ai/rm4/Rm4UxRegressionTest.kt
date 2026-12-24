package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4UxRegressionTest {
    private fun runJson(body: String): JsonObject = Rm4ScienceOperations.executeJson(body)

    @Test
    fun normalCdfSupportsMeanSigmaAliasesAndStringNumbers() {
        val standard = Rm4ScienceEngine.normalCdf(1.96)
        assertEquals(0.975, standard, 2e-3)
        assertEquals(0.5, Rm4ScienceEngine.normalCdf(0.0), 1e-9)
        assertEquals(0.8413447, Rm4ScienceEngine.normalCdf(115.0, 100.0, 15.0), 1e-5)

        val generalized = runJson("""{"version":"1.0","operation":"normal_cdf","x":115,"mean":100,"sigma":15}""")
        assertEquals("APPROXIMATE", generalized.getValue("status").jsonPrimitive.content)
        assertEquals(0.8413447, generalized.getValue("result").jsonPrimitive.double, 1e-5)
        val metaMessage = generalized.getValue("meta").toString()
        assertTrue(metaMessage.contains("N(100.0, 15.0²)"))

        val aliases = runJson("""{"version":"1.0","operation":"normal_cdf","z":"115","mu":"100","std_dev":"15"}""")
        assertEquals("APPROXIMATE", aliases.getValue("status").jsonPrimitive.content)
        assertEquals(0.8413447, aliases.getValue("result").jsonPrimitive.double, 1e-5)

        val badSigma = runJson("""{"version":"1.0","operation":"normal_cdf","x":1,"sigma":0}""")
        assertEquals("ERROR", badSigma.getValue("status").jsonPrimitive.content)
        assertTrue(badSigma.toString().contains("sigma"))

        val missingX = runJson("""{"version":"1.0","operation":"normal_cdf","mean":100,"sigma":15}""")
        assertEquals("ERROR", missingX.getValue("status").jsonPrimitive.content)
    }

    @Test
    fun functionPlotNormalizesUndeclaredAxisVariableInsteadOfBlankChart() {
        val sample = Rm4ScienceOperations.executePlotSample(
            mode = "function",
            expressions = listOf("U/R"),
            xMin = 0.0, xMax = 24.0, yMin = 0.0, yMax = 12.0,
            variables = mapOf("R" to 4.0),
        )
        assertTrue(sample.message, sample.ok)
        val data = sample.value!!
        assertEquals(1, data.functionSegments.size)
        assertEquals("U/R", data.functionSegments.single().first)
        val points = data.functionSegments.single().second.flatten()
        assertTrue("expected dense sampled curve, got ${points.size}", points.size >= 100)
        assertEquals(6.0, points.maxOf { it.second }, 0.05)

        val normalized = Rm4PlotMath.normalizeFunctionExpression("sin(t)", mapOf("R" to 4.0))
        assertTrue(normalized.ok)
        assertEquals("sin(x)", normalized.expression)
        assertEquals("t", normalized.replacedVariable)
        assertTrue(normalized.errorMessage() == null)

        val missing = Rm4PlotMath.normalizeFunctionExpression("a*x+b", mapOf("a" to 2.0))
        assertFalse(missing.ok)
        assertTrue(missing.missingVariables.contains("b"))
        assertTrue(missing.errorMessage()!!.contains("x"))

        val unsupported = Rm4PlotMath.normalizeFunctionExpression("foo(x)+a", mapOf("a" to 1.0))
        assertFalse(unsupported.ok)
        assertTrue(unsupported.unsupportedFunctions.contains("foo"))
    }

    @Test
    fun functionPlotReturnsActionableErrorsForMissingVariablesAndEmptyDomain() {
        val undefined = Rm4ScienceOperations.executePlotSample(
            mode = "function",
            expressions = listOf("a*x+b"),
            xMin = -1.0, xMax = 1.0, yMin = -1.0, yMax = 1.0,
            variables = emptyMap(),
        )
        assertFalse(undefined.ok)
        assertTrue(undefined.message, undefined.message.contains("未声明变量"))
        assertTrue(undefined.message, undefined.message.contains("a") && undefined.message.contains("b"))
        assertTrue(undefined.message, undefined.message.contains("x"))

        val emptyDomain = Rm4ScienceOperations.executePlotSample(
            mode = "function",
            expressions = listOf("sqrt(-1-x*x)"),
            xMin = -2.0, xMax = 2.0, yMin = -1.0, yMax = 1.0,
            variables = emptyMap(),
        )
        assertFalse(emptyDomain.ok)
        assertTrue(emptyDomain.message, emptyDomain.message.contains("没有可绘制"))
    }

    @Test
    fun plotViewportUsesFitScalingForFunctionsButPreservesEqualAspectForGeometry() {
        assertFalse(Rm4PlotMath.usesEqualAspect("function"))
        assertFalse(Rm4PlotMath.usesEqualAspect("distribution"))
        assertFalse(Rm4PlotMath.usesEqualAspect("statistics"))
        assertFalse(Rm4PlotMath.usesEqualAspect("time_series"))
        assertTrue(Rm4PlotMath.usesEqualAspect("geometry"))
        assertTrue(Rm4PlotMath.usesEqualAspect("phasor"))
        assertTrue(Rm4PlotMath.usesEqualAspect("matrix_transform"))
        assertTrue(Rm4PlotMath.usesEqualAspect("polar"))

        val fit = Rm4PlotMath.computeViewport(300f, 160f, 0.0 to 24.0, 0.0 to 12.0, equalAspect = false, 0f, 0f, 0f, 0f)!!
        assertEquals(0f, fit.left, 1e-6f)
        assertEquals(300f, fit.right, 1e-6f)
        assertEquals(0f, fit.top, 1e-6f)
        assertEquals(160f, fit.bottom, 1e-6f)

        val equal = Rm4PlotMath.computeViewport(300f, 160f, 0.0 to 10.0, 0.0 to 1.0, equalAspect = true, 0f, 0f, 0f, 0f)!!
        assertEquals(300f, equal.right - equal.left, 1e-4f)
        assertEquals(30f, equal.bottom - equal.top, 1e-4f)
        assertEquals(65f, equal.top, 1e-4f)
    }

    @Test
    fun axisTicksAutoRangeTouchAndCameraMathAreStable() {
        val ticks = Rm4PlotMath.niceTicks(-3.0, 7.0, 5)
        assertTrue(ticks.size in 3..9)
        assertTrue(ticks.first() >= -3.0 && ticks.last() <= 7.0)
        assertEquals("0", Rm4PlotMath.formatAxisLabel(0.0))
        assertEquals("1.5", Rm4PlotMath.formatAxisLabel(1.5))

        val normalPdfLike = List(120) { i -> if (i == 0 || i == 119) 1e6 else kotlin.math.exp(-((i - 60) / 18.0).let { it * it }) }
        val robust = Rm4PlotMath.autoAxisRange(normalPdfLike, includeZero = true)
        assertTrue("outlier spike should be suppressed, got $robust", robust.second < 100.0)
        assertTrue(robust.first <= 0.0)

        val spikes = (0..90).map { it.toDouble() } + listOf(1000.0, 2000.0, 3000.0, 4000.0)
        val clipped = Rm4PlotMath.autoAxisRange(spikes, includeZero = false)
        assertTrue("quantile clipping should cap extreme tail, got $clipped", clipped.second < 500.0)

        val endpointMax = (0..100).map { (it / 10.0) * (it / 10.0) }
        val preserved = Rm4PlotMath.autoAxisRange(endpointMax, includeZero = true)
        assertTrue("normal endpoint extreme must remain visible, got $preserved", preserved.second >= 100.0)

        val viewport = Rm4PlotMath.computeViewport(100f, 100f, 0.0 to 2.0, 0.0 to 2.0, false, 0f, 0f, 0f, 0f)!!
        val samples = listOf(Rm4PlotSamplePoint("a", 0.0, 0.0), Rm4PlotSamplePoint("b", 1.0, 1.0))
        assertEquals("b", Rm4PlotMath.nearestPoint(samples, 55f, 45f, viewport, 20f)?.label)
        assertNull(Rm4PlotMath.nearestPoint(samples, 95f, 5f, viewport, 10f))

        val camera = Rm4SurfaceCamera(yawDeg = 0.0, pitchDeg = 26.0, zoom = 1.0)
        val high = Rm4PlotMath.projectSurfacePoint(0.0, 0.0, 1.0, camera, 0f, 0f, 100f)
        val far = Rm4PlotMath.projectSurfacePoint(0.0, 1.0, 0.3, camera, 0f, 0f, 100f)
        assertTrue(high.y < 0f)
        assertTrue(far.y < 0f)
        assertTrue("far sample has larger depth", far.depth > Rm4PlotMath.projectSurfacePoint(0.0, -1.0, 0.3, camera, 0f, 0f, 100f).depth)
        val zoomed = Rm4PlotMath.projectSurfacePoint(1.0, 0.0, 0.0, camera.copy(zoom = 2.0), 0f, 0f, 100f)
        val normal = Rm4PlotMath.projectSurfacePoint(1.0, 0.0, 0.0, camera, 0f, 0f, 100f)
        assertEquals(2.0, (zoomed.x / normal.x).toDouble(), 1e-5)
        val rotated = Rm4PlotMath.projectSurfacePoint(1.0, 0.0, 0.0, camera.copy(yawDeg = 90.0), 0f, 0f, 100f)
        assertTrue(kotlin.math.abs(rotated.x) < 1e-4f)
    }

    @Test
    fun explanationConsistencyFlagsContradictionsButAcceptsRoundedText() {
        val block = Rm4RichBlock(
            type = "science_calc",
            variables = listOf(Rm4ScienceVariable(name = "R", label = "电阻", unit = "Ω", min = 1.0, max = 10.0, default = 4.0, step = 1.0)),
            outputs = listOf(Rm4ScienceOutput(name = "I", expression = "12/R", unit = "A", digits = 4)),
        )
        val ok = Rm4ExplanationConsistency.check("当 R = 4 Ω 时，由欧姆定律得 I = 3 A。", listOf(block))
        assertTrue(ok.toString(), ok.isEmpty())
        val rounded = Rm4ExplanationConsistency.check("电流 I ≈ 3.01 A", listOf(block))
        assertTrue(rounded.toString(), rounded.isEmpty())

        val mismatch = Rm4ExplanationConsistency.check("电流 I = 4 A。", listOf(block))
        assertEquals(1, mismatch.size)
        assertEquals(Rm4ConsistencyIssue.Kind.NUMERIC_MISMATCH, mismatch.single().kind)
        assertEquals(4.0, mismatch.single().claimedValue!!, 1e-9)
        assertEquals(3.0, mismatch.single().computedValue, 1e-9)
        assertTrue(mismatch.single().message().contains("4"))
        assertTrue(mismatch.single().message().contains("3"))

        // 单位换算与不同表达形式不应产生误报。
        val milliAmp = Rm4ExplanationConsistency.check("电流 I = 3000 mA。", listOf(block))
        assertTrue(milliAmp.toString(), milliAmp.isEmpty())
        val kiloAmp = Rm4ExplanationConsistency.check("电流 I = 0.003 kA。", listOf(block))
        assertTrue(kiloAmp.toString(), kiloAmp.isEmpty())
        val fractionForm = Rm4ExplanationConsistency.check("电流 I = 12/4 = 3 A。", listOf(block))
        assertTrue(fractionForm.toString(), fractionForm.isEmpty())
        val omittedUnitMismatch = Rm4ExplanationConsistency.check("电流 I = 5。", listOf(block))
        assertEquals(1, omittedUnitMismatch.size)
        val ratioBlock = block.copy(
            outputs = listOf(Rm4ScienceOutput(name = "eta", expression = "1/2", unit = "", digits = 4)),
        )
        val percent = Rm4ExplanationConsistency.check("效率 eta = 50%。", listOf(ratioBlock))
        assertTrue(percent.toString(), percent.isEmpty())
        val unitMismatch = Rm4ExplanationConsistency.check("电流 I = 5 V。", listOf(block))
        assertTrue("incompatible unit must not be misreported as numeric mismatch", unitMismatch.isEmpty())

        val failureClaim = Rm4ExplanationConsistency.check("I 计算失败，所以改用估算。", listOf(block))
        assertTrue(failureClaim.isNotEmpty())
        assertEquals(Rm4ConsistencyIssue.Kind.CLAIMED_FAILURE, failureClaim.single().kind)

        val claimWithoutOutput = Rm4ExplanationConsistency.check("这只是一个普通结论。", listOf(block))
        assertTrue(claimWithoutOutput.isEmpty())
    }

    @Test
    fun promptExplicitlyTeachesAxisAndNormalCdfParameters() {
        val prompt = Rm4RichUiPrompt.build()
        assertTrue(prompt.contains("x/R"))
        assertTrue(prompt.contains("mean"))
        assertTrue(prompt.contains("sigma"))
        assertTrue(prompt.contains("文字解释中的数值与结论必须和"))
        assertTrue(prompt.contains("不要写未声明的"))
    }
}