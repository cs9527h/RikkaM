package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 全领域计算准确性的独立参考值回归：期望值来自解析解/数学定义，不使用待测实现生成。 */
class Rm4ScienceAccuracyReferenceTest {
    private fun run(json: String): JsonObject = Rm4ScienceOperations.executeJson(json)
    private fun JsonObject.num(key: String): Double = getValue(key).jsonPrimitive.doubleOrNull ?: error("not number: $key")
    private fun assertClose(expected: Double, actual: Double, tol: Double) {
        assertTrue("expected=$expected actual=$actual tol=$tol", abs(expected - actual) <= tol)
    }

    @Test
    fun `analytic references across algebra calculus probability units and matrices`() {
        val trig = run("""{"version":"1.0","operation":"evaluate_real","expression":"sin(pi/6)^2+cos(pi/6)^2"}""")
        assertEquals("COMPUTED", trig.getValue("status").jsonPrimitive.content)
        assertClose(1.0, trig.num("result"), 1e-12)

        val integral = run("""{"version":"1.0","operation":"adaptive_integral","expression":"x^2","a":0,"b":3}""")
        assertEquals("APPROXIMATE", integral.getValue("status").jsonPrimitive.content)
        assertClose(9.0, integral.num("result"), 1e-5)

        val decay = run("""{"version":"1.0","operation":"solve_ode","expression":"-y","t0":0,"y0":1,"t1":1,"steps":200}""")
        val last = (decay.getValue("result") as kotlinx.serialization.json.JsonArray).last() as JsonObject
        assertClose(kotlin.math.exp(-1.0), last.num("y"), 2e-3)

        val cdf = run("""{"version":"1.0","operation":"normal_cdf","x":1.959963984540054}""")
        assertClose(0.975, cdf.num("result"), 1e-4)

        val stats = run("""{"version":"1.0","operation":"describe","values":[1,2,3,4,5]}""")
        val statsResult = stats.getValue("result") as JsonObject
        assertClose(3.0, statsResult.num("mean"), 1e-12)
        assertClose(2.5, statsResult.num("variance"), 1e-12)

        val temp = run("""{"version":"1.0","operation":"convert_unit","value":100,"from_unit":"degC","to_unit":"K"}""")
        assertClose(373.15, temp.num("result"), 1e-9)

        val det = run("""{"version":"1.0","operation":"matrix_determinant","matrix":[[0,-1],[1,0]]}""")
        assertClose(1.0, det.num("result"), 1e-12)

        val square = run("""{"version":"1.0","operation":"evaluate_complex","expression":"(1+i)^2"}""")
        val c = square.getValue("result") as JsonObject
        assertClose(0.0, c.num("re"), 1e-12)
        assertClose(2.0, c.num("im"), 1e-12)

        val molar = run("""{"version":"1.0","operation":"evaluate_high_precision","expression":"2*18.01528+32.00","variables":{}}""")
        assertEquals("EXACT", molar.getValue("status").jsonPrimitive.content)
        assertEquals("68.03056", molar.getValue("result").jsonPrimitive.content)
    }
}
