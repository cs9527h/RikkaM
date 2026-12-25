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

/**
 * 科学计算结果状态：
 * - VERIFIED：结果经代入/残差/逆运算等运行时校验；
 * - EXACT：精确符号或高精度闭式计算（未做独立外部验证）；
 * - COMPUTED：对用户表达式的确定性浮点求值（成功求值 ≠ 公式已独立验证）；
 * - APPROXIMATE：数值方法结果，附带误差估计或未达误差目标提示；
 * - UNSUPPORTED / ERROR：超出支持范围或输入/定义域错误，不编造答案。
 */
enum class Rm4ScienceStatus { VERIFIED, EXACT, COMPUTED, APPROXIMATE, UNSUPPORTED, ERROR }

data class Rm4ScienceResult<T>(
    val value: T? = null,
    val status: Rm4ScienceStatus,
    val message: String = "",
    val unit: String? = null,
    val precision: String = "",
    val errorEstimate: Double? = null,
    val converged: Boolean? = null,
    val assumptions: List<String> = emptyList(),
) {
    val ok: Boolean get() = value != null && status != Rm4ScienceStatus.ERROR && status != Rm4ScienceStatus.UNSUPPORTED
}

data class Rm4Complex(val re: Double, val im: Double = 0.0) {
    operator fun plus(other: Rm4Complex) = Rm4Complex(re + other.re, im + other.im)
    operator fun minus(other: Rm4Complex) = Rm4Complex(re - other.re, im - other.im)
    operator fun times(other: Rm4Complex) = Rm4Complex(re * other.re - im * other.im, re * other.im + im * other.re)
    operator fun div(other: Rm4Complex): Rm4Complex {
        // Scale before squaring so a large (or tiny) divisor cannot overflow (or vanish).
        val scale = maxOf(abs(other.re), abs(other.im))
        if (scale == 0.0 || !scale.isFinite()) return Rm4Complex(Double.NaN, Double.NaN)
        val c = other.re / scale
        val d = other.im / scale
        val denom = c * c + d * d
        val a = if (scale < 1.0 && abs(re) > Double.MAX_VALUE * scale) (re / denom) / scale else (re / scale) / denom
        val b = if (scale < 1.0 && abs(im) > Double.MAX_VALUE * scale) (im / denom) / scale else (im / scale) / denom
        return Rm4Complex(a * c + b * d, b * c - a * d)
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
        if (!isFinite() || !other.isFinite()) return Rm4Complex(Double.NaN, Double.NaN)
        if (re == 0.0 && im == 0.0) return when {
            other.im != 0.0 || other.re < 0.0 -> Rm4Complex(Double.NaN, Double.NaN)
            other.re == 0.0 -> Rm4Complex(1.0)
            else -> Rm4Complex(0.0)
        }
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

    private val pivotScale: Double
        get() = maxOf(1.0, rows.maxOfOrNull { row -> row.maxOfOrNull { abs(it) } ?: 0.0 } ?: 0.0)

    private fun pivotTolerance(): Double = 1e-12 * pivotScale

    fun normInf(): Double = rows.maxOfOrNull { row -> row.sumOf { abs(it) } } ?: 0.0

    fun determinant(): Double? {
        if (rowCount != colCount || rowCount == 0 || rows.any { it.size != colCount }) return null
        if (rows.any { row -> row.any { !it.isFinite() } }) return null
        val a = rows.map { it.toMutableList() }.toMutableList()
        var det = 1.0
        val tol = pivotTolerance()
        for (col in 0 until rowCount) {
            var pivot = col
            for (r in col + 1 until rowCount) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) <= tol) return 0.0
            if (pivot != col) {
                val t = a[pivot]; a[pivot] = a[col]; a[col] = t
                det = -det
            }
            val pv = a[col][col]
            det *= pv
            for (r in col + 1 until rowCount) {
                val factor = a[r][col] / pv
                for (c in col until rowCount) a[r][c] -= factor * a[col][c]
            }
        }
        return det.takeIf { it.isFinite() }
    }

    /** 列主元 Gauss-Jordan 求逆；奇异、非方阵或非有限输入返回 null。 */
    fun inverse(): Rm4Matrix? {
        if (rowCount != colCount || rowCount == 0 || rows.any { it.size != colCount }) return null
        if (rows.any { row -> row.any { !it.isFinite() } }) return null
        val n = rowCount
        val a = rows.map { it.toMutableList() }.toMutableList()
        val inv = Array(n) { r -> DoubleArray(n) { c -> if (r == c) 1.0 else 0.0 } }
        val tol = pivotTolerance()
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) <= tol) return null
            if (pivot != col) {
                val t = a[pivot]; a[pivot] = a[col]; a[col] = t
                val ti = inv[pivot]; inv[pivot] = inv[col]; inv[col] = ti
            }
            val pv = a[col][col]
            for (c in 0 until n) { a[col][c] /= pv; inv[col][c] /= pv }
            for (r in 0 until n) if (r != col) {
                val factor = a[r][col]
                if (factor != 0.0) for (c in 0 until n) {
                    a[r][c] -= factor * a[col][c]
                    inv[r][c] -= factor * inv[col][c]
                }
            }
        }
        return Rm4Matrix(inv.map { it.toList() }).takeIf { matrix -> matrix.rows.all { row -> row.all { it.isFinite() } } }
    }

    /** 列主元高斯消元求解方阵线性方程组 A*x=b；奇异、维度不匹配或非有限输入返回 null。 */
    fun solve(rhs: List<Double>): List<Double>? {
        if (rowCount != colCount || rowCount == 0 || rhs.size != rowCount || rows.any { it.size != colCount }) return null
        if (rows.any { row -> row.any { !it.isFinite() } } || rhs.any { !it.isFinite() }) return null
        val n = rowCount
        val a = rows.map { it.toMutableList() }.toMutableList()
        val b = rhs.toMutableList()
        val tol = pivotTolerance()
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) <= tol) return null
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

    fun format(variable: String = "x"): String {
        val entries = simplified().coeffs.entries.sortedByDescending { it.key }
        if (entries.isEmpty()) return "0"
        return buildString {
            entries.forEachIndexed { index, (k, v) ->
                val coefficient = formatCoefficient(abs(v))
                val term = when (k) {
                    0 -> coefficient
                    1 -> "${coefficient}*$variable"
                    else -> "${coefficient}*$variable^$k"
                }
                when {
                    index == 0 -> { if (v < 0) append("-"); append(term) }
                    v < 0 -> append(" - ").append(term)
                    else -> append(" + ").append(term)
                }
            }
        }
    }
}

object Rm4ScienceEngine {
    fun evaluateReal(expression: String, variables: Map<String, Double> = emptyMap()): Rm4ScienceResult<Double> {
        val evaluation = Rm4Expression.evaluateDetailed(expression, variables)
        if (!evaluation.ok) {
            val status = when (evaluation.error) {
                Rm4ExpressionError.UNSUPPORTED_FUNCTION -> Rm4ScienceStatus.UNSUPPORTED
                else -> Rm4ScienceStatus.ERROR
            }
            return Rm4ScienceResult(status = status, message = evaluation.message)
        }
        return Rm4ScienceResult(
            value = evaluation.value,
            status = Rm4ScienceStatus.COMPUTED,
            message = "表达式确定性浮点求值完成；成功求值不代表公式已独立验证",
            precision = "IEEE-754 double（约 15-17 位有效数字）",
        )
    }

    // A short exponent in a variable or nested powers can imply billions of zeros.
    // Bound each operand before scale alignment, integer conversion or plain formatting.
    private fun BigDecimal.bounded(): BigDecimal {
        require(scale() in -4096..4096 && precision() <= 4096)
        return this
    }

    /** BigDecimal 高精度四则及整数幂求值。 */
    fun evaluateHighPrecision(expression: String, variables: Map<String, BigDecimal> = emptyMap()): String? {
        if (expression.isBlank() || expression.length > 512) return null
        return try {
            val parser = HighPrecisionParser(expression, variables.entries.associate { it.key.lowercase() to it.value.bounded() } + mapOf(
                "pi" to BigDecimal("3.14159265358979323846264338327950288419716939937510"),
                "e" to BigDecimal("2.71828182845904523536028747135266249775724709369995"),
            ))
            val v = parser.parse(0)
            parser.skip()
            if (!parser.atEnd || parser.hasUnsupported) null else v.round(MathContext.DECIMAL128).stripTrailingZeros().bounded().toPlainString()
        } catch (_: Exception) { null }
    }

    private class HighPrecisionParser(private val s: String, private val vars: Map<String, BigDecimal>) {
        private var pos = 0
        var hasUnsupported = false
        val atEnd get() = pos >= s.length
        fun skip() { while (pos < s.length && s[pos].isWhitespace()) pos++ }

        fun parse(min: Int): BigDecimal = parseExpression(min)

        fun parseExpression(@Suppress("UNUSED_PARAMETER") min: Int): BigDecimal {
            var left = parseUnary()
            while (true) {
                skip(); if (atEnd) break
                val op = s[pos]
                val prec = when (op) { '+', '-' -> 1; '*', '/' -> 2; else -> 0 }
                if (prec == 0 || prec < min) break
                pos++
                val right = parseExpression(prec + 1)
                left = when (op) {
                    '+' -> left + right
                    '-' -> left - right
                    '*' -> left * right
                    '/' -> if (right.compareTo(BigDecimal.ZERO) == 0) throw ArithmeticException() else left.divide(right, MathContext.DECIMAL128)
                    else -> BigDecimal.ZERO
                }.bounded()
            }
            return left
        }

        private fun parseUnary(): BigDecimal {
            skip()
            if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) {
                val sign = s[pos++]
                val v = parseUnary()
                return if (sign == '-') v.negate() else v
            }
            return parsePower()
        }

        private fun parsePower(): BigDecimal {
            val base = parsePrimary()
            skip()
            if (pos < s.length && s[pos] == '^') {
                pos++
                val exponent = parseUnary()
                val rounded = exponent.setScale(0, java.math.RoundingMode.HALF_UP)
                if (rounded.toInt() in -100..100 && exponent.compareTo(BigDecimal(rounded.toInt())) == 0) {
                    val n = rounded.toInt()
                    val power = base.pow(abs(n), MathContext.DECIMAL128).bounded()
                    return if (n >= 0) power else BigDecimal.ONE.divide(power, MathContext.DECIMAL128).bounded()
                }
                hasUnsupported = true
                return BigDecimal.ZERO
            }
            return base
        }

        private fun parsePrimary(): BigDecimal {
            skip(); if (atEnd) throw IllegalArgumentException()
            if (s[pos] == '(') { pos++; val v = parseExpression(0); skip(); if (atEnd || s[pos] != ')') throw IllegalArgumentException(); pos++; return v }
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
            else Rm4ScienceResult(v, Rm4ScienceStatus.COMPUTED, "复数浮点运算结果（主值分支）", precision = "IEEE-754 double")
        } catch (_: ArithmeticException) {
            Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "复数运算超出定义域或数值范围")
        } catch (_: Exception) { Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "不支持的复数表达式或超出主值定义域") }
    }

    private class ComplexParser(private val s: String) {
        private var pos = 0
        fun skip() { while (pos < s.length && s[pos].isWhitespace()) pos++ }
        val atEnd get() = pos >= s.length

        fun parse(@Suppress("UNUSED_PARAMETER") min: Int): Rm4Complex {
            var left = parseUnary()
            while (true) {
                skip(); if (atEnd) break
                val op = s[pos]
                val prec = when (op) { '+', '-' -> 1; '*', '/' -> 2; else -> 0 }
                if (prec == 0 || prec < min) break
                pos++
                val right = parse(prec + 1)
                left = when (op) { '+' -> left + right; '-' -> left - right; '*' -> left * right; '/' -> left / right; else -> left }
                if (!left.isFinite()) throw ArithmeticException()
            }
            return left
        }

        private fun parseUnary(): Rm4Complex {
            skip()
            if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) {
                val sign = s[pos++]
                val v = parseUnary()
                return if (sign == '-') Rm4Complex(-v.re, if (v.im == 0.0) 0.0 else -v.im) else v
            }
            return parsePower()
        }

        private fun parsePower(): Rm4Complex {
            val base = parsePrimary()
            if (!base.isFinite()) throw ArithmeticException()
            skip()
            if (pos < s.length && s[pos] == '^') {
                pos++
                return base.pow(parseUnary()).also { if (!it.isFinite()) throw ArithmeticException() }
            }
            return base
        }

        private fun parsePrimary(): Rm4Complex {
            skip(); if (atEnd) error("end")
            if (s[pos] == '(') { pos++; val v = parse(0); skip(); if (atEnd || s[pos] != ')') error(")"); pos++; return v }
            if (s[pos].isDigit() || s[pos] == '.') {
                val start = pos; while (pos < s.length && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' || ((s[pos] == '+' || s[pos] == '-') && pos > start && (s[pos - 1] == 'e' || s[pos - 1] == 'E')))) pos++
                return Rm4Complex(s.substring(start, pos).toDouble())
            }
            if (s[pos].isLetter()) {
                val start = pos; while (pos < s.length && (s[pos].isLetterOrDigit() || s[pos] == '_')) pos++
                val name = s.substring(start, pos).lowercase(); skip()
                if (name == "i") return Rm4Complex(0.0, 1.0)
                if (name == "pi") return Rm4Complex(Math.PI)
                if (name == "e") return Rm4Complex(Math.E)
                if (!atEnd && s[pos] == '(') {
                    pos++; val a = parse(0); skip(); if (atEnd || s[pos] != ')') error(")"); pos++
                    return when (name) {
                        "abs" -> Rm4Complex(a.abs()); "arg" -> Rm4Complex(a.arg()); "conj" -> a.conj()
                        "exp" -> a.exp(); "sqrt" -> a.sqrt()
                        "sin" -> Rm4Complex(sin(a.re) * kotlin.math.cosh(a.im), cos(a.re) * kotlin.math.sinh(a.im))
                        "cos" -> Rm4Complex(cos(a.re) * kotlin.math.cosh(a.im), -sin(a.re) * kotlin.math.sinh(a.im))
                        else -> error("fn")
                    }
                }
                error("unknown")
            }
            error("char")
        }
    }

    fun parsePolynomial(expression: String, variable: String = "x"): Rm4Polynomial? {
        if (expression.isBlank() || expression.length > 512) return null
        return try {
            val compact = expression.replace(" ", "").lowercase()
            val p = PolyParser(compact, variable.lowercase())
            val r = p.parseExpression(0); if (p.pos != compact.length) return null; r.simplified()
        } catch (_: Exception) { null }
    }

    private class PolyParser(private val s: String, private val variable: String) {
        var pos = 0

        // Bound the expansion *before* multiplying dense coefficient maps.
        private fun Rm4Polynomial.degree() = coeffs.keys.maxOrNull() ?: 0

        fun parseExpression(min: Int): Rm4Polynomial {
            var left = parseUnary()
            while (pos < s.length) {
                val op = s[pos]
                val prec = when (op) { '+', '-' -> 1; '*' -> 2; else -> 0 }
                if (prec == 0 || prec < min) break
                pos++
                val right = parseExpression(prec + 1)
                left = when (op) {
                    '+' -> left + right
                    '-' -> left - right
                    '*' -> {
                        require(left.degree() + right.degree() <= 256)
                        left * right
                    }
                    else -> left
                }
                require(left.coeffs.values.all { it.isFinite() })
            }
            return left
        }

        private fun parseUnary(): Rm4Polynomial {
            if (pos < s.length && (s[pos] == '-' || s[pos] == '+')) {
                val sign = s[pos++]
                val v = parseUnary()
                return if (sign == '-') Rm4Polynomial(mapOf(0 to 0.0)) - v else v
            }
            return parsePower()
        }

        private fun parsePower(): Rm4Polynomial {
            val base = parsePrimary()
            if (pos < s.length && s[pos] == '^') {
                pos++
                val exponent = parseUnary()
                val rawExp = exponent.coeffs[0]?.takeIf { exponent.coeffs.size == 1 && exponent.coeffs.containsKey(0) } ?: error("pow")
                val rounded = kotlin.math.round(rawExp)
                if (abs(rawExp - rounded) > 1e-9) error("pow")
                if (rounded.toInt() !in 0..20 || base.degree() * rounded.toInt() > 256) error("pow")
                val powered = base.pow(rounded.toInt()) ?: error("pow")
                require(powered.coeffs.values.all { it.isFinite() })
                return powered
            }
            return base
        }

        private fun parsePrimary(): Rm4Polynomial {
            if (pos >= s.length) error("end")
            if (s[pos] == '(') { pos++; val v = parseExpression(0); if (pos >= s.length || s[pos] != ')') error(")"); pos++; return v }
            if (s[pos].isDigit() || s[pos] == '.') {
                val start = pos; while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                val number = s.substring(start, pos).toDouble()
                require(number.isFinite())
                return Rm4Polynomial(mapOf(0 to number))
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
            return verifyRoots(left, right, variable, listOf(-c / b))
        }
        val disc = b * b - 4 * a * c
        if (disc < -1e-12) return Rm4ScienceResult(emptyList(), Rm4ScienceStatus.VERIFIED, "判别式 < 0，无实数解（复数域解本函数不返回）")
        if (abs(disc) < 1e-12) return verifyRoots(left, right, variable, listOf(-b / (2 * a)))
        val root = sqrt(disc)
        return verifyRoots(left, right, variable, listOf((-b - root) / (2 * a), (-b + root) / (2 * a)).sorted())
    }

    /** 将解析解代回原表达式校验残差；校验通过才标记 VERIFIED，否则降级 COMPUTED 并提示。 */
    private fun verifyRoots(left: String, right: String, variable: String, roots: List<Double>): Rm4ScienceResult<List<Double>> {
        var maxResidual = 0.0
        for (root in roots) {
            val l = Rm4Expression.evaluate(left, mapOf(variable to root))
            val r = Rm4Expression.evaluate(right, mapOf(variable to root))
            if (l == null || r == null) {
                return Rm4ScienceResult(roots, Rm4ScienceStatus.COMPUTED, "解析解无法代回校验（表达式含未提供变量）")
            }
            maxResidual = maxOf(maxResidual, abs(l - r) / maxOf(1.0, abs(l), abs(r)))
        }
        return if (maxResidual <= 1e-7) {
            Rm4ScienceResult(roots, Rm4ScienceStatus.VERIFIED, "解已代回原方程校验残差 $maxResidual", errorEstimate = maxResidual)
        } else {
            Rm4ScienceResult(roots, Rm4ScienceStatus.COMPUTED, "解析解代回残差偏大（$maxResidual），可能病态或超精度范围", errorEstimate = maxResidual)
        }
    }

    fun symbolicDerivative(expression: String, variable: String = "x"): Rm4ScienceResult<String> {
        val p = parsePolynomial(expression, variable)
        if (p != null) {
            return Rm4ScienceResult(p.derivative().format(variable), Rm4ScienceStatus.EXACT, "多项式符号求导（算法精确，未做独立外部验证）")
        }
        return Rm4Symbolic.differentiate(expression, variable)
    }

    fun symbolicIntegral(expression: String, variable: String = "x"): Rm4ScienceResult<String> {
        val p = parsePolynomial(expression, variable) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "当前仅支持多项式符号不定积分")
        val integral = p.integral()
        val verified = (integral.derivative() - p).simplified().coeffs.values.all { abs(it) <= 1e-9 }
        return Rm4ScienceResult(
            value = integral.format(variable) + " + C",
            status = if (verified) Rm4ScienceStatus.VERIFIED else Rm4ScienceStatus.EXACT,
            message = if (verified) "多项式不定积分，已通过符号求导回验" else "多项式不定积分（未通过回验）",
        )
    }

    private fun evalMessage(expression: String, variables: Map<String, Double>): String {
        val evaluation = Rm4Expression.evaluateDetailed(expression, variables)
        return evaluation.message.ifBlank { "表达式无法求值" }
    }

    /** 中心差分 + Richardson 外推，返回结果与估计误差；不声称精确解析导数。 */
    fun numericalDerivative(expression: String, variable: String = "x", at: Double, base: Map<String, Double> = emptyMap()): Rm4ScienceResult<Double> {
        if (!at.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "求导点不是有限数")
        val h = maxOf(1e-5, abs(at) * 1e-5)
        fun central(step: Double): Rm4ScienceResult<Double> {
            val plusEnv = base + (variable to at + step)
            val minusEnv = base + (variable to at - step)
            val f1 = Rm4Expression.evaluate(expression, plusEnv)
                ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "求导采样不可求值：${evalMessage(expression, plusEnv)}")
            val f0 = Rm4Expression.evaluate(expression, minusEnv)
                ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "求导采样不可求值：${evalMessage(expression, minusEnv)}")
            val value = (f1 - f0) / (2.0 * step)
            return if (value.isFinite()) Rm4ScienceResult(value, Rm4ScienceStatus.APPROXIMATE)
            else Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "导数非有限（奇异点或定义域外）")
        }
        val coarse = central(h).let { if (it.ok) it.value!! else return it }
        val fine = central(h / 2.0).let { if (it.ok) it.value!! else return it }
        val estimate = abs(fine - coarse) / 15.0
        val value = fine + (fine - coarse) / 15.0
        if (!value.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "导数外推结果非有限")
        return Rm4ScienceResult(
            value = value,
            status = Rm4ScienceStatus.APPROXIMATE,
            message = "中心差分 + Richardson 外推（h=$h），估计误差 $estimate",
            precision = "IEEE-754 double 数值微分",
            errorEstimate = estimate,
            converged = estimate <= 1e-4 * maxOf(1.0, abs(value)),
            assumptions = listOf("函数在求导点附近足够光滑", "忽略有限差分截断与舍入误差"),
        )
    }

    fun numericalIntegral(expression: String, variable: String = "x", a: Double, b: Double, intervals: Int = 1000, base: Map<String, Double> = emptyMap()): Rm4ScienceResult<Double> {
        if (!a.isFinite() || !b.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分区间不是有限数")
        if (a == b) return Rm4ScienceResult(0.0, Rm4ScienceStatus.EXACT, "积分区间长度为 0，结果为 0")
        val n = intervals.coerceIn(2, 20_000).let { if (it % 2 == 0) it else it + 1 }
        val h = (b - a) / n
        fun evalAt(x: Double): Double? = Rm4Expression.evaluate(expression, base + (variable to x))?.takeIf { it.isFinite() }
        val left = evalAt(a) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分端点 a 不可求值：${evalMessage(expression, base + (variable to a))}")
        val right = evalAt(b) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分端点 b 不可求值：${evalMessage(expression, base + (variable to b))}")
        var sum = left + right
        for (i in 1 until n) {
            val x = a + i * h
            val y = evalAt(x) ?: return Rm4ScienceResult(
                status = Rm4ScienceStatus.UNSUPPORTED,
                message = "积分区间内存在不可求值点 x=$x：${evalMessage(expression, base + (variable to x))}",
            )
            sum += (if (i % 2 == 0) 2.0 else 4.0) * y
        }
        val value = sum * h / 3.0
        return if (value.isFinite()) {
            Rm4ScienceResult(
                value = value,
                status = Rm4ScienceStatus.APPROXIMATE,
                message = "复合 Simpson 数值积分（n=$n），未做自适应误差认证",
                precision = "IEEE-754 double 数值积分",
                converged = null,
                assumptions = listOf("被积函数在区间内足够光滑且无未检测到的内部奇异点"),
            )
        } else Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分结果非有限")
    }

    /** 偏导数：固定其它变量，对指定变量做中心差分；要求被偏导变量已在 base 以外单独指定。 */
    fun partialDerivative(
        expression: String,
        variable: String,
        at: Double,
        base: Map<String, Double> = emptyMap(),
    ): Rm4ScienceResult<Double> = numericalDerivative(expression, variable, at, base)

    /** 自适应 Simpson 数值积分，返回结果、估计误差及是否达到误差目标；预算耗尽或采样失败时如实反馈。 */
    fun adaptiveIntegral(
        expression: String,
        variable: String = "x",
        a: Double,
        b: Double,
        tolerance: Double = 1e-7,
        maxDepth: Int = 12,
        base: Map<String, Double> = emptyMap(),
    ): Rm4ScienceResult<Double> {
        if (!a.isFinite() || !b.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分区间不是有限数")
        if (a == b) return Rm4ScienceResult(0.0, Rm4ScienceStatus.EXACT, "积分区间长度为 0，结果为 0")
        if (!tolerance.isFinite() || tolerance <= 0.0) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "容差必须为正有限数")
        val eps = tolerance.coerceIn(1e-12, 1.0)
        val depthLimit = maxDepth.coerceIn(1, 20)
        val sign = if (b < a) -1.0 else 1.0
        val lo = minOf(a, b); val hi = maxOf(a, b)
        val maxEvaluations = 8192
        var evaluations = 0
        var budgetExceeded = false
        fun f(x: Double): Double? {
            if (evaluations >= maxEvaluations) { budgetExceeded = true; return null }
            evaluations++
            return Rm4Expression.evaluate(expression, base + (variable to x))?.takeIf { it.isFinite() }
        }
        fun simpson(x0: Double, x2: Double, f0: Double, f1: Double, f2: Double): Double = (x2 - x0) * (f0 + 4.0 * f1 + f2) / 6.0
        val fa = f(lo) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分端点不可求值")
        val fb = f(hi) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分端点不可求值")
        val mid = (lo + hi) / 2.0
        val fm = f(mid) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "积分中点不可求值")
        val whole = simpson(lo, hi, fa, fm, fb)
        data class Seg(val value: Double, val error: Double, val converged: Boolean)
        fun recurse(x0: Double, x2: Double, f0: Double, f2: Double, fmPrev: Double, wholeSeg: Double, epsSeg: Double, depth: Int): Seg? {
            val m = (x0 + x2) / 2.0
            val lm = (x0 + m) / 2.0; val rm = (m + x2) / 2.0
            val flm = f(lm) ?: return null; val frm = f(rm) ?: return null
            val leftWhole = simpson(x0, m, f0, flm, fmPrev)
            val rightWhole = simpson(m, x2, fmPrev, frm, f2)
            val refined = leftWhole + rightWhole
            val delta = refined - wholeSeg
            val error = abs(delta) / 15.0
            if (error <= epsSeg) return Seg(refined + delta / 15.0, error, true)
            if (depth <= 0) return Seg(refined + delta / 15.0, error, false)
            val left = recurse(x0, m, f0, fmPrev, flm, leftWhole, epsSeg / 2.0, depth - 1) ?: return null
            val right = recurse(m, x2, fmPrev, f2, frm, rightWhole, epsSeg / 2.0, depth - 1) ?: return null
            return Seg(left.value + right.value, left.error + right.error, left.converged && right.converged)
        }
        val result = recurse(lo, hi, fa, fb, fm, whole, eps, depthLimit)
            ?: return Rm4ScienceResult(
                status = Rm4ScienceStatus.UNSUPPORTED,
                message = if (budgetExceeded) "达到求值预算 $maxEvaluations 或区间内存在不可求值点" else "积分区间内存在不可求值/奇异点",
            )
        if (!result.value.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "积分结果非有限")
        val message = if (result.converged) {
            "自适应 Simpson 数值积分达到容差 $eps，估计误差 ${result.error}，求值 $evaluations 次"
        } else {
            "自适应 Simpson 达到最大递归深度，未达到容差 $eps；估计误差 ${result.error}（仅供参考），求值 $evaluations 次"
        }
        return Rm4ScienceResult(
            value = sign * result.value,
            status = Rm4ScienceStatus.APPROXIMATE,
            message = message,
            precision = "IEEE-754 double 数值积分",
            errorEstimate = result.error,
            converged = result.converged,
            assumptions = listOf("被积函数在积分区间内除有限可求值点外连续", "误差估计来自 Simpson 局部差值，不等同于严格认证"),
        )
    }

    private fun integrateOde(expression: String, t0: Double, y0: Double, t1: Double, n: Int): Rm4ScienceResult<List<Pair<Double, Double>>> {
        val h = (t1 - t0) / n
        var y = y0
        val out = mutableListOf(t0 to y0)
        fun f(t: Double, yy: Double): Double? = Rm4Expression.evaluate(expression, mapOf("t" to t, "y" to yy))
        for (i in 0 until n) {
            val t = t0 + i * h
            val k1 = f(t, y) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值：${evalMessage(expression, mapOf("t" to t, "y" to y))}")
            val k2 = f(t + h / 2, y + h * k1 / 2) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值（中间级）")
            val k3 = f(t + h / 2, y + h * k2 / 2) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值（中间级）")
            val k4 = f(t + h, y + h * k3) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "ODE 右端不可求值（末端级）")
            y += h * (k1 + 2 * k2 + 2 * k3 + k4) / 6
            if (!y.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "ODE 数值发散")
            out += (t + h) to y
        }
        return Rm4ScienceResult(out, Rm4ScienceStatus.APPROXIMATE)
    }

    /** 一阶 ODE y' = f(t,y) 的经典 RK4 数值解；用 n 与 2n 步结果差估计误差并明确标注近似。 */
    fun solveOde(expression: String, t0: Double, y0: Double, t1: Double, steps: Int = 200): Rm4ScienceResult<List<Pair<Double, Double>>> {
        if (!t0.isFinite() || !t1.isFinite() || t1 <= t0 || !y0.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "ODE 初值或区间不合法")
        val n = steps.coerceIn(1, 5000)
        val coarse = integrateOde(expression, t0, y0, t1, n).let { if (!it.ok) return it; it.value!! }
        val fine = integrateOde(expression, t0, y0, t1, n * 2).let { if (!it.ok) return it; it.value!! }
        val endCoarse = coarse.last().second
        val endFine = fine.last().second
        val errorEstimate = abs(endFine - endCoarse)
        val converged = errorEstimate <= 1e-3 * maxOf(1.0, abs(endFine))
        return Rm4ScienceResult(
            value = fine,
            status = Rm4ScienceStatus.APPROXIMATE,
            message = "RK4 数值解（n=${n * 2}），由 n=$n 与 n=${n * 2} 步终点差估计误差 $errorEstimate" +
                if (converged) "" else "；误差估计较大，请减小步长或谨慎使用",
            precision = "IEEE-754 double RK4",
            errorEstimate = errorEstimate,
            converged = converged,
            assumptions = listOf("一阶初值问题右端函数足够光滑", "误差估计为步长差启发式，不是严格区间认证"),
        )
    }

    fun describeResult(values: List<Double>): Rm4ScienceResult<Map<String, Double>> {
        if (values.isEmpty()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "统计样本为空")
        if (values.any { !it.isFinite() }) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "统计样本包含非有限值（NaN/Inf），请先清理数据")
        val sorted = values.sorted()
        val mean = values.average().takeIf { it.isFinite() } ?: values.sumOf { it / values.size }
        val variance = if (values.size > 1) values.sumOf { (it - mean) * (it - mean) } / (values.size - 1) else 0.0
        val populationVariance = values.sumOf { (it - mean) * (it - mean) } / values.size
        if (!mean.isFinite() || !variance.isFinite() || !populationVariance.isFinite()) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "统计结果超出数值范围")
        }
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[mid] else {
            val sum = sorted[mid - 1] + sorted[mid]
            if (sum.isFinite()) sum / 2 else sorted[mid - 1] / 2 + sorted[mid] / 2
        }
        return Rm4ScienceResult(
            value = mapOf(
                "count" to values.size.toDouble(),
                "mean" to mean,
                "variance" to variance,
                "population_variance" to populationVariance,
                "std" to sqrt(variance),
                "median" to median,
                "min" to sorted.first(),
                "max" to sorted.last(),
            ),
            status = Rm4ScienceStatus.COMPUTED,
            message = if (values.size == 1) "样本数为 1，样本方差未定义并返回 0" else "描述统计（variance 为样本方差 n-1，population_variance 为总体方差 n）",
            precision = "IEEE-754 double",
        )
    }

    fun describe(values: List<Double>): Map<String, Double>? = describeResult(values).value

    fun normalCdfResult(x: Double, mean: Double = 0.0, sigma: Double = 1.0): Rm4ScienceResult<Double> {
        if (!x.isFinite() || !mean.isFinite() || !sigma.isFinite()) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "x、mean、sigma 必须为有限数")
        }
        if (sigma <= 0.0) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "sigma 必须大于 0")
        val standardized = standardize(x, mean, sigma)
        val distribution = if (mean == 0.0 && sigma == 1.0) "标准正态分布 N(0,1)" else "正态分布 N(${mean}, ${sigma}²)"
        return Rm4ScienceResult(
            value = normalCdf(x, mean, sigma),
            status = Rm4ScienceStatus.APPROXIMATE,
            message = "$distribution CDF（z=$standardized），使用 Abramowitz-Stegun 7.1.26 近似，误差估计 < 1.5e-7",
            precision = "近似公式（绝对误差约 1.5e-7）",
            errorEstimate = 1.5e-7,
            assumptions = listOf(distribution),
        )
    }

    private fun standardize(x: Double, mean: Double, sigma: Double): Double {
        val delta = x - mean
        return if (delta.isFinite()) delta / sigma else x / sigma - mean / sigma
    }

    fun normalCdf(x: Double, mean: Double = 0.0, sigma: Double = 1.0): Double {
        if (!sigma.isFinite() || sigma <= 0.0) return Double.NaN
        return 0.5 * (1.0 + erf(standardize(x, mean, sigma) / sqrt(2.0)))
    }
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
        if (xs.any { !it.isFinite() } || ys.any { !it.isFinite() }) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "回归数据包含非有限值")
        val xm = xs.average(); val ym = ys.average()
        val sxx = xs.sumOf { (it - xm) * (it - xm) }
        if (!sxx.isFinite() || sxx <= 1e-24 * maxOf(1.0, abs(xm) * abs(xm))) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "x 无变化或方差过小，无法回归")
        val sxy = xs.indices.sumOf { (xs[it] - xm) * (ys[it] - ym) }
        val slope = sxy / sxx; val intercept = ym - slope * xm
        val ssTot = ys.sumOf { (it - ym) * (it - ym) }
        val ssRes = xs.indices.sumOf { (ys[it] - (slope * xs[it] + intercept)).pow(2) }
        val constantY = ys.all { it == ys.first() }
        if (!ssTot.isFinite() || (!constantY && ssTot == 0.0)) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "回归方差超出数值范围")
        }
        val r2 = if (constantY) 1.0 else 1.0 - ssRes / ssTot
        val rmse = sqrt(ssRes / ys.size)
        if (!listOf(slope, intercept, r2, rmse).all { it.isFinite() }) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "回归结果非有限（数据可能溢出）")
        return Rm4ScienceResult(
            value = mapOf("slope" to slope, "intercept" to intercept, "r2" to r2, "rmse" to rmse, "n" to ys.size.toDouble()),
            status = Rm4ScienceStatus.COMPUTED,
            message = if (constantY) "y 为常数，R² 约定为 1" else "普通最小二乘线性回归（浮点计算结果）",
            precision = "IEEE-754 double",
            errorEstimate = rmse,
            assumptions = listOf("模型 y = slope*x + intercept", "误差项零均值且同方差（仅用于推断时）"),
        )
    }

    fun lagrangeInterpolate(points: List<Pair<Double, Double>>, x: Double): Double? {
        if (points.isEmpty() || !x.isFinite() || points.any { !it.first.isFinite() || !it.second.isFinite() }) return null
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

    // ---- 单位与量纲：SI 七个基本量纲 (m, kg, s, A, K, mol, cd)，支持前缀、复合单位与温度偏移 ----
    private data class UnitDef(val factor: Double, val dim: List<Int>, val offset: Double = 0.0) {
        val affine: Boolean get() = offset != 0.0
        fun toSi(value: Double): Double = value * factor + offset
        fun fromSi(value: Double): Double = (value - offset) / factor
        fun times(other: UnitDef): UnitDef? {
            if (affine || other.affine) return null
            return UnitDef(factor * other.factor, dim.indices.map { dim[it] + other.dim[it] })
        }
        fun div(other: UnitDef): UnitDef? {
            if (affine || other.affine || other.factor == 0.0) return null
            return UnitDef(factor / other.factor, dim.indices.map { dim[it] - other.dim[it] })
        }
        fun pow(n: Int): UnitDef? {
            if (affine && n != 1) return null
            if (n == 0) return UnitDef(1.0, List(7) { 0 })
            if (abs(n) > 12) return null
            val f = factor.pow(n.toDouble())
            if (!f.isFinite() || f == 0.0) return null
            return UnitDef(f, dim.map { it * n }, offset = if (n == 1) offset else 0.0)
        }
    }

    private fun dims(m: Int = 0, kg: Int = 0, s: Int = 0, a: Int = 0, k: Int = 0, mol: Int = 0, cd: Int = 0): List<Int> =
        listOf(m, kg, s, a, k, mol, cd)

    private val units: Map<String, UnitDef> = mapOf(
        "m" to UnitDef(1.0, dims(m = 1)),
        "g" to UnitDef(0.001, dims(kg = 1)),
        "s" to UnitDef(1.0, dims(s = 1)),
        "A" to UnitDef(1.0, dims(a = 1)),
        "K" to UnitDef(1.0, dims(k = 1)),
        "mol" to UnitDef(1.0, dims(mol = 1)),
        "cd" to UnitDef(1.0, dims(cd = 1)),
        "Hz" to UnitDef(1.0, dims(s = -1)),
        "N" to UnitDef(1.0, dims(m = 1, kg = 1, s = -2)),
        "J" to UnitDef(1.0, dims(m = 2, kg = 1, s = -2)),
        "W" to UnitDef(1.0, dims(m = 2, kg = 1, s = -3)),
        "Wh" to UnitDef(3600.0, dims(m = 2, kg = 1, s = -2)),
        "Pa" to UnitDef(1.0, dims(m = -1, kg = 1, s = -2)),
        "C" to UnitDef(1.0, dims(s = 1, a = 1)),
        "V" to UnitDef(1.0, dims(m = 2, kg = 1, s = -3, a = -1)),
        "Ω" to UnitDef(1.0, dims(m = 2, kg = 1, s = -3, a = -2)),
        "ohm" to UnitDef(1.0, dims(m = 2, kg = 1, s = -3, a = -2)),
        "S" to UnitDef(1.0, dims(m = -2, kg = -1, s = 3, a = 2)),
        "F" to UnitDef(1.0, dims(m = -2, kg = -1, s = 4, a = 2)),
        "Wb" to UnitDef(1.0, dims(m = 2, kg = 1, s = -2, a = -1)),
        "T" to UnitDef(1.0, dims(kg = 1, s = -2, a = -1)),
        "H" to UnitDef(1.0, dims(m = 2, kg = 1, s = -2, a = -2)),
        "L" to UnitDef(0.001, dims(m = 3)),
        "l" to UnitDef(0.001, dims(m = 3)),
        "min" to UnitDef(60.0, dims(s = 1)),
        "h" to UnitDef(3600.0, dims(s = 1)),
        "degC" to UnitDef(1.0, dims(k = 1), offset = 273.15),
        "°C" to UnitDef(1.0, dims(k = 1), offset = 273.15),
        "degF" to UnitDef(5.0 / 9.0, dims(k = 1), offset = 273.15 - 32.0 * 5.0 / 9.0),
        "°F" to UnitDef(5.0 / 9.0, dims(k = 1), offset = 273.15 - 32.0 * 5.0 / 9.0),
    )

    private val unitPrefixes: List<Pair<String, Double>> = listOf(
        "da" to 1e1, "k" to 1e3, "M" to 1e6, "G" to 1e9, "T" to 1e12,
        "m" to 1e-3, "c" to 1e-2, "d" to 1e-1, "u" to 1e-6, "µ" to 1e-6, "μ" to 1e-6,
        "n" to 1e-9, "p" to 1e-12,
    )

    private fun resolveUnitAtom(atom: String): UnitDef? {
        units[atom]?.let { return it }
        for ((prefix, factor) in unitPrefixes) {
            if (atom.length > prefix.length && atom.startsWith(prefix)) {
                val rest = atom.substring(prefix.length)
                val base = units[rest] ?: continue
                if (base.affine) continue
                return UnitDef(base.factor * factor, base.dim)
            }
        }
        return null
    }

    private class UnitExprParser(private val source: String) {
        private var pos = 0
        fun skip() { while (pos < source.length && source[pos].isWhitespace()) pos++ }
        fun parse(): UnitDef? {
            val v = parseProduct() ?: return null
            skip()
            return if (pos == source.length) v else null
        }
        private fun parseProduct(): UnitDef? {
            var left = parseFactor() ?: return null
            while (true) {
                skip(); if (pos >= source.length) break
                when (source[pos]) {
                    '*', '·' -> { pos++; val right = parseFactor() ?: return null; left = left.times(right) ?: return null }
                    '/' -> { pos++; val right = parseFactor() ?: return null; left = left.div(right) ?: return null }
                    else -> break
                }
            }
            return left
        }
        private fun parseFactor(): UnitDef? {
            skip(); if (pos >= source.length) return null
            var unit: UnitDef?
            if (source[pos] == '(') {
                pos++
                unit = parseProduct() ?: return null
                skip(); if (pos >= source.length || source[pos] != ')') return null
                pos++
            } else {
                val start = pos
                while (pos < source.length && source[pos] !in charArrayOf('*', '/', '·', '^', '(', ')')) pos++
                val atom = source.substring(start, pos).trim()
                if (atom.isEmpty()) return null
                unit = resolveUnitAtom(atom) ?: return null
            }
            skip()
            if (pos < source.length && source[pos] == '^') {
                pos++
                skip()
                val expStart = pos
                if (pos < source.length && (source[pos] == '+' || source[pos] == '-')) pos++
                val digitsStart = pos
                while (pos < source.length && source[pos].isDigit()) pos++
                if (pos == digitsStart) return null
                val exponent = source.substring(expStart, pos).toIntOrNull() ?: return null
                unit = unit.pow(exponent) ?: return null
            }
            return unit
        }
    }

    private fun parseUnitDef(expression: String): UnitDef? {
        val trimmed = expression.trim()
        if (trimmed.isEmpty() || trimmed.length > 64) return null
        return try { UnitExprParser(trimmed).parse() } catch (_: Exception) { null }
    }

    private fun formatDimension(dim: List<Int>): String {
        if (dim.all { it == 0 }) return "1"
        val symbols = listOf("m", "kg", "s", "A", "K", "mol", "cd")
        return dim.mapIndexedNotNull { index, power ->
            when (power) {
                0 -> null
                1 -> symbols[index]
                else -> "${symbols[index]}^$power"
            }
        }.joinToString("*").ifEmpty { "1" }
    }

    fun convertUnit(value: Double, from: String, to: String): Rm4ScienceResult<Double> {
        if (!value.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "待换算数值不是有限数")
        val a = parseUnitDef(from) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "未知或无法解析的单位表达式：$from")
        val b = parseUnitDef(to) ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "未知或无法解析的单位表达式：$to")
        if (a.dim != b.dim) {
            return Rm4ScienceResult(
                status = Rm4ScienceStatus.ERROR,
                message = "单位量纲不一致：$from 为 ${formatDimension(a.dim)}，$to 为 ${formatDimension(b.dim)}",
            )
        }
        val converted = b.fromSi(a.toSi(value))
        if (!converted.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "单位换算结果非有限（可能溢出）")
        return Rm4ScienceResult(
            value = converted,
            status = Rm4ScienceStatus.EXACT,
            message = "按 SI 定义换算：${formatDimension(a.dim)}" + if (a.affine || b.affine) "（含温度零点偏移）" else "",
            unit = to,
            precision = "IEEE-754 double 换算，按国际单位制定义",
        )
    }

    fun dimensionOf(unit: String): List<Int>? = parseUnitDef(unit)?.dim

    /** 表达式层面的量纲检查：校验加减同量纲、乘除/幂的量纲运算、函数参数与可选目标单位。 */
    fun checkDimensions(
        expression: String,
        variableUnits: Map<String, String> = emptyMap(),
        targetUnit: String? = null,
    ): Rm4ScienceResult<List<Int>> {
        if (expression.isBlank() || expression.length > 512) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "表达式为空或过长")
        val normalizedUnits = mutableMapOf<String, UnitDef>()
        for ((name, rawUnit) in variableUnits) {
            val key = name.trim().lowercase()
            if (key.isEmpty()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "变量单位映射包含空变量名")
            val def = parseUnitDef(rawUnit)
                ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "变量 $name 的单位无法解析：$rawUnit")
            normalizedUnits[key] = def
        }
        return try {
            val parser = DimensionParser(expression, normalizedUnits)
            val dim = parser.parse()
            parser.ensureEnd()
            val target = targetUnit?.takeIf { it.isNotBlank() }?.let { raw ->
                val def = parseUnitDef(raw)
                    ?: return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "目标单位无法解析：$raw")
                def.dim
            }
            if (target != null && target != dim) {
                Rm4ScienceResult(
                    status = Rm4ScienceStatus.ERROR,
                    message = "表达式量纲 ${formatDimension(dim)} 与目标单位 ${formatDimension(target)} 不一致",
                )
            } else {
                Rm4ScienceResult(
                    value = dim,
                    status = Rm4ScienceStatus.VERIFIED,
                    message = "表达式量纲检查通过：${formatDimension(dim)}",
                    unit = targetUnit?.takeIf { it.isNotBlank() },
                    precision = "符号量纲检查（不含数值误差）",
                )
            }
        } catch (failure: DimensionFailure) {
            Rm4ScienceResult(status = failure.status, message = failure.message)
        } catch (_: Exception) {
            Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "量纲检查表达式语法错误或不支持")
        }
    }

    private class DimensionFailure(val status: Rm4ScienceStatus, override val message: String) : Exception(message)

    private data class DimVal(val dim: List<Int>, val constant: Double? = null)

    private class DimensionParser(private val source: String, private val variableUnits: Map<String, UnitDef>) {
        private var pos = 0
        private val zero = List(7) { 0 }
        fun skip() { while (pos < source.length && source[pos].isWhitespace()) pos++ }
        fun ensureEnd() {
            skip()
            if (pos != source.length) throw DimensionFailure(Rm4ScienceStatus.ERROR, "量纲表达式存在未解析字符")
        }
        fun parse(): List<Int> = parseExpression().dim

        private fun combine(a: List<Int>, b: List<Int>, sign: Int): List<Int> = a.indices.map { a[it] + sign * b[it] }

        private fun parseExpression(minPrec: Int = 0): DimVal {
            var left = parseUnary()
            while (true) {
                skip(); if (pos >= source.length) break
                val op = source[pos]
                val prec = when (op) { '+', '-' -> 1; '*', '/' -> 2; else -> 0 }
                if (prec == 0 || prec < minPrec) break
                pos++
                val right = parseExpression(prec + 1)
                left = when (op) {
                    '+' -> {
                        if (left.dim != right.dim) throw DimensionFailure(Rm4ScienceStatus.ERROR, "量纲不一致：${formatDim(left.dim)} 不能与 ${formatDim(right.dim)} 相加/相减")
                        DimVal(left.dim, if (left.constant != null && right.constant != null) left.constant + right.constant else null)
                    }
                    '-' -> {
                        if (left.dim != right.dim) throw DimensionFailure(Rm4ScienceStatus.ERROR, "量纲不一致：${formatDim(left.dim)} 不能与 ${formatDim(right.dim)} 相加/相减")
                        DimVal(left.dim, if (left.constant != null && right.constant != null) left.constant - right.constant else null)
                    }
                    '*' -> DimVal(combine(left.dim, right.dim, 1), if (left.constant != null && right.constant != null) left.constant * right.constant else null)
                    '/' -> {
                        if (right.constant == 0.0) throw DimensionFailure(Rm4ScienceStatus.ERROR, "除数不能为 0")
                        DimVal(combine(left.dim, right.dim, -1), if (left.constant != null && right.constant != null) left.constant / right.constant else null)
                    }
                    else -> left
                }
            }
            return left
        }

        private fun parseUnary(): DimVal {
            skip()
            if (pos < source.length && (source[pos] == '-' || source[pos] == '+')) {
                val sign = source[pos++]
                val v = parseUnary()
                return DimVal(v.dim, if (v.constant != null) (if (sign == '-') -v.constant else v.constant) else null)
            }
            return parsePower()
        }

        private fun parsePower(): DimVal {
            val base = parsePrimary()
            skip()
            if (pos < source.length && source[pos] == '^') {
                pos++
                val exp = parseUnary()
                if (exp.dim.any { it != 0 }) throw DimensionFailure(Rm4ScienceStatus.ERROR, "指数必须是无量纲量")
                val n = exp.constant ?: throw DimensionFailure(Rm4ScienceStatus.UNSUPPORTED, "量纲检查仅支持常量指数")
                val rounded = kotlin.math.round(n)
                val isInteger = abs(n - rounded) <= 1e-9
                if (!isInteger) {
                    if (base.dim.any { it != 0 }) throw DimensionFailure(Rm4ScienceStatus.ERROR, "非整数幂只能用于无量纲量")
                    return DimVal(zero, if (base.constant != null) Math.pow(base.constant, n) else null)
                }
                val k = rounded.toInt()
                if (abs(k) > 12) throw DimensionFailure(Rm4ScienceStatus.UNSUPPORTED, "幂次超过量纲检查上限")
                return DimVal(base.dim.map { it * k }, if (base.constant != null) Math.pow(base.constant, n) else null)
            }
            return base
        }

        private fun parsePrimary(): DimVal {
            skip(); if (pos >= source.length) throw DimensionFailure(Rm4ScienceStatus.ERROR, "量纲表达式意外结束")
            val ch = source[pos]
            if (ch == '(') {
                pos++
                val v = parseExpression()
                skip(); if (pos >= source.length || source[pos] != ')') throw DimensionFailure(Rm4ScienceStatus.ERROR, "缺少右括号")
                pos++
                return v
            }
            if (ch.isDigit() || ch == '.') {
                val start = pos
                while (pos < source.length && (source[pos].isDigit() || source[pos] == '.' || source[pos] == 'e' || source[pos] == 'E' || ((source[pos] == '+' || source[pos] == '-') && pos > start && (source[pos - 1] == 'e' || source[pos - 1] == 'E')))) pos++
                val n = source.substring(start, pos).toDoubleOrNull() ?: throw DimensionFailure(Rm4ScienceStatus.ERROR, "数字格式错误")
                return DimVal(zero, n)
            }
            if (ch.isLetter() || ch == '_') {
                val start = pos
                while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] == '_')) pos++
                val original = source.substring(start, pos)
                val name = original.lowercase()
                skip()
                if (pos < source.length && source[pos] == '(') {
                    pos++
                    val args = mutableListOf<DimVal>()
                    skip()
                    if (pos < source.length && source[pos] == ')') pos++
                    else {
                        while (true) {
                            args += parseExpression()
                            skip(); if (pos >= source.length) throw DimensionFailure(Rm4ScienceStatus.ERROR, "缺少右括号")
                            if (source[pos] == ',') { pos++; continue }
                            if (source[pos] == ')') { pos++; break }
                            throw DimensionFailure(Rm4ScienceStatus.ERROR, "函数参数分隔错误")
                        }
                    }
                    return callFunction(name, original, args)
                }
                if (name == "pi") return DimVal(zero, Math.PI)
                if (name == "e") return DimVal(zero, Math.E)
                val unit = variableUnits[name]
                    ?: throw DimensionFailure(Rm4ScienceStatus.ERROR, "未定义变量单位：$original")
                return DimVal(unit.dim)
            }
            throw DimensionFailure(Rm4ScienceStatus.ERROR, "无法解析字符：$ch")
        }

        private fun callFunction(name: String, original: String, args: List<DimVal>): DimVal {
            fun single(): DimVal = args.singleOrNull() ?: throw DimensionFailure(Rm4ScienceStatus.ERROR, "$original 需要 1 个参数")
            return when (name) {
                "sin", "cos", "tan", "asin", "acos", "atan", "ln", "log", "log10", "exp" -> {
                    val a = single()
                    if (a.dim.any { it != 0 }) throw DimensionFailure(Rm4ScienceStatus.ERROR, "$original 的参数必须无量纲")
                    DimVal(zero, if (a.constant != null) when (name) {
                        "sin" -> Math.sin(a.constant); "cos" -> Math.cos(a.constant); "tan" -> Math.tan(a.constant)
                        "asin" -> Math.asin(a.constant); "acos" -> Math.acos(a.constant); "atan" -> Math.atan(a.constant)
                        "ln", "log" -> Math.log(a.constant); "log10" -> Math.log10(a.constant); else -> Math.exp(a.constant)
                    } else null)
                }
                "abs", "floor", "ceil" -> single()
                "sqrt" -> {
                    val a = single()
                    if (a.dim.any { it % 2 != 0 }) throw DimensionFailure(Rm4ScienceStatus.ERROR, "sqrt 的参数各量纲指数必须为偶数")
                    DimVal(a.dim.map { it / 2 }, if (a.constant != null) sqrt(a.constant) else null)
                }
                "pow" -> {
                    if (args.size != 2) throw DimensionFailure(Rm4ScienceStatus.ERROR, "pow 需要 2 个参数")
                    val base = args[0]; val exp = args[1]
                    if (exp.dim.any { it != 0 }) throw DimensionFailure(Rm4ScienceStatus.ERROR, "pow 指数必须无量纲")
                    val n = exp.constant ?: throw DimensionFailure(Rm4ScienceStatus.UNSUPPORTED, "pow 量纲检查需要常量指数")
                    val rounded = kotlin.math.round(n)
                    if (abs(n - rounded) > 1e-9) {
                        if (base.dim.any { it != 0 }) throw DimensionFailure(Rm4ScienceStatus.ERROR, "pow 非整数幂只能用于无量纲量")
                        DimVal(zero, if (base.constant != null) Math.pow(base.constant, n) else null)
                    } else {
                        val k = rounded.toInt()
                        if (abs(k) > 12) throw DimensionFailure(Rm4ScienceStatus.UNSUPPORTED, "pow 幂次超过量纲检查上限")
                        DimVal(base.dim.map { it * k }, if (base.constant != null) Math.pow(base.constant, n) else null)
                    }
                }
                "min", "max" -> {
                    if (args.size != 2) throw DimensionFailure(Rm4ScienceStatus.ERROR, "$original 需要 2 个参数")
                    if (args[0].dim != args[1].dim) throw DimensionFailure(Rm4ScienceStatus.ERROR, "$original 参数必须同量纲")
                    val leftConst = args[0].constant
                    val rightConst = args[1].constant
                    val folded = if (leftConst != null && rightConst != null) {
                        if (name == "min") minOf(leftConst, rightConst) else maxOf(leftConst, rightConst)
                    } else null
                    DimVal(args[0].dim, folded)
                }
                else -> throw DimensionFailure(Rm4ScienceStatus.UNSUPPORTED, "量纲检查不支持函数：$original")
            }
        }

        private fun formatDim(dim: List<Int>): String = dim.mapIndexedNotNull { i, p -> if (p == 0) null else listOf("m", "kg", "s", "A", "K", "mol", "cd")[i] + if (p == 1) "" else "^$p" }.joinToString("*").ifEmpty { "1" }
    }

    /** 依赖变量解析（带类型反馈）：拓扑排序、循环依赖、未定义变量、非法表达式与非有限结果均明确报错。 */
    fun resolveVariablesDetailed(base: Map<String, Double>, dependencies: Map<String, String>): Rm4ScienceResult<Map<String, Double>> {
        val baseNorm = mutableMapOf<String, Double>()
        for ((key, value) in base) {
            val name = key.trim().lowercase()
            if (name.isEmpty()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "基础变量名不能为空")
            if (!value.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "基础变量 $key 不是有限数")
            if (baseNorm.put(name, value) != null) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "变量名大小写冲突：$key")
        }
        val depsNorm = linkedMapOf<String, String>()
        for ((key, expr) in dependencies) {
            val name = key.trim().lowercase()
            if (name.isEmpty()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "依赖变量名不能为空")
            if (expr.isBlank() || expr.length > 512) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "依赖变量 $key 的表达式为空或过长")
            if (depsNorm.put(name, expr) != null) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "依赖变量名大小写冲突：$key")
        }
        if (depsNorm.isEmpty()) return Rm4ScienceResult(baseNorm, Rm4ScienceStatus.COMPUTED, "无派生依赖")
        val refs = depsNorm.mapValues { (_, expr) -> Rm4Expression.referencedVariables(expr) }
        for ((name, names) in refs) {
            val missing = names.filter { it !in baseNorm && it !in depsNorm }
            if (missing.isNotEmpty()) {
                return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "依赖变量 $name 引用了未定义变量：${missing.joinToString()}")
            }
        }
        val state = mutableMapOf<String, Int>()
        val order = mutableListOf<String>()
        fun visit(name: String, stack: MutableList<String>): Rm4ScienceResult<Unit>? {
            when (state[name] ?: 0) {
                1 -> return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "检测到循环依赖：${(stack + name).joinToString(" → ")}")
                2 -> return null
            }
            state[name] = 1
            stack += name
            for (ref in refs[name].orEmpty()) {
                if (ref in depsNorm) visit(ref, stack)?.let { return it }
            }
            stack.removeAt(stack.lastIndex)
            state[name] = 2
            order += name
            return null
        }
        for (name in depsNorm.keys) {
            val dependencyError = visit(name, mutableListOf())
            if (dependencyError != null) {
                return Rm4ScienceResult(status = dependencyError.status, message = dependencyError.message)
            }
        }
        val env = baseNorm.toMutableMap()
        for (name in order) {
            val evaluation = Rm4Expression.evaluateDetailed(depsNorm.getValue(name), env)
            if (!evaluation.ok) {
                return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "依赖变量 $name 计算失败：${evaluation.message}")
            }
            val value = evaluation.value!!
            if (!value.isFinite()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "依赖变量 $name 结果非有限")
            env[name] = value
        }
        return Rm4ScienceResult(env, Rm4ScienceStatus.COMPUTED, "已按拓扑顺序计算 ${order.size} 个依赖变量")
    }

    /** 兼容旧调用：失败时保留原基础变量，不抛异常；需要错误反馈时使用 [resolveVariablesDetailed]。 */
    fun resolveVariables(base: Map<String, Double>, dependencies: Map<String, String>): Map<String, Double> =
        resolveVariablesDetailed(base, dependencies).value ?: base

    /** 在定义域采样中标记非有限/奇异点（不保证数学证明，仅数值提示）。 */
    fun detectSingularities(expression: String, variable: String = "x", min: Double = -10.0, max: Double = 10.0, samples: Int = 200): List<Double> {
        val out = mutableListOf<Double>()
        val n = samples.coerceIn(10, 2000)
        val a = min.takeIf { it.isFinite() } ?: -10.0
        val b = max.takeIf { it.isFinite() && it > a } ?: (a + 20.0)
        val key = variable.trim().lowercase().ifEmpty { "x" }
        for (i in 0..n) {
            val x = a + (b - a) * i / n
            val evaluation = Rm4Expression.evaluateDetailed(expression, mapOf(key to x))
            if (!evaluation.ok || evaluation.value?.isFinite() != true) out += x
        }
        return out
    }

    // ---- 通用绘图采样（统一参数环境、合法范围与不连续分段） ----
    private fun safeRange(min: Double, max: Double, fallbackMin: Double = -10.0, fallbackSpan: Double = 20.0): Pair<Double, Double> {
        val lo = min.takeIf { it.isFinite() } ?: fallbackMin
        val hi = max.takeIf { it.isFinite() && it > lo } ?: (lo + fallbackSpan)
        return lo to hi
    }

    fun sampleFunction(expression: String, xMin: Double, xMax: Double, count: Int = 180, vars: Map<String, Double> = emptyMap()): List<Pair<Double, Double>> {
        val n = count.coerceIn(8, 2000); val (a, b) = safeRange(xMin, xMax)
        return (0..n).mapNotNull { i ->
            val x = a + (b - a) * i / n; Rm4Expression.evaluate(expression, vars + ("x" to x))?.takeIf { it.isFinite() }?.let { x to it }
        }
    }

    /** 按不连续点/非有限点/渐近线跳变切段，避免 tan、1/x 等函数被错误连线。 */
    fun sampleFunctionSegments(expression: String, xMin: Double, xMax: Double, count: Int = 180, vars: Map<String, Double> = emptyMap()): List<List<Pair<Double, Double>>> {
        val n = count.coerceIn(8, 2000); val (a, b) = safeRange(xMin, xMax)
        val raw = (0..n).map { i ->
            val x = a + (b - a) * i / n
            x to (Rm4Expression.evaluate(expression, vars + ("x" to x))?.takeIf { it.isFinite() })
        }
        val finiteValues = raw.mapNotNull { it.second }
        val diffs = finiteValues.zipWithNext { p, q -> abs(q - p) }.filter { it > 1e-12 }.sorted()
        val median = if (diffs.isEmpty()) 0.0 else diffs[diffs.size / 2]
        val segments = mutableListOf<List<Pair<Double, Double>>>()
        var current = mutableListOf<Pair<Double, Double>>()
        var prevY: Double? = null
        for ((x, y) in raw) {
            if (y == null) {
                if (current.size >= 2) segments += current
                current = mutableListOf(); prevY = null; continue
            }
            val jump = prevY != null && abs(y - prevY!!) > maxOf(median * 50.0, maxOf(abs(prevY!!), abs(y)) * 0.5, 1e-12)
            if (jump) {
                if (current.size >= 2) segments += current
                current = mutableListOf()
            }
            current += x to y
            prevY = y
        }
        if (current.size >= 2) segments += current
        return segments
    }

    fun sampleParametric(xExpr: String, yExpr: String, tMin: Double = 0.0, tMax: Double = 2 * Math.PI, count: Int = 200, vars: Map<String, Double> = emptyMap()): List<Pair<Double, Double>> {
        val n = count.coerceIn(8, 2000)
        val (a, b) = safeRange(tMin, tMax, 0.0, 2 * Math.PI)
        return (0..n).mapNotNull { i ->
            val t = a + (b - a) * i / n
            val env = vars + ("t" to t)
            val x = Rm4Expression.evaluate(xExpr, env); val y = Rm4Expression.evaluate(yExpr, env)
            if (x != null && y != null && x.isFinite() && y.isFinite()) x to y else null
        }
    }

    fun samplePolar(expression: String, thetaMin: Double = 0.0, thetaMax: Double = 2 * Math.PI, count: Int = 200, vars: Map<String, Double> = emptyMap()): List<Pair<Double, Double>> {
        val n = count.coerceIn(8, 2000)
        val (a, b) = safeRange(thetaMin, thetaMax, 0.0, 2 * Math.PI)
        return (0..n).mapNotNull { i ->
            val t = a + (b - a) * i / n
            val r = Rm4Expression.evaluate(expression, vars + ("theta" to t) + ("t" to t)) ?: return@mapNotNull null
            if (!r.isFinite()) null else r * cos(t) to r * sin(t)
        }
    }

    fun sampleImplicitSegments(
        expression: String,
        xMin: Double,
        xMax: Double,
        yMin: Double,
        yMax: Double,
        grid: Int = 28,
        vars: Map<String, Double> = emptyMap(),
        level: Double = 0.0,
    ): List<Pair<Pair<Double, Double>, Pair<Double, Double>>> {
        val n = grid.coerceIn(6, 80)
        val (xa, xb) = safeRange(xMin, xMax, -10.0, 20.0)
        val (ya, yb) = safeRange(yMin, yMax, -10.0, 20.0)
        if (!level.isFinite()) return emptyList()
        val out = mutableListOf<Pair<Pair<Double, Double>, Pair<Double, Double>>>()
        val dx = (xb - xa) / n; val dy = (yb - ya) / n
        fun valAt(i: Int, j: Int): Double? = Rm4Expression.evaluate(expression, vars + mapOf("x" to xa + i * dx, "y" to ya + j * dy))?.takeIf { it.isFinite() }?.minus(level)
        for (i in 0 until n) for (j in 0 until n) {
            val v00 = valAt(i, j) ?: continue; val v10 = valAt(i + 1, j) ?: continue; val v11 = valAt(i + 1, j + 1) ?: continue; val v01 = valAt(i, j + 1) ?: continue
            val pts = mutableListOf<Pair<Double, Double>>()
            fun interp(x1: Double, y1: Double, f1: Double, x2: Double, y2: Double, f2: Double) {
                val denom = f1 - f2
                if (abs(denom) > 1e-15) {
                    val t = (f1 / denom).coerceIn(0.0, 1.0)
                    pts += (x1 + (x2 - x1) * t) to (y1 + (y2 - y1) * t)
                }
            }
            val x0 = xa + i * dx; val x1 = x0 + dx; val y0 = ya + j * dy; val y1 = y0 + dy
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

    fun sampleVectorField(
        uExpr: String,
        vExpr: String,
        xMin: Double,
        xMax: Double,
        yMin: Double,
        yMax: Double,
        grid: Int = 9,
        vars: Map<String, Double> = emptyMap(),
    ): List<Rm4VectorSample> {
        val n = grid.coerceIn(2, 24)
        val (xa, xb) = safeRange(xMin, xMax, -10.0, 20.0)
        val (ya, yb) = safeRange(yMin, yMax, -10.0, 20.0)
        val out = mutableListOf<Rm4VectorSample>()
        for (i in 0..n) for (j in 0..n) {
            val x = xa + (xb - xa) * i / n; val y = ya + (yb - ya) * j / n
            val env = vars + mapOf("x" to x, "y" to y)
            val u = Rm4Expression.evaluate(uExpr, env) ?: continue
            val v = Rm4Expression.evaluate(vExpr, env) ?: continue
            if (u.isFinite() && v.isFinite()) out += Rm4VectorSample(x, y, u, v)
        }
        return out
    }

    fun sampleSurface(
        expression: String,
        xMin: Double,
        xMax: Double,
        yMin: Double,
        yMax: Double,
        grid: Int = 14,
        vars: Map<String, Double> = emptyMap(),
    ): List<List<Double?>> {
        val n = grid.coerceIn(2, 40)
        val (xa, xb) = safeRange(xMin, xMax, -10.0, 20.0)
        val (ya, yb) = safeRange(yMin, yMax, -10.0, 20.0)
        return (0..n).map { j -> (0..n).map { i ->
            val x = xa + (xb - xa) * i / n; val y = ya + (yb - ya) * j / n
            Rm4Expression.evaluate(expression, vars + mapOf("x" to x, "y" to y))?.takeIf { it.isFinite() }
        } }
    }
}
