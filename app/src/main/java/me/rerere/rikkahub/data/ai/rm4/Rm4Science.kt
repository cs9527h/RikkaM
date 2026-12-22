package me.rerere.rikkahub.data.ai.rm4

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 科学计算结果状态：明确区分已验证数值、近似数值与不支持，不编造答案。 */
enum class Rm4ScienceStatus { VERIFIED, APPROXIMATE, UNSUPPORTED, ERROR }

data class Rm4ScienceResult<T>(
    val value: T? = null,
    val status: Rm4ScienceStatus,
    val message: String = "",
) {
    val ok: Boolean get() = value != null
}

data class Rm4Complex(val re: Double, val im: Double = 0.0) {
    operator fun plus(other: Rm4Complex) = Rm4Complex(re + other.re, im + other.im)
    operator fun minus(other: Rm4Complex) = Rm4Complex(re - other.re, im - other.im)
    operator fun times(other: Rm4Complex) = Rm4Complex(re * other.re - im * other.im, re * other.im + im * other.re)
    operator fun div(other: Rm4Complex): Rm4Complex {
        val denom = other.re * other.re + other.im * other.im
        if (denom == 0.0) return Rm4Complex(Double.NaN, Double.NaN)
        return Rm4Complex((re * other.re + im * other.im) / denom, (im * other.re - re * other.im) / denom)
    }
    fun abs(): Double = hypot(re, im)
    fun arg(): Double = atan2(if (im == 0.0) 0.0 else im, re)
    fun conj() = Rm4Complex(re, -im)
    fun exp() = Rm4Complex(exp(re) * cos(im), exp(re) * sin(im))
    fun sqrt(): Rm4Complex {
        val r = abs()
        val theta = arg() / 2.0
        return Rm4Complex(sqrt(r) * cos(theta), sqrt(r) * sin(theta))
    }
    fun pow(other: Rm4Complex): Rm4Complex {
        if (re == 0.0 && im == 0.0) return if (other == Rm4Complex(0.0)) Rm4Complex(1.0) else Rm4Complex(0.0)
        val mag = exp(other.re * ln(abs()) - other.im * arg())
        val ang = other.im * ln(abs()) + other.re * arg()
        return Rm4Complex(mag * cos(ang), mag * sin(ang))
    }
    fun isFinite(): Boolean = re.isFinite() && im.isFinite()
}

data class Rm4Matrix(val rows: List<List<Double>>) {
    val rowCount: Int get() = rows.size
    val colCount: Int get() = rows.firstOrNull()?.size ?: 0
    fun transpose(): Rm4Matrix = Rm4Matrix((0 until colCount).map { c -> rows.indices.map { r -> rows[r][c] } })
    operator fun times(other: Rm4Matrix): Rm4Matrix? {
        if (colCount != other.rowCount) return null
        return Rm4Matrix((0 until rowCount).map { r ->
            (0 until other.colCount).map { c ->
                (0 until colCount).sumOf { k -> rows[r][k] * other.rows[k][c] }
            }
        })
    }
    fun determinant(): Double? {
        if (rowCount != colCount || rowCount == 0) return null
        val a = rows.map { it.toMutableList() }.toMutableList()
        var det = 1.0
        for (col in 0 until rowCount) {
            var pivot = col
            while (pivot < rowCount && abs(a[pivot][col]) < 1e-12) pivot++
            if (pivot == rowCount) return 0.0
            if (pivot != col) { val t = a[pivot]; a[pivot] = a[col]; a[col] = t; det = -det }
            val pv = a[col][col]
            det *= pv
            for (r in col + 1 until rowCount) {
                val factor = a[r][col] / pv
                for (c in col until rowCount) a[r][c] -= factor * a[col][c]
            }
        }
        return det.takeIf { it.isFinite() }
    }
    fun inverse(): Rm4Matrix? {
        if (rowCount != colCount || rowCount == 0) return null
        val n = rowCount
        val a = rows.map { it.toMutableList() }.toMutableList()
        val inv = Array(n) { r -> DoubleArray(n) { c -> if (r == c) 1.0 else 0.0 } }
        for (col in 0 until n) {
            var pivot = col
            while (pivot < n && abs(a[pivot][col]) < 1e-12) pivot++
            if (pivot == n) return null
            if (pivot != col) { val t = a[pivot]; a[pivot] = a[col]; a[col] = t; val ti = inv[pivot]; inv[pivot] = inv[col]; inv[col] = ti }
            val pv = a[col][col]
            for (c in 0 until n) { a[col][c] /= pv; inv[col][c] /= pv }
            for (r in 0 until n) if (r != col) {
                val factor = a[r][col]
                if (factor != 0.0) for (c in 0 until n) { a[r][c] -= factor * a[col][c]; inv[r][c] -= factor * inv[col][c] }
            }
        }
        return Rm4Matrix(inv.map { it.toList() })
    }
    /** 高斯消元求解方阵线性方程组 A*x=b；奇异或维度不匹配返回 null。 */
    fun solve(rhs: List<Double>): List<Double>? {
        if (rowCount != colCount || rowCount == 0 || rhs.size != rowCount) return null
        val n = rowCount
        val a = rows.map { it.toMutableList() }.toMutableList()
        val b = rhs.toMutableList()
        for (col in 0 until n) {
            var pivot = col
            while (pivot < n && abs(a[pivot][col]) < 1e-12) pivot++
            if (pivot == n) return null
            if (pivot != col) {
                val t = a[pivot]; a[pivot] = a[col]; a[col] = t
                val tb = b[pivot]; b[pivot] = b[col]; b[col] = tb
            }
            val pv = a[col][col]
            for (c in col until n) a[col][c] /= pv
            b[col] /= pv
            for (r in 0 until n) if (r != col) {
                val factor = a[r][col]
                if (factor != 0.0) {
                    for (c in col until n) a[r][c] -= factor * a[col][c]
                    b[r] -= factor * b[col]
                }
            }
        }
        return b.takeIf { values -> values.all { it.isFinite() } }
    }

    companion object {
        fun parse(raw: String): Rm4Matrix? {
            val rawRows = Regex("\\[([^\\[\\]]*)]").findAll(raw).map { it.groupValues[1].trim() }.toList()
            if (rawRows.isEmpty()) return null
            val rows = mutableListOf<List<Double>>()
            for (inner in rawRows) {
                if (inner.isEmpty()) { rows += emptyList<Double>(); continue }
                val values = mutableListOf<Double>()
                for (token in inner.split(',')) {
                    val v = token.trim().toDoubleOrNull() ?: return null
                    values += v
                }
                rows += values
            }
            if (rows.isEmpty() || rows.any { it.size != rows[0].size }) return null
            return Rm4Matrix(rows)
        }
    }
}

data class Rm4Polynomial(val coeffs: Map<Int, Double>) {
    fun simplified(): Rm4Polynomial = Rm4Polynomial(coeffs.filterValues { abs(it) > 1e-12 })
    operator fun plus(o: Rm4Polynomial): Rm4Polynomial {
        val out = coeffs.toMutableMap(); o.coeffs.forEach { (k, v) -> out[k] = (out[k] ?: 0.0) + v }; return Rm4Polynomial(out).simplified()
    }
    operator fun minus(o: Rm4Polynomial): Rm4Polynomial {
        val out = coeffs.toMutableMap(); o.coeffs.forEach { (k, v) -> out[k] = (out[k] ?: 0.0) - v }; return Rm4Polynomial(out).simplified()
    }
    operator fun times(o: Rm4Polynomial): Rm4Polynomial {
        val out = mutableMapOf<Int, Double>()
        coeffs.forEach { (k1, v1) -> o.coeffs.forEach { (k2, v2) -> out[k1 + k2] = (out[k1 + k2] ?: 0.0) + v1 * v2 } }
        return Rm4Polynomial(out).simplified()
    }
    fun pow(n: Int): Rm4Polynomial? {
        if (n !in 0..20) return null
        var result = Rm4Polynomial(mapOf(0 to 1.0))
        repeat(n) { result *= this }
        return result
    }
    fun derivative(): Rm4Polynomial = Rm4Polynomial(coeffs.mapNotNull { (k, v) -> if (k > 0) k - 1 to v * k else null }.toMap()).simplified()
    fun integral(): Rm4Polynomial = Rm4Polynomial(coeffs.entries.associate { (k, v) -> (k + 1) to v / (k + 1) }).simplified()
    private fun formatCoefficient(value: Double): String {
        val raw = String.format(java.util.Locale.US, "%.6g", value)
        return if (raw.contains('.') && !raw.contains('e', ignoreCase = true)) raw.trimEnd('0').trimEnd('.') else raw
    }

    fun format(variable: String = "x"): String = simplified().coeffs.entries.sortedByDescending { it.key }.joinToString(" + ") { (k, v) ->
        val coefficient = formatCoefficient(v)
        when (k) {
            0 -> coefficient
            1 -> "${coefficient}*$variable"
            else -> "${coefficient}*$variable^$k"
        }
    }.ifBlank { "0" }
}

object Rm4ScienceEngine {
    fun evaluateReal(expression: String, variables: Map<String, Double> = emptyMap()): Rm4ScienceResult<Double> {
        if (expression.isBlank()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "表达式为空")
        val value = Rm4Expression.evaluate(expression, variables)
            ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "无法求值：表达式超出安全求值器支持范围或含未定义变量")
        return Rm4ScienceResult(value, Rm4ScienceStatus.VERIFIED)
    }

    /** BigDecimal 高精度四则/整数幂/平方根求值（不支持三角函数时返回 null，由调用方如实提示）。 */
    fun evaluateHighPrecision(expression: String, variables: Map<String, BigDecimal> = emptyMap()): String? {
        if (expression.isBlank() || expression.length > 512) return null
        return try {
            val parser = HighPrecisionParser(expression, variables.entries.associate { it.key.lowercase() to it.value } + mapOf(
                "pi" to BigDecimal("3.14159265358979323846264338327950288419716939937510"),
                "e" to BigDecimal("2.71828182845904523536028747135266249775724709369995"),
            ))
            val v = parser.parse(0)
            parser.skip()
            if (!parser.atEnd || parser.hasUnsupported) null else v.round(MathContext.DECIMAL128).stripTrailingZeros().toPlainString()
        } catch (_: Exception) { null }
    }

    private class HighPrecisionParser(private val s: String, private val vars: Map<String, BigDecimal>) {
        private var pos = 0
        var hasUnsupported = false
        val atEnd get() = pos >= s.length
        fun skip() { while (pos < s.length && s[pos].isWhitespace()) pos++ }
        fun parse(min: Int): BigDecimal {
            var left = parseUnary()
            while (true) {
                skip(); if (atEnd) break
                val op = s[pos]
                val prec = when (op) { '+', '-' -> 1; '*', '/' -> 2; '^' -> 3; else -> 0 }
                if (prec == 0 || prec < min) break
                pos++
                val right = parse(if (op == '^') prec else prec + 1)
                left = when (op) {
                    '+' -> left + right; '-' -> left - right; '*' -> left * right
                    '/' -> if (right.compareTo(BigDecimal.ZERO) == 0) throw ArithmeticException() else left.divide(right, MathContext.DECIMAL128)
                    '^' -> { val n = right.toInt(); if (n in 0..100 && right.compareTo(BigDecimal(n)) == 0) left.pow(n, MathContext.DECIMAL128) else { hasUnsupported = true; BigDecimal.ZERO } }
                    else -> BigDecimal.ZERO
                }
            }
            return left
        }
        private fun parseUnary(): BigDecimal {
            skip(); if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) { val sign = s[pos++]; val v = parseUnary(); return if (sign == '-') v.negate() else v }
            return parsePrimary()
        }
        private fun parsePrimary(): BigDecimal {
            skip(); if (atEnd) throw IllegalArgumentException()
            if (s[pos] == '(') { pos++; val v = parse(0); skip(); if (atEnd || s[pos] != ')') throw IllegalArgumentException(); pos++; return v }
            if (s[pos].isDigit() || s[pos] == '.') {
                val start = pos; while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                return BigDecimal(s.substring(start, pos))
            }
            if (s[pos].isLetter() || s[pos] == '_') {
                val start = pos; while (pos < s.length && (s[pos].isLetterOrDigit() || s[pos] == '_')) pos++
                val name = s.substring(start, pos).lowercase(); skip()
                if (!atEnd && s[pos] == '(') { hasUnsupported = true; return BigDecimal.ZERO }
                return vars[name] ?: run { hasUnsupported = true; BigDecimal.ZERO }
            }
            throw IllegalArgumentException()
        }
    }

    fun evaluateComplex(expression: String): Rm4ScienceResult<Rm4Complex> {
        if (expression.isBlank() || expression.length > 512) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "表达式为空或过长")
        return try {
            val parser = ComplexParser(expression)
            val v = parser.parse(0); parser.skip()
            if (!parser.atEnd) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "复数表达式存在未解析字符")
            if (!v.isFinite()) Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "复数结果非有限值或除零")
            else Rm4ScienceResult(v, Rm4ScienceStatus.VERIFIED, "精确复数运算")
        } catch (_: Exception) { Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "不支持的复数表达式") }
    }

    private class ComplexParser(private val s: String) {
        private var pos = 0
        fun skip() { while (pos < s.length && s[pos].isWhitespace()) pos++ }
        val atEnd get() = pos >= s.length
        fun parse(min: Int): Rm4Complex {
            var left = parseUnary()
            while (true) {
                skip(); if (atEnd) break
                val op = s[pos]
                val prec = when (op) { '+', '-' -> 1; '*', '/' -> 2; '^' -> 3; else -> 0 }
                if (prec == 0 || prec < min) break
                pos++
                val right = parse(if (op == '^') prec else prec + 1)
                left = when (op) { '+' -> left + right; '-' -> left - right; '*' -> left * right; '/' -> left / right; '^' -> left.pow(right); else -> left }
            }
            return left
        }
        private fun parseUnary(): Rm4Complex {
            skip(); if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) { val sign = s[pos++]; val v = parseUnary(); return if (sign == '-') Rm4Complex(-v.re, if (v.im == 0.0) 0.0 else -v.im) else v }
            return parsePrimary()
        }
        private fun parsePrimary(): Rm4Complex {
            skip(); if (atEnd) error("end")
            if (s[pos] == '(') { pos++; val v = parse(0); skip(); if (atEnd || s[pos] != ')') error(")"); pos++; return v }
            if (s[pos].isDigit() || s[pos] == '.') {
                val start = pos; while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                return Rm4Complex(s.substring(start, pos).toDouble())
            }
            if (s[pos].isLetter()) {
                val start = pos; while (pos < s.length && s[pos].isLetter()) pos++
                val name = s.substring(start, pos).lowercase(); skip()
                if (name == "i") return Rm4Complex(0.0, 1.0)
                if (name == "pi") return Rm4Complex(Math.PI)
                if (name == "e") return Rm4Complex(Math.E)
                if (!atEnd && s[pos] == '(') {
                    pos++; val a = parse(0); skip(); if (atEnd || s[pos] != ')') error(")"); pos++
                    return when (name) {
                        "abs" -> Rm4Complex(a.abs()); "arg" -> Rm4Complex(a.arg()); "conj" -> a.conj()
                        "exp" -> a.exp(); "sqrt" -> a.sqrt(); "sin" -> Rm4Complex(sin(a.re) * kotlin.math.cosh(a.im), cos(a.re) * kotlin.math.sinh(a.im))
                        "cos" -> Rm4Complex(cos(a.re) * kotlin.math.cosh(a.im), -sin(a.re) * kotlin.math.sinh(a.im))
                        else -> error("fn")
                    }
                }
            }
            error("char")
        }
    }

    fun parsePolynomial(expression: String, variable: String = "x"): Rm4Polynomial? {
        if (expression.isBlank() || expression.length > 512) return null
        return try {
            val compact = expression.replace(" ", "").lowercase()
            val p = PolyParser(compact, variable.lowercase())
            val r = p.parse(0); if (p.pos != compact.length) return null; r.simplified()
        } catch (_: Exception) { null }
    }

    private class PolyParser(private val s: String, private val variable: String) {
        var pos = 0
        fun parse(min: Int): Rm4Polynomial {
            var left = parseUnary()
            while (pos < s.length) {
                val op = s[pos]
                val prec = when (op) { '+', '-' -> 1; '*' -> 2; '^' -> 3; else -> 0 }
                if (prec == 0 || prec < min) break
                pos++
                val right = parse(if (op == '^') prec else prec + 1)
                left = when (op) { '+' -> left + right; '-' -> left - right; '*' -> left * right; '^' -> {
                    val rawExp = right.coeffs[0]?.takeIf { right.coeffs.size == 1 } ?: error("pow")
                    val rounded = kotlin.math.round(rawExp)
                    if (abs(rawExp - rounded) > 1e-9) error("pow")
                    left.pow(rounded.toInt()) ?: error("pow")
                }; else -> left }
            }
            return left
        }
        private fun parseUnary(): Rm4Polynomial {
            if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) { val sign = s[pos++]; val v = parseUnary(); return if (sign == '-') Rm4Polynomial(mapOf(0 to 0.0)) - v else v }
            return parsePrimary()
        }
        private fun parsePrimary(): Rm4Polynomial {
            if (pos >= s.length) error("end")
            if (s[pos] == '(') { pos++; val v = parse(0); if (pos >= s.length || s[pos] != ')') error(")"); pos++; return v }
            if (s[pos].isDigit() || s[pos] == '.') {
                val start = pos; while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                return Rm4Polynomial(mapOf(0 to s.substring(start, pos).toDouble()))
            }
            if (s[pos] == variable[0]) { pos++; return Rm4Polynomial(mapOf(1 to 1.0)) }
            error("char")
        }
    }

    fun solvePolynomialEquation(left: String, right: String, variable: String = "x"): Rm4ScienceResult<List<Double>> {
        val lp = parsePolynomial(left, variable) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "左侧不是支持的多项式")
        val rp = parsePolynomial(right, variable) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "右侧不是支持的多项式")
        val p = (lp - rp).simplified()
        if (p.coeffs.keys.any { it > 2 }) return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "仅支持一次/二次多项式方程解析解")
        val c = (p.coeffs[0] ?: 0.0); val b = (p.coeffs[1] ?: 0.0); val a = (p.coeffs[2] ?: 0.0)
        if (abs(a) < 1e-12) {
            if (abs(b) < 1e-12) return if (abs(c) < 1e-12) Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "恒等式，解集无限") else Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "无解")
            return Rm4ScienceResult(listOf(-c / b), Rm4ScienceStatus.VERIFIED)
        }
        val disc = b * b - 4 * a * c
        if (disc < -1e-12) return Rm4ScienceResult(emptyList(), Rm4ScienceStatus.VERIFIED, "无实数解")
        if (abs(disc) < 1e-12) return Rm4ScienceResult(listOf(-b / (2 * a)), Rm4ScienceStatus.VERIFIED)
        val root = sqrt(disc)
        return Rm4ScienceResult(listOf((-b - root) / (2 * a), (-b + root) / (2 * a)).sorted(), Rm4ScienceStatus.VERIFIED)
    }

    fun symbolicDerivative(expression: String, variable: String = "x"): Rm4ScienceResult<String> {
        val p = parsePolynomial(expression, variable) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "当前仅支持多项式符号求导")
        return Rm4ScienceResult(p.derivative().format(variable), Rm4ScienceStatus.VERIFIED)
    }

    fun symbolicIntegral(expression: String, variable: String = "x"): Rm4ScienceResult<String> {
        val p = parsePolynomial(expression, variable) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "当前仅支持多项式符号不定积分")
        return Rm4ScienceResult(p.integral().format(variable) + " + C", Rm4ScienceStatus.VERIFIED)
    }

    fun numericalDerivative(expression: String, variable: String = "x", at: Double, base: Map<String, Double> = emptyMap()): Rm4ScienceResult<Double> {
        val h = maxOf(1e-6, abs(at) * 1e-6)
        val f1 = Rm4Expression.evaluate(expression, base + (variable to at + h)) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "无法求值")
        val f0 = Rm4Expression.evaluate(expression, base + (variable to at - h)) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "无法求值")
        val v = (f1 - f0) / (2 * h)
        return if (v.isFinite()) Rm4ScienceResult(v, Rm4ScienceStatus.APPROXIMATE, "中心差分近似（h=$h）") else Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "导数非有限（奇异点或定义域外）")
    }

    fun numericalIntegral(expression: String, variable: String = "x", a: Double, b: Double, intervals: Int = 1000, base: Map<String, Double> = emptyMap()): Rm4ScienceResult<Double> {
        if (!a.isFinite() || !b.isFinite() || a == b) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分区间不合法")
        val n = intervals.coerceIn(2, 20_000).let { if (it % 2 == 0) it else it + 1 }
        val h = (b - a) / n
        var sum = (Rm4Expression.evaluate(expression, base + (variable to a)) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "端点不可求值")) +
            (Rm4Expression.evaluate(expression, base + (variable to b)) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "端点不可求值"))
        for (i in 1 until n) {
            val x = a + i * h
            val y = Rm4Expression.evaluate(expression, base + (variable to x)) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分区间内存在不可求值点")
            sum += (if (i % 2 == 0) 2.0 else 4.0) * y
        }
        val value = sum * h / 3.0
        return if (value.isFinite()) Rm4ScienceResult(value, Rm4ScienceStatus.APPROXIMATE, "Simpson 数值积分（n=$n）") else Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分结果非有限")
    }

    /** 偏导数：固定其它变量，对指定变量做中心差分。 */
    fun partialDerivative(
        expression: String,
        variable: String,
        at: Double,
        base: Map<String, Double> = emptyMap(),
    ): Rm4ScienceResult<Double> = numericalDerivative(expression, variable, at, base)

    /** 自适应 Simpson 数值积分，返回结果与估计误差；端点或采样点不可求值时如实返回不支持。 */
    fun adaptiveIntegral(
        expression: String,
        variable: String = "x",
        a: Double,
        b: Double,
        tolerance: Double = 1e-7,
        maxDepth: Int = 12,
        base: Map<String, Double> = emptyMap(),
    ): Rm4ScienceResult<Double> {
        if (!a.isFinite() || !b.isFinite() || a == b) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分区间不合法")
        val eps = tolerance.takeIf { it.isFinite() && it > 0 }?.coerceIn(1e-12, 1.0) ?: 1e-7
        val depthLimit = maxDepth.coerceIn(1, 20)
        val sign = if (b < a) -1.0 else 1.0
        val lo = minOf(a, b); val hi = maxOf(a, b)
        val maxEvaluations = 8192
        var evaluations = 0
        fun f(x: Double): Double? {
            if (evaluations >= maxEvaluations) return null
            evaluations++
            return Rm4Expression.evaluate(expression, base + (variable to x))?.takeIf { it.isFinite() }
        }
        fun simpson(x0: Double, x2: Double, f0: Double, f1: Double, f2: Double): Double = (x2 - x0) * (f0 + 4.0 * f1 + f2) / 6.0
        val fa = f(lo) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分端点不可求值")
        val fb = f(hi) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分端点不可求值")
        val mid = (lo + hi) / 2.0
        val fm = f(mid) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分中点不可求值")
        val whole = simpson(lo, hi, fa, fm, fb)
        fun recurse(x0: Double, x2: Double, f0: Double, f2: Double, fmPrev: Double, wholeSeg: Double, epsSeg: Double, depth: Int): Pair<Double, Double>? {
            val m = (x0 + x2) / 2.0
            val lm = (x0 + m) / 2.0; val rm = (m + x2) / 2.0
            val flm = f(lm) ?: return null; val frm = f(rm) ?: return null
            val leftWhole = simpson(x0, m, f0, flm, fmPrev)
            val rightWhole = simpson(m, x2, fmPrev, frm, f2)
            val refined = leftWhole + rightWhole
            val delta = refined - wholeSeg
            if (depth <= 0 || abs(delta) <= 15.0 * epsSeg) {
                return (refined + delta / 15.0) to abs(delta) / 15.0
            }
            val left = recurse(x0, m, f0, fmPrev, flm, leftWhole, epsSeg / 2.0, depth - 1) ?: return null
            val right = recurse(m, x2, fmPrev, f2, frm, rightWhole, epsSeg / 2.0, depth - 1) ?: return null
            return (left.first + right.first) to (left.second + right.second)
        }
        val result = recurse(lo, hi, fa, fb, fm, whole, eps, depthLimit)
            ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分区间内存在不可求值点或达到求值预算")
        if (!result.first.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分结果非有限")
        return Rm4ScienceResult(
            value = sign * result.first,
            status = Rm4ScienceStatus.APPROXIMATE,
            message = "自适应 Simpson 数值积分，估计误差 ${result.second}，求值 $evaluations 次",
        )
    }

    /** 一阶 ODE y' = f(t,y) 的经典 RK4 数值解。 */    /** 一阶 ODE y' = f(t,y) 的经典 RK4 数值解。 */
    fun solveOde(expression: String, t0: Double, y0: Double, t1: Double, steps: Int = 200): Rm4ScienceResult<List<Pair<Double, Double>>> {
        if (!t0.isFinite() || !t1.isFinite() || t1 <= t0 || !y0.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "ODE 初值或区间不合法")
        val n = steps.coerceIn(1, 5000)
        val h = (t1 - t0) / n
        var y = y0
        val out = mutableListOf(t0 to y0)
        fun f(t: Double, yy: Double): Double? = Rm4Expression.evaluate(expression, mapOf("t" to t, "y" to yy))
        for (i in 0 until n) {
            val t = t0 + i * h
            val k1 = f(t, y) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值")
            val k2 = f(t + h / 2, y + h * k1 / 2) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值")
            val k3 = f(t + h / 2, y + h * k2 / 2) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值")
            val k4 = f(t + h, y + h * k3) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值")
            y += h * (k1 + 2 * k2 + 2 * k3 + k4) / 6
            if (!y.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "ODE 数值发散")
            out += (t + h) to y
        }
        return Rm4ScienceResult(out, Rm4ScienceStatus.APPROXIMATE, "RK4 数值解（${n} 步）")
    }

    fun describe(values: List<Double>): Map<String, Double>? {
        val clean = values.filter { it.isFinite() }
        if (clean.isEmpty()) return null
        val sorted = clean.sorted()
        val mean = clean.average()
        val variance = if (clean.size > 1) clean.sumOf { (it - mean) * (it - mean) } / (clean.size - 1) else 0.0
        val median = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        return mapOf("count" to clean.size.toDouble(), "mean" to mean, "variance" to variance, "std" to sqrt(variance), "median" to median, "min" to sorted.first(), "max" to sorted.last())
    }

    fun normalCdf(x: Double): Double = 0.5 * (1.0 + erf(x / sqrt(2.0)))
    private fun erf(x: Double): Double {
        // Abramowitz & Stegun 7.1.26 近似，误差 < 1.5e-7（明确近似）。
        val sign = if (x < 0) -1.0 else 1.0
        val ax = abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
        return sign * y
    }

    fun linearRegression(xs: List<Double>, ys: List<Double>): Rm4ScienceResult<Map<String, Double>> {
        if (xs.size != ys.size || xs.size < 2) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "回归需要等长且至少 2 个点")
        val xm = xs.average(); val ym = ys.average()
        val sxx = xs.sumOf { (it - xm) * (it - xm) }
        if (sxx == 0.0) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "x 无变化无法回归")
        val sxy = xs.indices.sumOf { (xs[it] - xm) * (ys[it] - ym) }
        val slope = sxy / sxx; val intercept = ym - slope * xm
        val ssTot = ys.sumOf { (it - ym) * (it - ym) }
        val ssRes = xs.indices.sumOf { (ys[it] - (slope * xs[it] + intercept)).pow(2) }
        val r2 = if (ssTot == 0.0) 1.0 else 1.0 - ssRes / ssTot
        return Rm4ScienceResult(mapOf("slope" to slope, "intercept" to intercept, "r2" to r2), Rm4ScienceStatus.VERIFIED)
    }

    fun lagrangeInterpolate(points: List<Pair<Double, Double>>, x: Double): Double? {
        if (points.isEmpty() || points.any { !it.first.isFinite() || !it.second.isFinite() }) return null
        var result = 0.0
        for (i in points.indices) {
            var basis = 1.0
            for (j in points.indices) if (i != j) {
                if (abs(points[i].first - points[j].first) < 1e-12) return null
                basis *= (x - points[j].first) / (points[i].first - points[j].first)
            }
            result += points[i].second * basis
        }
        return result.takeIf { it.isFinite() }
    }

    // 单位：factor 转为 SI，dimension 为 (m, kg, s, A, K, mol)
    private data class UnitDef(val factor: Double, val dim: List<Int>)
    private val units = mapOf(
        "m" to UnitDef(1.0, listOf(1,0,0,0,0,0)), "km" to UnitDef(1000.0, listOf(1,0,0,0,0,0)), "cm" to UnitDef(0.01, listOf(1,0,0,0,0,0)), "mm" to UnitDef(0.001, listOf(1,0,0,0,0,0)),
        "s" to UnitDef(1.0, listOf(0,0,1,0,0,0)), "ms" to UnitDef(0.001, listOf(0,0,1,0,0,0)), "min" to UnitDef(60.0, listOf(0,0,1,0,0,0)), "h" to UnitDef(3600.0, listOf(0,0,1,0,0,0)),
        "kg" to UnitDef(1.0, listOf(0,1,0,0,0,0)), "g" to UnitDef(0.001, listOf(0,1,0,0,0,0)),
        "N" to UnitDef(1.0, listOf(1,1,-2,0,0,0)), "J" to UnitDef(1.0, listOf(2,1,-2,0,0,0)), "W" to UnitDef(1.0, listOf(2,1,-3,0,0,0)), "Pa" to UnitDef(1.0, listOf(-1,1,-2,0,0,0)),
        "C" to UnitDef(1.0, listOf(0,0,1,1,0,0)), "V" to UnitDef(1.0, listOf(2,1,-3,-1,0,0)), "Ω" to UnitDef(1.0, listOf(2,1,-3,-2,0,0)), "Hz" to UnitDef(1.0, listOf(0,0,-1,0,0,0)),
        "mol" to UnitDef(1.0, listOf(0,0,0,0,0,1)), "K" to UnitDef(1.0, listOf(0,0,0,0,1,0)), "L" to UnitDef(0.001, listOf(3,0,0,0,0,0)),
    )
    fun convertUnit(value: Double, from: String, to: String): Rm4ScienceResult<Double> {
        val a = units[from] ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "未知单位 $from")
        val b = units[to] ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "未知单位 $to")
        if (a.dim != b.dim) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "单位量纲不一致，不能换算")
        return Rm4ScienceResult(value * a.factor / b.factor, Rm4ScienceStatus.VERIFIED)
    }
    fun dimensionOf(unit: String): List<Int>? = units[unit]?.dim

    /** 在定义域采样中标记非有限/奇异点（不保证数学证明，仅数值提示）。 */
    fun detectSingularities(expression: String, variable: String = "x", min: Double = -10.0, max: Double = 10.0, samples: Int = 200): List<Double> {
        val out = mutableListOf<Double>()
        val n = samples.coerceIn(10, 2000)
        for (i in 0..n) {
            val x = min + (max - min) * i / n
            val v = Rm4Expression.evaluate(expression, mapOf(variable to x))
            if (v == null || !v.isFinite()) out += x
        }
        return out
    }

    /** 按依赖图刷新派生变量（最多 4 轮，无法求值的依赖保持原值，不抛异常）。 */
    fun resolveVariables(base: Map<String, Double>, dependencies: Map<String, String>): Map<String, Double> {
        val env = base.toMutableMap()
        if (dependencies.isEmpty()) return env
        repeat(4) {
            var updated = false
            dependencies.forEach { (name, expression) ->
                val value = Rm4Expression.evaluate(expression, env)
                if (value != null && value != env[name]) { env[name] = value; updated = true }
            }
            if (!updated) return env
        }
        return env
    }

    // ---- 通用绘图采样 ----
    fun sampleFunction(expression: String, xMin: Double, xMax: Double, count: Int = 180, vars: Map<String, Double> = emptyMap()): List<Pair<Double, Double>> {
        val n = count.coerceIn(8, 2000); val a = xMin.takeIf { it.isFinite() } ?: -10.0; val b = xMax.takeIf { it.isFinite() && it > a } ?: (a + 20.0)
        return (0..n).mapNotNull { i ->
            val x = a + (b - a) * i / n; Rm4Expression.evaluate(expression, vars + ("x" to x))?.takeIf { it.isFinite() }?.let { x to it }
        }
    }
    fun sampleParametric(xExpr: String, yExpr: String, tMin: Double = 0.0, tMax: Double = 2 * Math.PI, count: Int = 200): List<Pair<Double, Double>> {
        val n = count.coerceIn(8, 2000)
        return (0..n).mapNotNull { i -> val t = tMin + (tMax - tMin) * i / n
            val x = Rm4Expression.evaluate(xExpr, mapOf("t" to t)); val y = Rm4Expression.evaluate(yExpr, mapOf("t" to t))
            if (x != null && y != null && x.isFinite() && y.isFinite()) x to y else null }
    }
    fun samplePolar(expression: String, thetaMin: Double = 0.0, thetaMax: Double = 2 * Math.PI, count: Int = 200): List<Pair<Double, Double>> {
        val n = count.coerceIn(8, 2000)
        return (0..n).mapNotNull { i ->
            val t = thetaMin + (thetaMax - thetaMin) * i / n
            val r = Rm4Expression.evaluate(expression, mapOf("theta" to t, "t" to t)) ?: return@mapNotNull null
            if (!r.isFinite()) null else r * cos(t) to r * sin(t)
        }
    }
    fun sampleImplicitSegments(expression: String, xMin: Double, xMax: Double, yMin: Double, yMax: Double, grid: Int = 28): List<Pair<Pair<Double, Double>, Pair<Double, Double>>> {
        val n = grid.coerceIn(6, 80)
        val out = mutableListOf<Pair<Pair<Double, Double>, Pair<Double, Double>>>()
        val dx = (xMax - xMin) / n; val dy = (yMax - yMin) / n
        fun valAt(i: Int, j: Int): Double? = Rm4Expression.evaluate(expression, mapOf("x" to xMin + i * dx, "y" to yMin + j * dy))?.takeIf { it.isFinite() }
        for (i in 0 until n) for (j in 0 until n) {
            val v00 = valAt(i, j) ?: continue; val v10 = valAt(i + 1, j) ?: continue; val v11 = valAt(i + 1, j + 1) ?: continue; val v01 = valAt(i, j + 1) ?: continue
            val pts = mutableListOf<Pair<Double, Double>>()
            fun interp(x1: Double, y1: Double, f1: Double, x2: Double, y2: Double, f2: Double) { val denom = f1 - f2; if (abs(denom) > 1e-15) { val t = (f1 / denom).coerceIn(0.0, 1.0); pts += (x1 + (x2 - x1) * t) to (y1 + (y2 - y1) * t) } }
            val x0 = xMin + i * dx; val x1 = x0 + dx; val y0 = yMin + j * dy; val y1 = y0 + dy
            if ((v00 > 0) != (v10 > 0)) interp(x0, y0, v00, x1, y0, v10)
            if ((v10 > 0) != (v11 > 0)) interp(x1, y0, v10, x1, y1, v11)
            if ((v11 > 0) != (v01 > 0)) interp(x1, y1, v11, x0, y1, v01)
            if ((v01 > 0) != (v00 > 0)) interp(x0, y1, v01, x0, y0, v00)
            if (pts.size >= 2) out += pts[0] to pts[1]
            if (pts.size >= 4) out += pts[2] to pts[3]
        }
        return out
    }
    data class Rm4VectorSample(val x: Double, val y: Double, val u: Double, val v: Double)
    fun sampleVectorField(uExpr: String, vExpr: String, xMin: Double, xMax: Double, yMin: Double, yMax: Double, grid: Int = 9): List<Rm4VectorSample> {
        val n = grid.coerceIn(2, 24); val out = mutableListOf<Rm4VectorSample>()
        for (i in 0..n) for (j in 0..n) {
            val x = xMin + (xMax - xMin) * i / n; val y = yMin + (yMax - yMin) * j / n
            val u = Rm4Expression.evaluate(uExpr, mapOf("x" to x, "y" to y)) ?: continue
            val v = Rm4Expression.evaluate(vExpr, mapOf("x" to x, "y" to y)) ?: continue
            if (u.isFinite() && v.isFinite()) out += Rm4VectorSample(x, y, u, v)
        }
        return out
    }
    fun sampleSurface(expression: String, xMin: Double, xMax: Double, yMin: Double, yMax: Double, grid: Int = 14): List<List<Double?>> {
        val n = grid.coerceIn(2, 40); return (0..n).map { j -> (0..n).map { i ->
            val x = xMin + (xMax - xMin) * i / n; val y = yMin + (yMax - yMin) * j / n
            Rm4Expression.evaluate(expression, mapOf("x" to x, "y" to y))?.takeIf { it.isFinite() }
        } }
    }
}
