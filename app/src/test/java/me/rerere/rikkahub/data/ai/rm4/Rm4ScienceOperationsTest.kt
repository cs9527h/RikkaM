package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Rm4ScienceOperationsTest {
    private fun run(json: String): JsonObject = Rm4ScienceOperations.executeJson(json)

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.double(key: String): Double = getValue(key).jsonPrimitive.doubleOrNull ?: error("not double: $key")
    private fun JsonObject.obj(key: String): JsonObject = getValue(key) as JsonObject
    private fun JsonObject.arr(key: String): JsonArray = getValue(key) as JsonArray

    private fun assertClose(expected: Double, actual: Double, tolerance: Double = 1e-9) {
        assertTrue("expected $expected got $actual", abs(expected - actual) <= tolerance)
    }

    @Test
    fun `protocol envelope separates display latex from computable expression and validates version`() {
        val ok = run("""{"version":"1.0","operation":"evaluate_real","expression":"1/2","display_latex":"\\frac{1}{2}"}""")
        assertTrue(ok.text("ok").toBoolean())
        assertEquals("1.0", ok.text("protocol_version"))
        assertEquals("COMPUTED", ok.text("status"))
        assertEquals("computed_unverified", ok.text("verification"))
        assertClose(0.5, ok.double("result"))
        assertEquals("\\frac{1}{2}", ok.text("display_latex"))
        assertEquals("1/2", ok.text("structured_expression"))
        assertEquals("IEEE-754 double（约 15-17 位有效数字）", ok.obj("meta").text("precision"))

        val badVersion = run("""{"version":"9.9","operation":"evaluate_real","expression":"1+1"}""")
        assertFalse(badVersion.text("ok").toBoolean())
        assertEquals("UNSUPPORTED", badVersion.text("status"))
        assertTrue(badVersion.text("message").contains("协议版本"))

        val missingOp = run("""{"version":"1.0"}""")
        assertEquals("ERROR", missingOp.text("status"))
        val badJson = Rm4ScienceOperations.executeJson("not json")
        assertEquals("ERROR", badJson.text("status"))
        val unknownOp = run("""{"version":"1.0","operation":"magic"}""")
        assertEquals("UNSUPPORTED", unknownOp.text("status"))
    }

    @Test
    fun `high precision complex and equation operations return typed structured results`() {
        val hp = run("""{"version":"1.0","operation":"evaluate_high_precision","expression":"0.1+0.2","variables":{}}""")
        assertEquals("EXACT", hp.text("status"))
        assertEquals("0.3", hp.text("result"))
        val hpBad = run("""{"version":"1.0","operation":"evaluate_high_precision","expression":"sin(1)"}""")
        assertEquals("UNSUPPORTED", hpBad.text("status"))

        val complex = run("""{"version":"1.0","operation":"evaluate_complex","expression":"1/(1+i)"}""")
        assertEquals("COMPUTED", complex.text("status"))
        assertClose(0.5, complex.obj("result").double("re"), 1e-12)
        assertClose(-0.5, complex.obj("result").double("im"), 1e-12)

        val roots = run("""{"version":"1.0","operation":"solve_equation","left":"x^2-5*x+6","right":"0"}""")
        assertEquals("VERIFIED", roots.text("status"))
        val values = roots.arr("result").map { it.jsonPrimitive.doubleOrNull!! }
        assertEquals(listOf(2.0, 3.0), values)

        val derivative = run("""{"version":"1.0","operation":"symbolic_derivative","expression":"x^3-2*x"}""")
        assertEquals("EXACT", derivative.text("status"))
        assertTrue(derivative.text("result").contains("3*x^2"))
        val integral = run("""{"version":"1.0","operation":"symbolic_integral","expression":"3*x^2"}""")
        assertEquals("VERIFIED", integral.text("status"))
        assertTrue(integral.text("result").contains("x^3"))
    }

    @Test
    fun `matrix linear algebra operations verify residuals and reject singular systems`() {
        val inverse = run("""{"version":"1.0","operation":"matrix_inverse","matrix":[[2,1],[1,3]]}""")
        assertEquals("VERIFIED", inverse.text("status"))
        val rows = inverse.arr("result").map { row -> (row as JsonArray).map { it.jsonPrimitive.doubleOrNull!! } }
        assertClose(0.6, rows[0][0])
        assertClose(-0.2, rows[0][1])
        assertClose(0.4, rows[1][1])
        assertNotNull(inverse.obj("meta")["error_estimate"])

        val solve = run("""{"version":"1.0","operation":"solve_linear","matrix":[[0,1],[1,0]],"rhs":[2,3]}""")
        assertEquals("VERIFIED", solve.text("status"))
        assertEquals(listOf(3.0, 2.0), solve.arr("result").map { it.jsonPrimitive.doubleOrNull!! })

        val singular = run("""{"version":"1.0","operation":"matrix_inverse","matrix":[[1,2],[2,4]]}""")
        assertEquals("ERROR", singular.text("status"))
        val mismatch = run("""{"version":"1.0","operation":"solve_linear","matrix":[[1,2],[2,4]],"rhs":[1,2]}""")
        assertEquals("ERROR", mismatch.text("status"))
        val multiply = run("""{"version":"1.0","operation":"matrix_multiply","matrix":[[1,2]],"matrix_b":[[3],[4]]}""")
        assertEquals("COMPUTED", multiply.text("status"))
        assertClose(11.0, (multiply.arr("result").first() as JsonArray).first().jsonPrimitive.doubleOrNull!!)
    }

    @Test
    fun `calculus statistics and sampling dispatch through the same operation interface`() {
        val integral = run("""{"version":"1.0","operation":"adaptive_integral","expression":"sin(x)","a":0,"b":3.141592653589793}""")
        assertEquals("APPROXIMATE", integral.text("status"))
        assertClose(2.0, integral.double("result"), 1e-6)
        assertEquals(true, integral.obj("meta")["converged"]?.jsonPrimitive?.content?.toBoolean())

        val ode = run("""{"version":"1.0","operation":"solve_ode","expression":"y","t0":0,"y0":1,"t1":1,"steps":100}""")
        assertEquals("APPROXIMATE", ode.text("status"))
        val last = ode.arr("result").last() as JsonObject
        assertClose(Math.E, last.double("y"), 1e-4)
        assertTrue(ode.obj("meta").containsKey("error_estimate"))

        val stats = run("""{"version":"1.0","operation":"describe","values":[2,4,4,4,5,5,7,9]}""")
        assertEquals("COMPUTED", stats.text("status"))
        val result = stats.obj("result")
        assertClose(5.0, result.double("mean"))
        assertClose(32.0 / 7.0, result.double("variance"))

        val cdf = run("""{"version":"1.0","operation":"normal_cdf","x":0}""")
        assertEquals("APPROXIMATE", cdf.text("status"))
        assertClose(0.5, cdf.double("result"), 1e-9)

        val regression = run("""{"version":"1.0","operation":"linear_regression","xs":[0,1,2,3],"ys":[1,3,5,7]}""")
        assertEquals("COMPUTED", regression.text("status"))
        assertClose(2.0, regression.obj("result").double("slope"))
        assertClose(1.0, regression.obj("result").double("intercept"))

        val interpolate = run("""{"version":"1.0","operation":"lagrange_interpolate","points":[{"x":0,"y":0},{"x":1,"y":1},{"x":2,"y":4}],"x":3}""")
        assertEquals("COMPUTED", interpolate.text("status"))
        assertClose(9.0, interpolate.double("result"))

        val plot = run("""{"version":"1.0","operation":"plot_sample","kind":"function","expression":"1/x","x_min":-1,"x_max":1,"count":81}""")
        assertEquals("APPROXIMATE", plot.text("status"))
        assertTrue((plot.obj("result").arr("segments")).size >= 2)
        val polar = run("""{"version":"1.0","operation":"plot_sample","kind":"polar","expression":"a","variables":{"a":2},"theta_max":1.5707963267948966,"count":20}""")
        val points = polar.obj("result").arr("points")
        assertClose(2.0, (points.first() as JsonObject).double("x"), 1e-3)
        val implicit = run("""{"version":"1.0","operation":"plot_sample","kind":"implicit","expression":"x^2+y^2-a^2","variables":{"a":1},"x_min":-2,"x_max":2,"y_min":-2,"y_max":2,"grid":16}""")
        assertTrue(implicit.obj("result").arr("segments").isNotEmpty())
        val surface = run("""{"version":"1.0","operation":"plot_sample","kind":"surface3d","expression":"a*x^2+y^2","variables":{"a":2},"x_min":-1,"x_max":1,"y_min":-1,"y_max":1,"grid":8}""")
        assertEquals(9, surface.obj("result").arr("surface").size)
    }

    @Test
    fun `units dimensions dependencies simulation and capabilities are exposed`() {
        val conversion = run("""{"version":"1.0","operation":"convert_unit","value":100,"from_unit":"degC","to_unit":"degF"}""")
        assertEquals("EXACT", conversion.text("status"))
        assertClose(212.0, conversion.double("result"), 1e-9)
        assertEquals("degF", conversion.obj("meta").text("unit"))

        val dimension = run("""{"version":"1.0","operation":"check_dimensions","expression":"m*a","unit_variables":{"m":"kg","a":"m/s^2"},"target_unit":"N"}""")
        assertEquals("VERIFIED", dimension.text("status"))
        assertEquals(listOf(1, 1, -2, 0, 0, 0, 0), dimension.arr("result").map { it.jsonPrimitive.content.toInt() })

        val badDeps = run("""{"version":"1.0","operation":"resolve_variables","variables":{"a":1,"b":2},"dependencies":{"a":"b+1","b":"a+1"}}""")
        assertEquals("ERROR", badDeps.text("status"))
        assertTrue(badDeps.text("message").contains("循环依赖"))
        val deps = run("""{"version":"1.0","operation":"resolve_variables","variables":{"a":2},"dependencies":{"c":"b+1","b":"2*a"}}""")
        assertEquals("COMPUTED", deps.text("status"))
        assertClose(5.0, deps.obj("result").double("c"))

        val projectile = run("""{"version":"1.0","operation":"simulate_projectile","v0":10,"angle_deg":90,"gravity":9.8}""")
        assertEquals("COMPUTED", projectile.text("status"))
        assertClose(100.0 / 19.6, projectile.obj("result").double("max_height"), 1e-9)
        assertClose(20.0 / 9.8, projectile.obj("result").double("flight_time"), 1e-9)

        val caps = run("""{"version":"1.0","operation":"capabilities"}""")
        assertEquals("EXACT", caps.text("status"))
        val ops = caps.obj("result").arr("operations").map { it.jsonPrimitive.content }
        assertTrue(ops.contains("evaluate_high_precision"))
        assertTrue(ops.contains("adaptive_integral"))
        assertTrue(ops.contains("plot_sample"))
        assertEquals("not_installed", (caps.obj("result").arr("capabilities").first { (it as JsonObject).text("id") == "arbitrary_symbolic_algebra" } as JsonObject).text("state"))
    }

    @Test
    fun `interactive component helpers route through structured protocol operations`() {
        val projectile = Rm4ScienceOperations.executeProjectile(20.0, 45.0, 9.8)
        assertTrue(projectile.ok)
        val p = projectile.value!!
        // 独立解析值：R = v² sin(2θ)/g = 400/9.8。
        assertClose(400.0 / 9.8, p.range, 1e-7)
        assertClose(400.0 / (4.0 * 9.8), p.maxHeight, 1e-7)
        assertTrue(p.trajectory.size == 61)

        val invalid = Rm4ScienceOperations.executeProjectile(20.0, 120.0, 9.8)
        assertFalse(invalid.ok)
        assertTrue(invalid.message.contains("90") || invalid.message.contains("抛体"))

        val evaluated = Rm4ScienceOperations.executeEvaluateReal("2^3+sin(0)", emptyMap())
        assertTrue(evaluated.ok)
        assertClose(8.0, evaluated.value!!, 1e-12)
        assertEquals(Rm4ScienceStatus.COMPUTED, evaluated.status)
        val divideByZero = Rm4ScienceOperations.executeEvaluateReal("1/0", emptyMap())
        assertFalse(divideByZero.ok)
        assertTrue(divideByZero.message.contains("除数") || divideByZero.message.contains("0"))

        val parabola = Rm4ScienceOperations.executeFunctionPlot("x^2", emptyMap(), -2.0, 2.0, count = 40)
        assertTrue(parabola.ok)
        assertEquals(41, parabola.value!!.sumOf { it.size })
        val hyperbola = Rm4ScienceOperations.executeFunctionPlot("1/x", emptyMap(), -1.0, 1.0, count = 40)
        assertTrue(hyperbola.ok)
        assertTrue("discontinuity should split segments", hyperbola.value!!.size > 1)
        assertTrue(hyperbola.value!!.flatten().all { it.first.isFinite() && it.second.isFinite() })

        val quadratic = Rm4ScienceOperations.executeQuadraticPlot(a = 2.0, b = -3.0, c = 1.0)
        assertTrue(quadratic.ok)
        val points = quadratic.value!!
        assertEquals(81, points.size)
        assertClose(-10.0, points.first().first, 1e-9)
        assertClose(2.0 * 100.0 + 30.0 + 1.0, points.first().second, 1e-7)
        assertClose(2.0 * 100.0 - 30.0 + 1.0, points.last().second, 1e-7)
    }

    @Test
    fun `generic plot protocol covers all plot modes and rejects invalid ranges`() {
        val fn = Rm4ScienceOperations.executePlotSample("function", listOf("sin(x)", "x^2"), -3.0, 3.0, -2.0, 2.0, emptyMap())
        assertTrue(fn.ok)
        assertEquals(2, fn.value!!.functionSegments.size)
        assertEquals(listOf("sin(x)", "x^2"), fn.value!!.functionSegments.map { it.first })

        val implicit = Rm4ScienceOperations.executePlotSample("implicit", listOf("x^2+y^2-1"), -2.0, 2.0, -2.0, 2.0, emptyMap())
        assertTrue(implicit.ok)
        assertTrue(implicit.value!!.coordinateSegments.first().second.isNotEmpty())

        val parametric = Rm4ScienceOperations.executePlotSample("parametric", listOf("cos(t)", "sin(t)"), -2.0, 2.0, -2.0, 2.0, emptyMap())
        assertTrue(parametric.ok)
        assertEquals(221, parametric.value!!.polylines.first().second.size)

        val polar = Rm4ScienceOperations.executePlotSample("polar", listOf("cos(3*theta)"), -2.0, 2.0, -2.0, 2.0, emptyMap())
        assertTrue(polar.ok)
        assertEquals(221, polar.value!!.polylines.first().second.size)

        val vector = Rm4ScienceOperations.executePlotSample("vector_field", listOf("y", "-x"), -1.0, 1.0, -1.0, 1.0, emptyMap())
        assertTrue(vector.ok)
        assertEquals(100, vector.value!!.vectors.size)

        val surface = Rm4ScienceOperations.executePlotSample("surface3d", listOf("x^2+y^2"), -1.0, 1.0, -1.0, 1.0, emptyMap())
        assertTrue(surface.ok)
        assertEquals(17, surface.value!!.surface.size)
        assertEquals(17, surface.value!!.surface.first().size)

        val invalidRange = Rm4ScienceOperations.executePlotSample("function", listOf("x"), 1.0, 1.0, -1.0, 1.0, emptyMap())
        assertFalse(invalidRange.ok)
        val empty = Rm4ScienceOperations.executePlotSample("function", emptyList(), -1.0, 1.0, -1.0, 1.0, emptyMap())
        assertFalse(empty.ok)
        val unsupported = Rm4ScienceOperations.executePlotSample("unknown", listOf("x"), -1.0, 1.0, -1.0, 1.0, emptyMap())
        assertEquals(Rm4ScienceStatus.UNSUPPORTED, unsupported.status)
    }

    @Test
    fun `capability registry is complete and never advertises uninstalled backends as executable`() {
        val errors = Rm4ScienceCapabilityRegistry.validate(Rm4ScienceOperations.operationNames)
        assertTrue(errors.joinToString("; "), errors.isEmpty())
        val caps = run("""{"version":"1.0","operation":"capabilities"}""")
        assertEquals("1.0", caps.obj("result").text("registry_version"))
        val entries = caps.obj("result")["capabilities"] as JsonArray
        val ids = entries.map { (it as JsonObject).text("id") }
        assertEquals(ids.size, ids.toSet().size)
        Rm4ScienceCapabilityRegistry.capabilities.forEach { cap ->
            val entry = entries.first { (it as JsonObject).text("id") == cap.id } as JsonObject
            assertEquals(cap.availability.wireName, entry.text("state"))
            assertEquals(cap.operations, (entry["operations"] as JsonArray).map { it.jsonPrimitive.content })
        }
        assertTrue(Rm4ScienceCapabilityRegistry.isAvailable("matrix_linear_algebra"))
        assertFalse(Rm4ScienceCapabilityRegistry.isAvailable("computer_algebra_optional_backend"))
    }


    @Test
    fun `statistics histogram and time series plot sample are deterministic and protocol verified`() {
        val stats = run("""{"version":"1.0","operation":"plot_sample","kind":"statistics","values":[1,2,3,4,5]}""")
        assertEquals("APPROXIMATE", stats.text("status"))
        val result = stats.obj("result")
        assertEquals(5.0, result.double("sample_count"), 0.0)
        assertClose(3.0, result.double("mean"), 1e-12)
        assertClose(kotlin.math.sqrt(2.5), result.double("std_dev"), 1e-12)
        val bins = result.arr("bins")
        assertTrue(bins.size in 4..20)
        assertEquals(5, bins.sumOf { (it as JsonObject).double("count").toInt() })

        val ts = run("""{"version":"1.0","operation":"plot_sample","kind":"time_series","series":[{"name":"温度","x":[0,1,2],"values":[20,22,21]}]}""")
        assertEquals("APPROXIMATE", ts.text("status"))
        val series = ts.obj("result").arr("series")
        assertEquals(1, series.size)
        val first = series.first() as JsonObject
        assertEquals("温度", first.text("name"))
        assertEquals(listOf(20.0, 22.0, 21.0), first.arr("y").map { it.jsonPrimitive.doubleOrNull!! })

        val viaApi = Rm4ScienceOperations.executePlotSample(
            mode = "statistics",
            expressions = emptyList(),
            xMin = -1.0, xMax = 1.0, yMin = -1.0, yMax = 1.0,
            variables = emptyMap(),
            values = listOf(2.0, 2.0, 4.0, 4.0),
        )
        assertTrue(viaApi.ok)
        assertEquals(4, viaApi.value!!.histogram.sumOf { it.count })
        assertClose(3.0, viaApi.value!!.summary.getValue("mean"), 1e-12)

        val tsApi = Rm4ScienceOperations.executePlotSample(
            mode = "time_series",
            expressions = emptyList(),
            xMin = 0.0, xMax = 2.0, yMin = 0.0, yMax = 5.0,
            variables = emptyMap(),
            series = listOf(Rm4Series(name = "样本", values = listOf(1.0, 2.0, 4.0), x = listOf(0.0, 1.0, 2.0))),
        )
        assertTrue(tsApi.ok)
        assertEquals(3, tsApi.value!!.polylines.single().second.size)
        val invalid = run("""{"version":"1.0","operation":"plot_sample","kind":"statistics","values":[]}""")
        assertEquals("ERROR", invalid.text("status"))
    }

    @Test
    fun `geometry phasor and matrix transform plot sample are deterministic`() {
        val geometry = run("""{"version":"1.0","operation":"plot_sample","kind":"geometry","series":[{"name":"三角形","x":[0,1,0],"values":[0,0,1]}]}""")
        assertEquals("APPROXIMATE", geometry.text("status"))
        val lines = geometry.obj("result").arr("polylines")
        assertEquals(1, lines.size)
        val tri = lines.first() as JsonObject
        assertEquals("三角形", tri.text("name"))
        assertEquals(listOf(0.0, 1.0, 0.0), tri.arr("x").map { it.jsonPrimitive.doubleOrNull!! })
        assertEquals(listOf(0.0, 0.0, 1.0), tri.arr("y").map { it.jsonPrimitive.doubleOrNull!! })

        val phasor = run("""{"version":"1.0","operation":"plot_sample","kind":"phasor","series":[{"name":"U","values":[3,4]},{"name":"I","values":[1,-2]}]}""")
        assertEquals("APPROXIMATE", phasor.text("status"))
        val vectors = phasor.obj("result").arr("phasors")
        assertEquals(2, vectors.size)
        val u = vectors.first() as JsonObject
        assertEquals("U", u.text("name"))
        assertEquals(3.0, u.double("re"), 0.0)
        assertEquals(4.0, u.double("im"), 0.0)

        val transform = run("""{"version":"1.0","operation":"plot_sample","kind":"matrix_transform","matrix":[[0,-1],[1,0]],"series":[{"name":"方形","x":[1,1,-1,-1],"values":[1,-1,-1,1]}]}""")
        assertEquals("APPROXIMATE", transform.text("status"))
        val transformed = transform.obj("result").arr("polylines").first() as JsonObject
        assertEquals(listOf(-1.0, 1.0, 1.0, -1.0), transformed.arr("x").map { it.jsonPrimitive.doubleOrNull!! })
        assertEquals(listOf(1.0, 1.0, -1.0, -1.0), transformed.arr("y").map { it.jsonPrimitive.doubleOrNull!! })
        val reference = transform.obj("result").arr("reference").first() as JsonObject
        assertEquals(listOf(1.0, 1.0, -1.0, -1.0), reference.arr("x").map { it.jsonPrimitive.doubleOrNull!! })

        val apiGeometry = Rm4ScienceOperations.executePlotSample(
            mode = "geometry",
            expressions = emptyList(),
            xMin = -2.0, xMax = 2.0, yMin = -2.0, yMax = 2.0,
            variables = emptyMap(),
            series = listOf(Rm4Series(name = "正方形", x = listOf(1.0, 1.0, -1.0, -1.0), values = listOf(1.0, -1.0, -1.0, 1.0))),
        )
        assertTrue(apiGeometry.ok)
        assertEquals(4, apiGeometry.value!!.polylines.single().second.size)
        val apiPhasor = Rm4ScienceOperations.executePlotSample(
            mode = "phasor",
            expressions = emptyList(),
            xMin = -1.0, xMax = 1.0, yMin = -1.0, yMax = 1.0,
            variables = emptyMap(),
            series = listOf(Rm4Series(name = "A", values = listOf(1.0, 2.0))),
        )
        assertTrue(apiPhasor.ok)
        assertEquals("A" to (1.0 to 2.0), apiPhasor.value!!.phasorVectors.single())
        val apiTransform = Rm4ScienceOperations.executePlotSample(
            mode = "matrix_transform",
            expressions = emptyList(),
            xMin = -2.0, xMax = 2.0, yMin = -2.0, yMax = 2.0,
            variables = emptyMap(),
            series = listOf(Rm4Series(name = "线段", x = listOf(1.0, 2.0), values = listOf(0.0, 0.0))),
            matrix = listOf(listOf(2.0, 0.0), listOf(0.0, 3.0)),
        )
        assertTrue(apiTransform.ok)
        assertEquals(listOf(2.0 to 0.0, 4.0 to 0.0), apiTransform.value!!.polylines.single().second)
        assertEquals(listOf(1.0 to 0.0, 2.0 to 0.0), apiTransform.value!!.referencePolylines.single().second)
        val badShape = run("""{"version":"1.0","operation":"plot_sample","kind":"matrix_transform","matrix":[[1,0]],"series":[{"x":[0,1],"values":[0,1]}]}""")
        assertEquals("ERROR", badShape.text("status"))
    }

    @Test
    fun `subject module registry covers general disciplines and references only known operations`() {
        val knownPlots = setOf("function", "implicit", "parametric", "polar", "vector_field", "contour", "surface3d", "statistics", "distribution", "time_series", "geometry", "phasor", "matrix_transform")
        val knownRenders = setOf("math", "table", "chemistry", "science_calc", "science_plot", "circuit", "waveform", "simulator", "chart", "details", "quiz", "text")
        val errors = Rm4SubjectModuleRegistry.validate(Rm4ScienceOperations.operationNames, knownPlots, knownRenders)
        assertTrue(errors.joinToString("; "), errors.isEmpty())
        val ids = Rm4SubjectModuleRegistry.modules.map { it.id }
        assertTrue(ids.containsAll(listOf("mathematics", "physics", "chemistry", "statistics", "engineering")))
        val caps = run("""{"version":"1.0","operation":"capabilities"}""")
        val modules = caps.obj("result").arr("subject_modules")
        assertEquals(ids, modules.map { (it as JsonObject).text("id") })
        assertEquals("1.0", caps.obj("result").text("subject_modules_version"))
    }

    @Test
    fun `invalid arguments produce structured errors without crashing`() {
        val badMatrix = run("""{"version":"1.0","operation":"matrix_inverse","matrix":[[1,2],[3]]}""")
        assertEquals("ERROR", badMatrix.text("status"))
        assertTrue(badMatrix.text("message").contains("参数错误"))
        val missing = run("""{"version":"1.0","operation":"adaptive_integral","expression":"x"}""")
        assertEquals("ERROR", missing.text("status"))
        val badStats = run("""{"version":"1.0","operation":"describe","values":[1,2,3],"matrix":[]}""")
        assertEquals("COMPUTED", badStats.text("status"))
        val nonFiniteLike = run("""{"version":"1.0","operation":"describe","values":[]}""")
        assertEquals("ERROR", nonFiniteLike.text("status"))
        val badPlot = run("""{"version":"1.0","operation":"plot_sample","kind":"unknown","expression":"x"}""")
        assertEquals("UNSUPPORTED", badPlot.text("status"))
        assertNull(run("""{"version":"1.0","operation":"evaluate_real","expression":"x"}""")["result"]?.takeIf { it !is kotlinx.serialization.json.JsonNull })
    }
}
