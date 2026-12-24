package me.rerere.rikkahub.data.ai.rm4

import kotlin.math.abs

/**
 * 内置初等符号微分器（不依赖外部 CAS）。
 * 支持四则运算、整数/实数幂、sin/cos/tan/asin/acos/atan/exp/ln/log/log10/sqrt/pow 的复合求导；
 * 未支持的结构明确返回 UNSUPPORTED，不做伪装。结果可数值回验时会自动回验并标记 VERIFIED。
 */
object Rm4Symbolic {
    private sealed interface Expr {
        data class Num(val value: Double) : Expr
        data class Var(val name: String) : Expr
        data class Add(val left: Expr, val right: Expr) : Expr
        data class Sub(val left: Expr, val right: Expr) : Expr
        data class Mul(val left: Expr, val right: Expr) : Expr
        data class Div(val left: Expr, val right: Expr) : Expr
        data class Pow(val base: Expr, val exp: Expr) : Expr
        data class Neg(val value: Expr) : Expr
        data class Func(val name: String, val arg: Expr) : Expr
    }

    private class SymbolicUnsupported(message: String) : Exception(message)
    private class SymbolicSyntax(message: String) : Exception(message)

    private class Parser(private val source: String) {
        private var pos = 0

        fun parse(): Expr {
            val expr = parseExpr(0)
            skipSpaces()
            if (pos != source.length) throw SymbolicSyntax("表达式存在未解析字符")
            return simplify(expr)
        }

        private fun skipSpaces() {
            while (pos < source.length && source[pos].isWhitespace()) pos++
        }

        private fun parseExpr(minPrec: Int): Expr {
            var left = parseUnary()
            while (true) {
                skipSpaces()
                if (pos >= source.length) break
                val op = source[pos]
                val prec = when (op) {
                    '+', '-' -> 1
                    '*', '/' -> 2
                    else -> 0
                }
                if (prec == 0 || prec < minPrec) break
                pos++
                val right = parseExpr(prec + 1)
                left = when (op) {
                    '+' -> Expr.Add(left, right)
                    '-' -> Expr.Sub(left, right)
                    '*' -> Expr.Mul(left, right)
                    else -> Expr.Div(left, right)
                }
            }
            return left
        }

        private fun parseUnary(): Expr {
            skipSpaces()
            if (pos < source.length && (source[pos] == '-' || source[pos] == '+')) {
                val sign = source[pos++]
                val value = parseUnary()
                return if (sign == '-') Expr.Neg(value) else value
            }
            return parsePower()
        }

        private fun parsePower(): Expr {
            val base = parsePrimary()
            skipSpaces()
            if (pos < source.length && source[pos] == '^') {
                pos++
                return Expr.Pow(base, parseUnary())
            }
            return base
        }

        private fun parsePrimary(): Expr {
            skipSpaces()
            if (pos >= source.length) throw SymbolicSyntax("表达式意外结束")
            val ch = source[pos]
            if (ch == '(') {
                pos++
                val value = parseExpr(0)
                skipSpaces()
                if (pos >= source.length || source[pos] != ')') throw SymbolicSyntax("缺少右括号")
                pos++
                return value
            }
            if (ch.isDigit() || ch == '.') {
                val start = pos
                while (pos < source.length && (source[pos].isDigit() || source[pos] == '.')) pos++
                if (pos < source.length && (source[pos] == 'e' || source[pos] == 'E')) {
                    val save = pos
                    pos++
                    if (pos < source.length && (source[pos] == '+' || source[pos] == '-')) pos++
                    val expStart = pos
                    while (pos < source.length && source[pos].isDigit()) pos++
                    if (pos == expStart) pos = save
                }
                val raw = source.substring(start, pos)
                val parsed = raw.toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw SymbolicSyntax("数字格式错误：$raw")
                return Expr.Num(parsed)
            }
            if (ch.isLetter() || ch == '_') {
                val start = pos
                while (pos < source.length && (source[pos].isLetterOrDigit() || source[pos] == '_')) pos++
                val original = source.substring(start, pos)
                val name = original.lowercase()
                skipSpaces()
                if (pos < source.length && source[pos] == '(') {
                    pos++
                    val args = mutableListOf<Expr>()
                    skipSpaces()
                    if (pos < source.length && source[pos] == ')') {
                        pos++
                    } else {
                        while (true) {
                            args += parseExpr(0)
                            skipSpaces()
                            if (pos >= source.length) throw SymbolicSyntax("缺少右括号")
                            if (source[pos] == ',') { pos++; continue }
                            if (source[pos] == ')') { pos++; break }
                            throw SymbolicSyntax("函数参数分隔错误")
                        }
                    }
                    if (name == "pow" && args.size == 2) return Expr.Pow(args[0], args[1])
                    if (args.size != 1) throw SymbolicUnsupported("仅支持单参数初等函数或 pow(x,y)，不支持 $original(${args.size} 个参数)")
                    if (name !in SUPPORTED_FUNCTIONS) throw SymbolicUnsupported("暂不支持符号求导的函数：$original")
                    return Expr.Func(name, args.single())
                }
                if (name == "pi") return Expr.Num(Math.PI)
                if (name == "e") return Expr.Num(Math.E)
                return Expr.Var(name)
            }
            throw SymbolicSyntax("无法解析字符：$ch")
        }
    }

    private val SUPPORTED_FUNCTIONS = setOf("sin", "cos", "tan", "asin", "acos", "atan", "exp", "ln", "log", "log10", "sqrt")

    private fun isZero(expr: Expr): Boolean = expr is Expr.Num && expr.value == 0.0
    private fun isOne(expr: Expr): Boolean = expr is Expr.Num && expr.value == 1.0

    private fun simplify(expr: Expr): Expr = when (expr) {
        is Expr.Num, is Expr.Var -> expr
        is Expr.Neg -> when (val v = simplify(expr.value)) {
            is Expr.Num -> Expr.Num(-v.value)
            is Expr.Neg -> v.value
            else -> Expr.Neg(v)
        }
        is Expr.Add -> {
            val a = simplify(expr.left); val b = simplify(expr.right)
            when {
                a is Expr.Num && b is Expr.Num -> Expr.Num(a.value + b.value)
                isZero(a) -> b
                isZero(b) -> a
                else -> Expr.Add(a, b)
            }
        }
        is Expr.Sub -> {
            val a = simplify(expr.left); val b = simplify(expr.right)
            when {
                a is Expr.Num && b is Expr.Num -> Expr.Num(a.value - b.value)
                isZero(b) -> a
                isZero(a) -> simplify(Expr.Neg(b))
                a == b -> Expr.Num(0.0)
                else -> Expr.Sub(a, b)
            }
        }
        is Expr.Mul -> {
            val a = simplify(expr.left); val b = simplify(expr.right)
            when {
                a is Expr.Num && b is Expr.Num -> Expr.Num(a.value * b.value)
                isZero(a) || isZero(b) -> Expr.Num(0.0)
                isOne(a) -> b
                isOne(b) -> a
                a is Expr.Num && a.value == -1.0 -> simplify(Expr.Neg(b))
                b is Expr.Num && b.value == -1.0 -> simplify(Expr.Neg(a))
                else -> Expr.Mul(a, b)
            }
        }
        is Expr.Div -> {
            val a = simplify(expr.left); val b = simplify(expr.right)
            when {
                b is Expr.Num && b.value == 0.0 -> throw SymbolicUnsupported("除数为 0，无法符号化简")
                a is Expr.Num && b is Expr.Num -> Expr.Num(a.value / b.value)
                isZero(a) -> Expr.Num(0.0)
                isOne(b) -> a
                a == b -> Expr.Num(1.0)
                else -> Expr.Div(a, b)
            }
        }
        is Expr.Pow -> {
            val base = simplify(expr.base); val exp = simplify(expr.exp)
            when {
                exp is Expr.Num && exp.value == 0.0 -> Expr.Num(1.0)
                exp is Expr.Num && exp.value == 1.0 -> base
                base is Expr.Num && exp is Expr.Num -> {
                    val value = Math.pow(base.value, exp.value)
                    if (value.isFinite()) Expr.Num(value) else Expr.Pow(base, exp)
                }
                else -> Expr.Pow(base, exp)
            }
        }
        is Expr.Func -> Expr.Func(expr.name, simplify(expr.arg))
    }

    private fun derivative(expr: Expr, variable: String): Expr = when (expr) {
        is Expr.Num -> Expr.Num(0.0)
        is Expr.Var -> Expr.Num(if (expr.name == variable) 1.0 else 0.0)
        is Expr.Neg -> Expr.Neg(derivative(expr.value, variable))
        is Expr.Add -> Expr.Add(derivative(expr.left, variable), derivative(expr.right, variable))
        is Expr.Sub -> Expr.Sub(derivative(expr.left, variable), derivative(expr.right, variable))
        is Expr.Mul -> Expr.Add(
            Expr.Mul(derivative(expr.left, variable), expr.right),
            Expr.Mul(expr.left, derivative(expr.right, variable)),
        )
        is Expr.Div -> Expr.Div(
            Expr.Sub(
                Expr.Mul(derivative(expr.left, variable), expr.right),
                Expr.Mul(expr.left, derivative(expr.right, variable)),
            ),
            Expr.Pow(expr.right, Expr.Num(2.0)),
        )
        is Expr.Pow -> {
            val base = expr.base
            val exponent = expr.exp
            when {
                exponent is Expr.Num -> {
                    val n = exponent.value
                    if (n == 0.0) Expr.Num(0.0)
                    else Expr.Mul(
                        Expr.Mul(Expr.Num(n), Expr.Pow(base, Expr.Num(n - 1.0))),
                        derivative(base, variable),
                    )
                }
                base is Expr.Num -> {
                    // a^(u(x)) -> a^u * ln(a) * u'
                    Expr.Mul(
                        Expr.Mul(Expr.Pow(base, exponent), Expr.Num(Math.log(base.value))),
                        derivative(exponent, variable),
                    )
                }
                else -> {
                    // u^v -> u^v * (v' ln(u) + v u'/u)
                    Expr.Mul(
                        Expr.Pow(base, exponent),
                        Expr.Add(
                            Expr.Mul(derivative(exponent, variable), Expr.Func("ln", base)),
                            Expr.Mul(exponent, Expr.Div(derivative(base, variable), base)),
                        ),
                    )
                }
            }
        }
        is Expr.Func -> {
            val u = expr.arg
            val du = derivative(u, variable)
            val outer: Expr = when (expr.name) {
                "sin" -> Expr.Func("cos", u)
                "cos" -> Expr.Neg(Expr.Func("sin", u))
                "tan" -> Expr.Div(Expr.Num(1.0), Expr.Pow(Expr.Func("cos", u), Expr.Num(2.0)))
                "asin" -> Expr.Div(Expr.Num(1.0), Expr.Func("sqrt", Expr.Sub(Expr.Num(1.0), Expr.Pow(u, Expr.Num(2.0)))))
                "acos" -> Expr.Neg(Expr.Div(Expr.Num(1.0), Expr.Func("sqrt", Expr.Sub(Expr.Num(1.0), Expr.Pow(u, Expr.Num(2.0))))))
                "atan" -> Expr.Div(Expr.Num(1.0), Expr.Add(Expr.Num(1.0), Expr.Pow(u, Expr.Num(2.0))))
                "exp" -> Expr.Func("exp", u)
                "ln", "log" -> Expr.Div(Expr.Num(1.0), u)
                "log10" -> Expr.Div(Expr.Num(1.0), Expr.Mul(u, Expr.Num(Math.log(10.0))))
                "sqrt" -> Expr.Div(Expr.Num(1.0), Expr.Mul(Expr.Num(2.0), Expr.Func("sqrt", u)))
                else -> throw SymbolicUnsupported("不支持的函数：${expr.name}")
            }
            Expr.Mul(outer, du)
        }
    }

    private fun precedence(expr: Expr): Int = when (expr) {
        is Expr.Add, is Expr.Sub -> 1
        is Expr.Mul, is Expr.Div -> 2
        is Expr.Neg -> 3
        is Expr.Pow -> 4
        is Expr.Num, is Expr.Var, is Expr.Func -> 5
    }

    private fun formatNumber(value: Double): String {
        if (value == 0.0) return "0"
        val rounded = Math.rint(value)
        if (abs(value - rounded) < 1e-12 && abs(rounded) < 1e12) return rounded.toLong().toString()
        val s = "%.8g".format(java.util.Locale.US, value)
        return s.replace("E", "e").replace("e+", "e")
    }

    private fun render(expr: Expr, parentPrec: Int = 0, isRightOfSubOrDiv: Boolean = false): String {
        val own = precedence(expr)
        val inner = when (expr) {
            is Expr.Num -> formatNumber(expr.value)
            is Expr.Var -> expr.name
            is Expr.Neg -> "-" + render(expr.value, 3)
            is Expr.Add -> render(expr.left, 1) + " + " + render(expr.right, 1)
            is Expr.Sub -> render(expr.left, 1) + " - " + render(expr.right, 1, isRightOfSubOrDiv = true)
            is Expr.Mul -> render(expr.left, 2) + "*" + render(expr.right, 2, isRightOfSubOrDiv = true)
            is Expr.Div -> render(expr.left, 2) + "/" + render(expr.right, 2, isRightOfSubOrDiv = true)
            is Expr.Pow -> render(expr.base, 5) + "^" + render(expr.exp, 5)
            is Expr.Func -> expr.name + "(" + render(expr.arg, 0) + ")"
        }
        val needParens = own < parentPrec || (isRightOfSubOrDiv && own <= parentPrec && parentPrec >= 2)
        return if (needParens) "($inner)" else inner
    }

    private fun evaluate(expression: String, variable: String, x: Double): Double? =
        Rm4Expression.evaluate(expression, mapOf(variable to x))?.takeIf { it.isFinite() }

    /** 返回符号导数表达式；无可回验点时标记 EXACT，数值回验通过才标记 VERIFIED。 */
    fun differentiate(expression: String, variable: String = "x"): Rm4ScienceResult<String> {
        val trimmed = expression.trim()
        if (trimmed.isEmpty() || trimmed.length > Rm4RichProtocol.MAX_EXPRESSION) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "表达式为空或超过长度上限")
        }
        val varName = variable.trim().lowercase()
        if (varName.isEmpty() || !varName.first().isLetter()) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "求导变量名不合法")
        }
        val ast = try {
            Parser(trimmed).parse()
        } catch (e: SymbolicUnsupported) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = e.message ?: "不支持的符号结构")
        } catch (e: SymbolicSyntax) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "符号表达式语法错误：${e.message}")
        } catch (_: Exception) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "表达式无法进行内置符号求导")
        }
        val derivativeText = try {
            render(simplify(derivative(ast, varName)))
        } catch (e: SymbolicUnsupported) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = e.message ?: "不支持的符号结构")
        } catch (_: Exception) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "符号求导推导失败")
        }
        if (derivativeText.length > Rm4RichProtocol.MAX_EXPRESSION) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "符号导数表达式过长，已拒绝输出")
        }
        // 对单变量可见表达式做中心差分数值回验；含其他自由符号或定义域不覆盖时如实不宣称 VERIFIED。
        val samples = listOf(-1.3, 0.7, 1.9)
        var checked = 0
        var maxRelativeError = 0.0
        for (x in samples) {
            val fPlus = evaluate(trimmed, varName, x + 1e-5) ?: continue
            val fMinus = evaluate(trimmed, varName, x - 1e-5) ?: continue
            val numeric = (fPlus - fMinus) / 2e-5
            val symbolic = evaluate(derivativeText, varName, x) ?: continue
            val scale = maxOf(1.0, abs(numeric), abs(symbolic))
            val rel = abs(numeric - symbolic) / scale
            if (!rel.isFinite() || rel > 1e-2) {
                return Rm4ScienceResult(
                    value = derivativeText,
                    status = Rm4ScienceStatus.COMPUTED,
                    message = "内置符号求导完成，但数值回验偏差偏大（$rel），仅供参考",
                    errorEstimate = rel,
                    assumptions = listOf("表达式在回验点附近需足够光滑"),
                )
            }
            checked++
            maxRelativeError = maxOf(maxRelativeError, rel)
        }
        return if (checked >= 2) {
            Rm4ScienceResult(
                value = derivativeText,
                status = Rm4ScienceStatus.VERIFIED,
                message = "内置初等符号求导，已通过 $checked 点中心差分数值回验（最大相对偏差 $maxRelativeError）",
                errorEstimate = maxRelativeError,
                assumptions = listOf("按解析求导规则推导；回验点为有限采样点，不构成全局证明"),
            )
        } else {
            Rm4ScienceResult(
                value = derivativeText,
                status = Rm4ScienceStatus.EXACT,
                message = "内置初等符号求导（解析规则精确；含其他自由符号或定义域限制，未数值回验）",
            )
        }
    }
    /** 可选符号规则包中的单条声明式重写规则，仅匹配 AST 并替换，不执行任何代码。 */
    data class Rm4SymbolicRule(val pattern: String, val replacement: String, val description: String = "")

    private data class CompiledSymbolicRule(
        val source: Rm4SymbolicRule,
        val pattern: Expr,
        val replacement: Expr,
    )

    private val WILDCARD_PATTERN = Regex("\\?([A-Za-z][A-Za-z0-9_]*)")
    private const val WILDCARD_PREFIX = "rm4w_"
    private const val MAX_RULES = 64
    private const val MAX_RULE_STEPS = 48
    private const val MAX_RULE_NODES = 800

    private fun wildcardSource(source: String): String =
        WILDCARD_PATTERN.replace(source.trim().lowercase()) { match ->
            WILDCARD_PREFIX + match.groupValues[1]
        }

    private fun wildcardNames(source: String): Set<String> =
        WILDCARD_PATTERN.findAll(source).map { WILDCARD_PREFIX + it.groupValues[1].lowercase() }.toSet()

    private fun collectVars(expr: Expr): Set<String> = when (expr) {
        is Expr.Num -> emptySet()
        is Expr.Var -> setOf(expr.name)
        is Expr.Neg -> collectVars(expr.value)
        is Expr.Add -> collectVars(expr.left) + collectVars(expr.right)
        is Expr.Sub -> collectVars(expr.left) + collectVars(expr.right)
        is Expr.Mul -> collectVars(expr.left) + collectVars(expr.right)
        is Expr.Div -> collectVars(expr.left) + collectVars(expr.right)
        is Expr.Pow -> collectVars(expr.base) + collectVars(expr.exp)
        is Expr.Func -> collectVars(expr.arg)
    }

    internal fun validateRules(rules: List<Rm4SymbolicRule>): Result<Unit> = compileRules(rules).map { }

    private fun compileRules(rules: List<Rm4SymbolicRule>): Result<List<CompiledSymbolicRule>> = runCatching {
        if (rules.size > MAX_RULES) throw IllegalArgumentException("规则数量超过 $MAX_RULES 上限")
        rules.mapIndexed { index, rule ->
            val rawPattern = rule.pattern.trim()
            val rawReplacement = rule.replacement.trim()
            if (rawPattern.isEmpty() || rawReplacement.isEmpty()) throw IllegalArgumentException("规则 ${index + 1} 不能为空")
            if (rawPattern.length > 240 || rawReplacement.length > 240) throw IllegalArgumentException("规则 ${index + 1} 超过长度上限")
            val patternWildcards = wildcardNames(rawPattern)
            if (patternWildcards.isEmpty()) throw IllegalArgumentException("规则 ${index + 1} 模式必须包含 ?变量 通配符")
            val patternSource = wildcardSource(rawPattern)
            val replacementSource = wildcardSource(rawReplacement)
            if ('?' in patternSource || '?' in replacementSource) throw IllegalArgumentException("规则 ${index + 1} 通配符格式错误")
            val patternExpr = Parser(patternSource).parse()
            val replacementExpr = Parser(replacementSource).parse()
            val patternVars = collectVars(patternExpr)
            val replacementVars = collectVars(replacementExpr)
            val unknown = replacementVars.filterNot { it in patternVars }
            if (unknown.isNotEmpty()) throw IllegalArgumentException("规则 ${index + 1} 替换式引用了模式中不存在的变量：${unknown.joinToString()}")
            if (patternWildcards.isEmpty()) throw IllegalArgumentException("规则 ${index + 1} 缺少通配符")
            CompiledSymbolicRule(rule, patternExpr, replacementExpr)
        }
    }

    private fun matchSymbolic(pattern: Expr, target: Expr, binds: MutableMap<String, Expr>): Boolean = when (pattern) {
        is Expr.Var -> {
            if (pattern.name.startsWith(WILDCARD_PREFIX)) {
                val existing = binds[pattern.name]
                if (existing == null) {
                    binds[pattern.name] = target
                    true
                } else {
                    existing == target
                }
            } else {
                target is Expr.Var && target.name == pattern.name
            }
        }
        is Expr.Num -> target is Expr.Num && pattern.value == target.value
        is Expr.Neg -> target is Expr.Neg && matchSymbolic(pattern.value, target.value, binds)
        is Expr.Func -> target is Expr.Func && pattern.name == target.name && matchSymbolic(pattern.arg, target.arg, binds)
        is Expr.Add -> target is Expr.Add && matchPair(pattern.left, pattern.right, target.left, target.right, binds)
        is Expr.Sub -> target is Expr.Sub && matchPair(pattern.left, pattern.right, target.left, target.right, binds)
        is Expr.Mul -> target is Expr.Mul && (matchPair(pattern.left, pattern.right, target.left, target.right, binds) ||
            matchPair(pattern.left, pattern.right, target.right, target.left, binds))
        is Expr.Div -> target is Expr.Div && matchPair(pattern.left, pattern.right, target.left, target.right, binds)
        is Expr.Pow -> target is Expr.Pow && matchPair(pattern.base, pattern.exp, target.base, target.exp, binds)
    }

    private fun matchPair(
        patternLeft: Expr,
        patternRight: Expr,
        targetLeft: Expr,
        targetRight: Expr,
        binds: MutableMap<String, Expr>,
    ): Boolean {
        val snapshot = binds.toMap()
        if (matchSymbolic(patternLeft, targetLeft, binds) && matchSymbolic(patternRight, targetRight, binds)) return true
        binds.clear()
        binds.putAll(snapshot)
        return false
    }

    private fun substituteSymbolic(expr: Expr, binds: Map<String, Expr>): Expr = when (expr) {
        is Expr.Num -> expr
        is Expr.Var -> binds[expr.name] ?: expr
        is Expr.Neg -> Expr.Neg(substituteSymbolic(expr.value, binds))
        is Expr.Add -> Expr.Add(substituteSymbolic(expr.left, binds), substituteSymbolic(expr.right, binds))
        is Expr.Sub -> Expr.Sub(substituteSymbolic(expr.left, binds), substituteSymbolic(expr.right, binds))
        is Expr.Mul -> Expr.Mul(substituteSymbolic(expr.left, binds), substituteSymbolic(expr.right, binds))
        is Expr.Div -> Expr.Div(substituteSymbolic(expr.left, binds), substituteSymbolic(expr.right, binds))
        is Expr.Pow -> Expr.Pow(substituteSymbolic(expr.base, binds), substituteSymbolic(expr.exp, binds))
        is Expr.Func -> Expr.Func(expr.name, substituteSymbolic(expr.arg, binds))
    }

    private fun symbolicNodeCount(expr: Expr): Int = when (expr) {
        is Expr.Num, is Expr.Var -> 1
        is Expr.Neg -> 1 + symbolicNodeCount(expr.value)
        is Expr.Func -> 1 + symbolicNodeCount(expr.arg)
        is Expr.Add -> 1 + symbolicNodeCount(expr.left) + symbolicNodeCount(expr.right)
        is Expr.Sub -> 1 + symbolicNodeCount(expr.left) + symbolicNodeCount(expr.right)
        is Expr.Mul -> 1 + symbolicNodeCount(expr.left) + symbolicNodeCount(expr.right)
        is Expr.Div -> 1 + symbolicNodeCount(expr.left) + symbolicNodeCount(expr.right)
        is Expr.Pow -> 1 + symbolicNodeCount(expr.base) + symbolicNodeCount(expr.exp)
    }

    private fun rewriteSymbolicOnce(expr: Expr, rules: List<CompiledSymbolicRule>, depth: Int = 0): Pair<Expr, Boolean> {
        if (depth > 64) return expr to false
        for (rule in rules) {
            val binds = linkedMapOf<String, Expr>()
            if (matchSymbolic(rule.pattern, expr, binds)) {
                val replaced = simplify(substituteSymbolic(rule.replacement, binds))
                return replaced to true
            }
        }
        return when (expr) {
            is Expr.Num, is Expr.Var -> expr to false
            is Expr.Neg -> {
                val (value, hit) = rewriteSymbolicOnce(expr.value, rules, depth + 1)
                (if (hit) Expr.Neg(value) else expr) to hit
            }
            is Expr.Func -> {
                val (arg, hit) = rewriteSymbolicOnce(expr.arg, rules, depth + 1)
                (if (hit) Expr.Func(expr.name, arg) else expr) to hit
            }
            is Expr.Add -> rewriteBinary(expr.left, expr.right, rules, depth) { a, b -> Expr.Add(a, b) }
            is Expr.Sub -> rewriteBinary(expr.left, expr.right, rules, depth) { a, b -> Expr.Sub(a, b) }
            is Expr.Mul -> rewriteBinary(expr.left, expr.right, rules, depth) { a, b -> Expr.Mul(a, b) }
            is Expr.Div -> rewriteBinary(expr.left, expr.right, rules, depth) { a, b -> Expr.Div(a, b) }
            is Expr.Pow -> rewriteBinary(expr.base, expr.exp, rules, depth) { a, b -> Expr.Pow(a, b) }
        }
    }

    private fun rewriteBinary(
        left: Expr,
        right: Expr,
        rules: List<CompiledSymbolicRule>,
        depth: Int,
        build: (Expr, Expr) -> Expr,
    ): Pair<Expr, Boolean> {
        val (newLeft, leftHit) = rewriteSymbolicOnce(left, rules, depth + 1)
        if (leftHit) return build(newLeft, right) to true
        val (newRight, rightHit) = rewriteSymbolicOnce(right, rules, depth + 1)
        if (rightHit) return build(left, newRight) to true
        return build(left, right) to false
    }

    /**
     * 声明式符号化简：内置代数化简后，按已安装规则包最多应用 48 步 AST 重写。
     * 不使用代码执行。规则包改写只做有限点数值一致性抽样（不是严格符号等价证明，
     * 也不覆盖定义域/奇点/分支条件），因此结果最多标记 COMPUTED，绝不标记 VERIFIED。
     */
    fun simplifyExpression(
        expression: String,
        rules: List<Rm4SymbolicRule> = emptyList(),
    ): Rm4ScienceResult<String> {
        val trimmed = expression.trim()
        if (trimmed.isEmpty() || trimmed.length > Rm4RichProtocol.MAX_EXPRESSION) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "表达式为空或超过长度上限")
        }
        val compiled = compileRules(rules).getOrElse { error ->
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "符号规则无效：${error.message}")
        }
        val ast = try {
            Parser(trimmed).parse()
        } catch (e: SymbolicUnsupported) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = e.message ?: "不支持的符号结构")
        } catch (e: SymbolicSyntax) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "符号表达式语法错误：${e.message}")
        } catch (_: Exception) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "表达式无法进行符号化简")
        }
        var current = ast
        var applied = 0
        try {
            while (applied < MAX_RULE_STEPS) {
                val (next, hit) = rewriteSymbolicOnce(current, compiled)
                if (!hit) break
                current = simplify(next)
                applied++
                if (symbolicNodeCount(current) > MAX_RULE_NODES) {
                    return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "规则重写后表达式规模超过安全上限")
                }
            }
            if (applied >= MAX_RULE_STEPS) {
                val (_, stillChanging) = rewriteSymbolicOnce(current, compiled)
                if (stillChanging) {
                    return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "规则重写超过最大步数上限，可能存在循环规则")
                }
            }
        } catch (e: SymbolicUnsupported) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = e.message ?: "符号化简失败")
        } catch (_: Exception) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "符号规则应用失败")
        }
        val simplified = try {
            render(current)
        } catch (_: Exception) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "符号化简结果渲染失败")
        }
        if (simplified.length > Rm4RichProtocol.MAX_EXPRESSION) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "符号化简结果过长，已拒绝输出")
        }
        var checked = 0
        var maxRelativeError = 0.0
        for (x in listOf(-1.27, 0.73, 1.91, 2.37)) {
            val originalValue = evaluate(trimmed, "x", x) ?: continue
            val simplifiedValue = evaluate(simplified, "x", x) ?: continue
            val scale = maxOf(1.0, abs(originalValue), abs(simplifiedValue))
            val relative = abs(originalValue - simplifiedValue) / scale
            if (!relative.isFinite() || relative > 1e-6) {
                return Rm4ScienceResult(
                    status = Rm4ScienceStatus.ERROR,
                    message = "规则化简结果与原式在数值抽样点不一致（相对偏差 $relative），已拒绝输出",
                )
            }
            maxRelativeError = maxOf(maxRelativeError, relative)
            checked++
        }
        return when {
            applied == 0 -> Rm4ScienceResult(
                value = simplified,
                status = Rm4ScienceStatus.EXACT,
                message = if (compiled.isEmpty()) "内置符号代数化简（未做形式化证明）" else "内置符号代数化简（规则包未触发重写；未做形式化证明）",
                assumptions = listOf("内置恒等代数变形；不是形式化符号证明", "未检查定义域、奇点与分支条件"),
            )
            checked >= 2 -> Rm4ScienceResult(
                value = simplified,
                status = Rm4ScienceStatus.COMPUTED,
                message = "规则包应用 $applied 步；在 $checked 个抽样点与原式数值一致（最大相对偏差 $maxRelativeError），仅为有限数值抽样一致性，不构成严格符号等价或全定义域证明",
                errorEstimate = maxRelativeError,
                assumptions = listOf(
                    "规则包为外部声明的 AST 重写规则，未做形式化符号等价证明",
                    "仅抽样检查有限点 x，未覆盖定义域、奇点、分支割线与极限条件",
                    "使用者必须确认每条规则的适用域；不得将数值一致当作恒等式证明",
                ),
            )
            else -> Rm4ScienceResult(
                value = simplified,
                status = Rm4ScienceStatus.COMPUTED,
                message = "规则包应用 $applied 步；未能完成数值抽样（含其他自由变量、定义域外或不可求值点），未验证等价性",
                assumptions = listOf(
                    "规则包为外部声明的 AST 重写规则，未做形式化符号等价证明",
                    "未检查定义域、奇点与分支条件；结果仅为规则改写输出，需使用者确认适用域",
                ),
            )
        }
    }

}
