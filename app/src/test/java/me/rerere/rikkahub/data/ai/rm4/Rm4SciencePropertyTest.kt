package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.Random

/**
 * 确定性随机性质测试：使用表达式恒等式、矩阵残差、数值微积分与单位往返等独立不变量，
 * 捕获优先级、浮点稳定性和单位换算中的回归，不依赖外部 API。
 */
class Rm4SciencePropertyTest {
    private val random = Random(20261222L)

    private fun close(expected: Double, actual: Double, tolerance: Double = 1e-7): Boolean =
        kotlin.math.abs(expected - actual) <= tolerance * maxOf(1.0, kotlin.math.abs(expected), kotlin.math.abs(actual))

    private fun num(value: Double): String = String.format(Locale.US, "%.8f", value)

    @Test
    fun `expression parser satisfies algebraic and trigonometric identities for random values`() {
        repeat(120) {
            val a = random.nextDouble() * 4.0 - 2.0
            val b = random.nextDouble() * 4.0 - 2.0
            val c = random.nextDouble() * 3.0 - 1.5
            val vars = mapOf("a" to a, "b" to b, "c" to c)
            val left = Rm4ScienceEngine.evaluateReal("(a+b)*c", vars)
            val right = Rm4ScienceEngine.evaluateReal("a*c+b*c", vars)
            assertTrue(left.ok && right.ok)
            assertTrue("distributive mismatch: $a $b $c", close(left.value!!, right.value!!, 1e-9))

            val trig = Rm4ScienceEngine.evaluateReal("sin(${num(a)})^2+cos(${num(a)})^2")
            assertTrue(trig.ok)
            assertTrue("trig identity mismatch at $a", close(1.0, trig.value!!, 1e-9))

            val x = random.nextDouble() * 3.0 + 0.1
            val identity = Rm4ScienceEngine.evaluateReal("ln(exp(${num(x)}))")
            assertTrue(identity.ok)
            assertTrue("ln/exp mismatch at $x", close(x, identity.value!!, 1e-7))

            val base = random.nextDouble() * 3.0 + 0.5
            val product = Rm4ScienceEngine.evaluateReal("${num(base)}^2*${num(base)}^3")
            val power = Rm4ScienceEngine.evaluateReal("${num(base)}^5")
            assertTrue(product.ok && power.ok)
            assertTrue(close(product.value!!, power.value!!, 1e-9))
        }
    }

    @Test
    fun `random invertible two by two matrices satisfy inverse and linear solve residuals`() {
        var checked = 0
        repeat(200) {
            val a = random.nextInt(9) - 4
            val b = random.nextInt(9) - 4
            val c = random.nextInt(9) - 4
            val d = random.nextInt(9) - 4
            val det = a * d - b * c
            if (det == 0) return@repeat
            val matrix = Rm4Matrix.parse("[[$a,$b],[$c,$d]]")!!
            val inverse = matrix.inverse()
            assertTrue("non-singular matrix must invert", inverse != null)
            val product = matrix * inverse!!
            for (r in 0..1) for (col in 0..1) {
                val expected = if (r == col) 1.0 else 0.0
                assertTrue("inverse residual", close(expected, product!!.rows[r][col], 1e-9))
            }
            val rhs = listOf(random.nextDouble() * 10 - 5, random.nextDouble() * 10 - 5)
            val solution = matrix.solve(rhs)
            assertTrue(solution != null)
            for (r in 0..1) {
                val ax = matrix.rows[r][0] * solution!![0] + matrix.rows[r][1] * solution[1]
                assertTrue("solve residual", close(rhs[r], ax, 1e-9))
            }
            checked++
        }
        assertTrue("expected enough invertible random matrices", checked > 100)
    }

    @Test
    fun `random numerical calculus and unit conversions agree with analytical results`() {
        repeat(40) {
            val a = random.nextDouble() * 2.0 + 0.2
            val b = random.nextDouble() * 2.0 - 1.0
            val x = random.nextDouble() * 1.2 - 0.6
            val derivative = Rm4ScienceEngine.numericalDerivative("$a*x^2+$b*x", "x", x)
            assertTrue(derivative.ok)
            assertTrue("derivative mismatch", close(2.0 * a * x + b, derivative.value!!, 1e-4))

            val integral = Rm4ScienceEngine.adaptiveIntegral("$a*x^2+$b", "x", 0.0, 1.0, tolerance = 1e-9)
            assertTrue(integral.ok)
            assertTrue("integral mismatch", close(a / 3.0 + b, integral.value!!, 1e-7))

            val celsius = random.nextDouble() * 300.0 - 100.0
            val fahrenheit = Rm4ScienceEngine.convertUnit(celsius, "degC", "degF").value!!
            val back = Rm4ScienceEngine.convertUnit(fahrenheit, "degF", "degC").value!!
            assertTrue("temperature roundtrip", close(celsius, back, 1e-9))

            val meters = random.nextDouble() * 5000.0
            val cm = Rm4ScienceEngine.convertUnit(meters, "m", "cm").value!!
            val km = Rm4ScienceEngine.convertUnit(cm, "cm", "km").value!!
            assertTrue("length roundtrip", close(meters / 1000.0, km, 1e-9))
        }
    }

    @Test
    fun `dimensional analysis accepts physical identities and rejects random invalid additions`() {
        fun dims(expression: String, vars: Map<String, String>, targetUnit: String? = null): Rm4ScienceResult<List<Int>> =
            Rm4ScienceEngine.checkDimensions(expression, vars, targetUnit)
        assertTrue(dims("m*v^2/2", mapOf("m" to "kg", "v" to "m/s")).ok)
        assertTrue(dims("m*g*h", mapOf("m" to "kg", "g" to "m/s^2", "h" to "m")).value ==
            Rm4ScienceEngine.dimensionOf("J"))
        assertTrue(dims("I^2*R*t", mapOf("I" to "A", "R" to "ohm", "t" to "s")).value ==
            Rm4ScienceEngine.dimensionOf("J"))
        assertTrue(dims("F*d", mapOf("F" to "N", "d" to "m"), "J").ok)
        assertTrue(dims("V*I", mapOf("V" to "V", "I" to "A"), "W").ok)
        assertTrue(dims("sqrt(m^2)", mapOf("m" to "m"), "m").ok)
        val units = listOf("m", "kg", "s", "A", "K", "mol", "cd", "N", "J", "W", "Pa", "V", "ohm", "F", "Wb", "T", "H")
        repeat(30) {
            val u = units[random.nextInt(units.size)]
            val v = units[random.nextInt(units.size)]
            val result = dims("x+y", mapOf("x" to u, "y" to v))
            val sameDim = Rm4ScienceEngine.dimensionOf(u) == Rm4ScienceEngine.dimensionOf(v)
            assertTrue("dimension mismatch for $u + $v", result.ok == sameDim)
        }
    }
}
