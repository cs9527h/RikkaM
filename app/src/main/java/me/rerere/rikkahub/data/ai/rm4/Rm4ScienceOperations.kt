package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.math.BigDecimal

/**
 * RM4 通用科学计算操作协议 v1.0：
 * 主模型通过 science_compute 工具传入结构化 op + 字段；显示用 LaTeX 仅作为元数据回传，绝不参与求值。
 * 所有响应都带 protocol_version / status / verification / structured_expression / result / meta，
 * 以区分显示层公式与计算层表达式，并明确验证状态、单位、精度、误差与适用条件。
 */
data class Rm4HistogramBin(val from: Double, val to: Double, val count: Int)

data class Rm4PlotSampleData(
    val kind: String,
    val functionSegments: List<Pair<String, List<List<Pair<Double, Double>>>>> = emptyList(),
    val coordinateSegments: List<Pair<String, List<Pair<Pair<Double, Double>, Pair<Double, Double>>>>> = emptyList(),
    val polylines: List<Pair<String, List<Pair<Double, Double>>>> = emptyList(),
    val referencePolylines: List<Pair<String, List<Pair<Double, Double>>>> = emptyList(),
    val phasorVectors: List<Pair<String, Pair<Double, Double>>> = emptyList(),
    val vectors: List<Rm4ScienceEngine.Rm4VectorSample> = emptyList(),
    val surface: List<List<Double?>> = emptyList(),
    val histogram: List<Rm4HistogramBin> = emptyList(),
    val summary: Map<String, Double> = emptyMap(),
)

object Rm4ScienceOperations {
    const val PROTOCOL_VERSION = "1.0"
    const val MAX_REQUEST_CHARS = 32_768

    val operationNames: List<String> = listOf(
        "evaluate_real",
        "evaluate_high_precision",
        "evaluate_complex",
        "matrix_determinant",
        "matrix_inverse",
        "matrix_transpose",
        "matrix_multiply",
        "solve_linear",
        "solve_equation",
        "symbolic_derivative",
        "symbolic_integral",
        "symbolic_simplify",
        "numerical_derivative",
        "partial_derivative",
        "numerical_integral",
        "adaptive_integral",
        "solve_ode",
        "describe",
        "normal_cdf",
        "linear_regression",
        "lagrange_interpolate",
        "convert_unit",
        "dimension_of",
        "check_dimensions",
        "resolve_variables",
        "plot_sample",
        "simulate_projectile",
        "capabilities",
    )

    private class ScienceArgException(message: String) : IllegalArgumentException(message)

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.number(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.doubleOrNull ?: if (it.content == "null") null else null }

    private fun JsonObject.intValue(key: String): Int? = number(key)?.let { value ->
        if (!value.isFinite() || value != Math.floor(value)) throw ScienceArgException("$key 必须是整数")
        value.toInt()
    }

    private fun JsonObject.requireString(key: String): String =
        string(key)?.trim()?.takeIf { it.isNotEmpty() } ?: throw ScienceArgException("缺少字符串参数 $key")

    private fun JsonObject.requireNumber(key: String): Double =
        number(key)?.takeIf { it.isFinite() } ?: throw ScienceArgException("缺少有限数值参数 $key")

    private fun JsonObject.optionalNumber(key: String, default: Double): Double {
        if (this[key] == null) return default
        return requireNumber(key)
    }

    private fun JsonObject.flexibleNumber(key: String): Double? {
        val element = this[key] ?: return null
        if (element is JsonNull) return null
        val primitive = element as? JsonPrimitive ?: throw ScienceArgException("参数 $key 必须是有限数值")
        val value = if (primitive.isString) primitive.contentOrNull?.trim()?.toDoubleOrNull() else primitive.doubleOrNull
        if (value == null || !value.isFinite()) throw ScienceArgException("参数 $key 必须是有限数值")
        return value
    }

    private fun JsonObject.numberAny(keys: List<String>, fallback: Double? = null): Double {
        keys.forEach { key ->
            if (this[key] != null && this[key] !is JsonNull) {
                return flexibleNumber(key) ?: throw ScienceArgException("缺少有限数值参数 $key")
            }
        }
        return fallback ?: throw ScienceArgException("缺少有限数值参数 ${keys.first()}")
    }

    private fun JsonObject.numberMap(key: String, stringsAllowed: Boolean = false): Map<String, Double> {
        val obj = this[key] ?: return emptyMap()
        if (obj is JsonNull) return emptyMap()
        val map = obj as? JsonObject ?: throw ScienceArgException("$key 必须是对象")
        val out = linkedMapOf<String, Double>()
        for ((name, element) in map) {
            val primitive = element as? JsonPrimitive ?: throw ScienceArgException("$key.$name 必须是数值")
            val value = if (stringsAllowed) primitive.contentOrNull?.toDoubleOrNull() else primitive.takeIf { !it.isString }?.doubleOrNull
            if (value == null || !value.isFinite()) throw ScienceArgException("$key.$name 必须是有限数值")
            out[name] = value
        }
        return out
    }

    private fun JsonObject.stringMap(key: String): Map<String, String> {
        val obj = this[key] ?: return emptyMap()
        if (obj is JsonNull) return emptyMap()
        val map = obj as? JsonObject ?: throw ScienceArgException("$key 必须是对象")
        val out = linkedMapOf<String, String>()
        for ((name, element) in map) {
            val text = (element as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                ?: throw ScienceArgException("$key.$name 必须是字符串")
            out[name] = text
        }
        return out
    }

    private fun JsonObject.highPrecisionMap(key: String): Map<String, BigDecimal> {
        val obj = this[key] ?: return emptyMap()
        if (obj is JsonNull) return emptyMap()
        val map = obj as? JsonObject ?: throw ScienceArgException("$key 必须是对象")
        val out = linkedMapOf<String, BigDecimal>()
        for ((name, element) in map) {
            val primitive = element as? JsonPrimitive ?: throw ScienceArgException("$key.$name 必须是数字或数字字符串")
            val raw = primitive.contentOrNull ?: throw ScienceArgException("$key.$name 格式错误")
            if (raw.length > 4096) throw ScienceArgException("$key.$name 十进制输入过长")
            val value = try { BigDecimal(raw) } catch (_: Exception) { throw ScienceArgException("$key.$name 不是合法十进制数") }
            out[name] = value
        }
        return out
    }

    private fun JsonObject.doubleList(key: String, required: Boolean = true): List<Double> {
        val element = this[key]
        if (element == null && !required) return emptyList()
        val array = element as? JsonArray ?: throw ScienceArgException("$key 必须是数组")
        return array.mapIndexed { index, item ->
            val value = (item as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            if (value == null || !value.isFinite()) throw ScienceArgException("$key[$index] 必须是有限数值")
            value
        }
    }

    private fun JsonObject.matrix(key: String): Rm4Matrix {
        val array = this[key] as? JsonArray ?: throw ScienceArgException("$key 必须是二维数组")
        if (array.isEmpty() || array.size > 64) throw ScienceArgException("$key 行数必须在 1..64")
        val rows = array.mapIndexed { r, rowElement ->
            val row = rowElement as? JsonArray ?: throw ScienceArgException("$key[$r] 必须是数组")
            if (row.isEmpty() || row.size > 64) throw ScienceArgException("$key[$r] 列数必须在 1..64")
            row.mapIndexed { c, item ->
                val value = (item as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
                if (value == null || !value.isFinite()) throw ScienceArgException("$key[$r][$c] 必须是有限数值")
                value
            }
        }
        if (rows.any { it.size != rows.first().size }) throw ScienceArgException("$key 必须是规则矩阵（每行长度相同）")
        return Rm4Matrix(rows)
    }

    private fun JsonObject.points(key: String): List<Pair<Double, Double>> {
        val array = this[key] as? JsonArray ?: throw ScienceArgException("$key 必须是 [{x,y}] 数组")
        if (array.size > 2000) throw ScienceArgException("$key 最多 2000 个点")
        return array.mapIndexed { index, item ->
            val obj = item as? JsonObject ?: throw ScienceArgException("$key[$index] 必须是 {x,y}")
            val x = obj.number("x") ?: throw ScienceArgException("$key[$index].x 必须是有限数值")
            val y = obj.number("y") ?: throw ScienceArgException("$key[$index].y 必须是有限数值")
            if (!x.isFinite() || !y.isFinite()) throw ScienceArgException("$key[$index] 必须是有限数值")
            x to y
        }
    }

    private fun JsonObject.variablesFor(expression: String): Map<String, Double> {
        val variables = numberMap("variables")
        // 仅含 x 的函数绘图默认由调用方传入 x；科学求值不擅自补变量。
        return variables
    }

    private fun statusOk(status: Rm4ScienceStatus): Boolean =
        status != Rm4ScienceStatus.ERROR && status != Rm4ScienceStatus.UNSUPPORTED

    private fun respond(
        operation: String,
        status: Rm4ScienceStatus,
        message: String,
        result: JsonElement = JsonNull,
        displayLatex: String? = null,
        structuredExpression: String? = null,
        unit: String? = null,
        precision: String = "",
        errorEstimate: Double? = null,
        converged: Boolean? = null,
        assumptions: List<String> = emptyList(),
        extraMeta: JsonObject? = null,
    ): JsonObject = buildJsonObject {
        put("protocol_version", PROTOCOL_VERSION)
        put("operation", operation)
        put("ok", statusOk(status))
        put("status", status.name)
        put("verification", when (status) {
            Rm4ScienceStatus.VERIFIED -> "runtime_verified"
            Rm4ScienceStatus.EXACT -> "symbolic_or_high_precision_exact"
            Rm4ScienceStatus.COMPUTED -> "computed_unverified"
            Rm4ScienceStatus.APPROXIMATE -> "approximate"
            Rm4ScienceStatus.UNSUPPORTED -> "not_computed_unsupported"
            Rm4ScienceStatus.ERROR -> "not_computed_error"
        })
        put("message", message)
        if (!displayLatex.isNullOrBlank()) put("display_latex", displayLatex)
        if (!structuredExpression.isNullOrBlank()) put("structured_expression", structuredExpression)
        put("result", result)
        put("meta", buildJsonObject {
            put("engine", "Rm4ScienceEngine/1.0")
            if (!unit.isNullOrBlank()) put("unit", unit)
            put("precision", precision.ifBlank { "未声明" })
            if (errorEstimate != null && errorEstimate.isFinite()) put("error_estimate", errorEstimate)
            if (converged != null) put("converged", converged)
            put("assumptions", buildJsonArray { assumptions.forEach { add(JsonPrimitive(it)) } })
            if (extraMeta != null) extraMeta.forEach { (k, v) -> put(k, v) }
        })
    }

    private fun respondScalar(
        operation: String,
        r: Rm4ScienceResult<Double>,
        displayLatex: String? = null,
        structuredExpression: String? = null,
    ): JsonObject = respond(
        operation = operation,
        status = r.status,
        message = r.message,
        result = r.value?.takeIf { it.isFinite() }?.let { JsonPrimitive(it) } ?: JsonNull,
        displayLatex = displayLatex,
        structuredExpression = structuredExpression,
        unit = r.unit,
        precision = r.precision,
        errorEstimate = r.errorEstimate,
        converged = r.converged,
        assumptions = r.assumptions,
    )

    private fun matrixJson(matrix: Rm4Matrix): JsonArray = buildJsonArray {
        matrix.rows.forEach { row ->
            add(buildJsonArray { row.forEach { add(JsonPrimitive(it)) } })
        }
    }

    private fun intArrayJson(dim: List<Int>): JsonArray = buildJsonArray { dim.forEach { add(JsonPrimitive(it)) } }

    private fun mapToJson(map: Map<String, Double>): JsonObject = buildJsonObject {
        map.forEach { (k, v) -> if (v.isFinite()) put(k, v) }
    }

    /** 解析并执行一次版本化科学操作；错误统一转为结构化响应，不抛给工具框架。 */
    fun execute(args: JsonObject): JsonObject {
        val operation = args.string("operation")?.trim()?.lowercase()
        if (operation.isNullOrEmpty()) {
            return respond("unknown", Rm4ScienceStatus.ERROR, "缺少 operation；可用操作：${operationNames.joinToString()}")
        }
        val rawVersion = args["version"]?.let { (it as? JsonPrimitive)?.contentOrNull } ?: PROTOCOL_VERSION
        val version = rawVersion.trim().removePrefix("v")
        if (version != "1.0" && version != "1") {
            return respond(operation, Rm4ScienceStatus.UNSUPPORTED, "不支持的协议版本 $rawVersion，当前仅支持 $PROTOCOL_VERSION")
        }
        val displayLatex = args.string("display_latex")
        return try {
            dispatch(operation, args, displayLatex)
        } catch (e: ScienceArgException) {
            respond(operation, Rm4ScienceStatus.ERROR, "参数错误：${e.message}", displayLatex = displayLatex)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            respond(operation, Rm4ScienceStatus.ERROR, "计算失败：${e.javaClass.simpleName}", displayLatex = displayLatex)
        }
    }

    fun executeJson(raw: String): JsonObject {
        if (raw.length > MAX_REQUEST_CHARS) {
            return respond("unknown", Rm4ScienceStatus.ERROR, "请求超过 ${MAX_REQUEST_CHARS} 字符上限")
        }
        return try {
            val element = Json.parseToJsonElement(raw)
            val obj = element as? JsonObject ?: return respond("unknown", Rm4ScienceStatus.ERROR, "请求必须是 JSON 对象")
            execute(obj)
        } catch (_: Exception) {
            respond("unknown", Rm4ScienceStatus.ERROR, "请求不是合法 JSON")
        }
    }

    /**
     * 动态交互组件统一入口：将抛体模拟封装为结构化 simulate_projectile 请求，
     * 经 executeJson 的协议校验与响应路由后再回填 UI，而不是绕过协议直接调用底层引擎。
     */
    private fun parseStatus(response: JsonObject): Rm4ScienceStatus =
        response.string("status")?.let { raw -> Rm4ScienceStatus.entries.firstOrNull { it.name == raw } } ?: Rm4ScienceStatus.ERROR

    /** 科学计算块统一走 evaluate_real 协议并恢复状态/元数据，避免 UI 私有旁路求值。 */
    fun executeEvaluateReal(expression: String, variables: Map<String, Double>): Rm4ScienceResult<Double> {
        val request = buildJsonObject {
            put("operation", "evaluate_real")
            put("expression", expression)
            put("variables", buildJsonObject { variables.forEach { (name, value) -> if (value.isFinite()) put(name, value) } })
        }.toString()
        val response = executeJson(request)
        val status = parseStatus(response)
        val meta = response["meta"] as? JsonObject
        val value = (response["result"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        return Rm4ScienceResult(
            value = value,
            status = status,
            message = response.string("message").orEmpty(),
            unit = meta?.string("unit"),
            precision = meta?.string("precision").orEmpty(),
            errorEstimate = meta?.number("error_estimate"),
            converged = (meta?.get("converged") as? JsonPrimitive)?.booleanOrNull,
            assumptions = (meta?.get("assumptions") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
        )
    }

    /** 动态函数绘图组件经 plot_sample 协议采样，保留不连续分段。 */
    fun executeFunctionPlot(
        expression: String,
        variables: Map<String, Double>,
        xMin: Double,
        xMax: Double,
        count: Int = 220,
    ): Rm4ScienceResult<List<List<Pair<Double, Double>>>> {
        val request = buildJsonObject {
            put("operation", "plot_sample")
            put("kind", "function")
            put("expression", expression)
            put("variables", buildJsonObject { variables.forEach { (name, value) -> if (value.isFinite()) put(name, value) } })
            put("x_min", xMin); put("x_max", xMax); put("count", count)
        }.toString()
        val response = executeJson(request)
        val status = parseStatus(response)
        val result = response["result"] as? JsonObject
        if (result == null || status == Rm4ScienceStatus.ERROR || status == Rm4ScienceStatus.UNSUPPORTED) {
            return Rm4ScienceResult(status = status, message = response.string("message").orEmpty())
        }
        fun point(element: JsonElement?): Pair<Double, Double>? {
            val obj = element as? JsonObject ?: return null
            val x = obj.number("x") ?: return null
            val y = obj.number("y") ?: return null
            return if (x.isFinite() && y.isFinite()) x to y else null
        }
        val segments = (result["segments"] as? JsonArray)?.mapNotNull { seg ->
            val points = (seg as? JsonArray)?.mapNotNull { point(it) }.orEmpty()
            points.takeIf { it.isNotEmpty() }
        }.orEmpty()
        return Rm4ScienceResult(segments, status, response.string("message").orEmpty())
    }

    fun executeProjectile(v0: Double, angleDeg: Double, gravity: Double): Rm4ScienceResult<Rm4ProjectileResult> {
        val request = buildJsonObject {
            put("operation", "simulate_projectile")
            put("v0", v0); put("angle_deg", angleDeg); put("gravity", gravity)
        }.toString()
        val response = executeJson(request)
        val ok = response.string("status") != Rm4ScienceStatus.ERROR.name && response.string("status") != Rm4ScienceStatus.UNSUPPORTED.name
        val result = response["result"] as? JsonObject
        if (!ok || result == null) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = response.string("message") ?: "抛体计算失败")
        }
        val trajectory = (result["trajectory"] as? JsonArray)?.mapNotNull { element ->
            val point = element as? JsonObject ?: return@mapNotNull null
            val x = point.number("x") ?: return@mapNotNull null
            val y = point.number("y") ?: return@mapNotNull null
            x to y
        } ?: emptyList()
        val projectile = Rm4ProjectileResult(
            range = result.number("range") ?: return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "响应缺少 range"),
            maxHeight = result.number("max_height") ?: return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "响应缺少 max_height"),
            flightTime = result.number("flight_time") ?: return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "响应缺少 flight_time"),
            trajectory = trajectory,
        )
        return Rm4ScienceResult(projectile, Rm4ScienceStatus.COMPUTED, "结构化 simulate_projectile 计算完成", errorEstimate = null, converged = true)
    }

    /**
     * 通用科学绘图组件入口：所有模式都通过 plot_sample 结构化协议采样，渲染器不再直接调用引擎。
     * 仅用于原生 Canvas 展示；返回分段/点/向量/曲面结构，失败时保持 ERROR 状态。
     */
    fun executePlotSample(
        mode: String,
        expressions: List<String>,
        xMin: Double,
        xMax: Double,
        yMin: Double,
        yMax: Double,
        variables: Map<String, Double>,
        values: List<Double> = emptyList(),
        series: List<Rm4Series> = emptyList(),
        labels: List<String> = emptyList(),
        matrix: List<List<Double>> = emptyList(),
        highResolution: Boolean = false,
    ): Rm4ScienceResult<Rm4PlotSampleData> {
        val kind = mode.trim().lowercase().replace('-', '_')
        if (!xMin.isFinite() || !xMax.isFinite() || !yMin.isFinite() || !yMax.isFinite() || xMax <= xMin || yMax <= yMin) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "绘图范围必须是有限值且 max > min")
        }
        val envJson = buildJsonObject { variables.forEach { (name, value) -> if (value.isFinite()) put(name, value) } }
        val clean = expressions.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty() && kind !in setOf("statistics", "distribution", "time_series", "geometry", "phasor", "matrix_transform")) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "绘图表达式为空")
        fun points(array: JsonArray?): List<Pair<Double, Double>> = (array ?: JsonArray(emptyList())).mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val x = obj.number("x") ?: return@mapNotNull null
            val y = obj.number("y") ?: return@mapNotNull null
            if (x.isFinite() && y.isFinite()) x to y else null
        }
        val valuesJson = buildJsonArray { values.filter { it.isFinite() }.take(Rm4RichProtocol.MAX_CHART_POINTS).forEach { add(JsonPrimitive(it)) } }
        val seriesJson = buildJsonArray {
            series.take(6).forEach { s ->
                add(buildJsonObject {
                    put("name", s.name.take(128))
                    put("x", buildJsonArray { s.x.filter { it.isFinite() }.take(Rm4RichProtocol.MAX_CHART_POINTS).forEach { add(JsonPrimitive(it)) } })
                    put("values", buildJsonArray { s.values.filter { it.isFinite() }.take(Rm4RichProtocol.MAX_CHART_POINTS).forEach { add(JsonPrimitive(it)) } })
                })
            }
        }
        val labelsJson = buildJsonArray { labels.take(12).forEach { add(JsonPrimitive(it.take(128))) } }
        val matrixJson = buildJsonArray {
            matrix.take(2).forEach { row -> add(buildJsonArray { row.take(2).forEach { add(JsonPrimitive(it)) } }) }
        }
        fun baseRequest(reqKind: String, configure: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): String = buildJsonObject {
            put("operation", "plot_sample")
            put("kind", reqKind)
            put("variables", envJson)
            put("x_min", xMin); put("x_max", xMax); put("y_min", yMin); put("y_max", yMax)
            put("values", valuesJson); put("series", seriesJson); put("labels", labelsJson)
            put("matrix", matrixJson)
            configure()
        }.toString()
        fun readPolySeries(array: JsonArray?): List<Pair<String, List<Pair<Double, Double>>>> = (array ?: JsonArray(emptyList())).mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.string("name")?.takeIf { it.isNotBlank() } ?: "图形"
            val xs = (obj["x"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull }.orEmpty()
            val ys = (obj["y"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull }.orEmpty()
            if (xs.size != ys.size || xs.isEmpty()) return@mapNotNull null
            name to xs.zip(ys).filter { (x, y) -> x.isFinite() && y.isFinite() }
        }
        fun execute(request: String): Pair<JsonObject, Rm4ScienceStatus> {
            val response = executeJson(request)
            val status = parseStatus(response)
            val result = response["result"] as? JsonObject
            if (result == null || status == Rm4ScienceStatus.ERROR || status == Rm4ScienceStatus.UNSUPPORTED) {
                throw IllegalStateException(response.string("message") ?: "plot_sample 采样失败")
            }
            return result to status
        }
        try {
            return when (kind) {
                "implicit", "contour" -> {
                    val expr = clean.first()
                    val req = baseRequest(kind) {
                        val resolution = if (highResolution) 48 else 36
                        put("expression", expr); put("grid", resolution); put("count", resolution)
                    }
                    val (result, status) = execute(req)
                    val segments = (result["segments"] as? JsonArray)?.mapNotNull { element ->
                        val obj = element as? JsonObject ?: return@mapNotNull null
                        val from = obj["from"] as? JsonObject ?: return@mapNotNull null
                        val to = obj["to"] as? JsonObject ?: return@mapNotNull null
                        val ax = from.number("x") ?: return@mapNotNull null; val ay = from.number("y") ?: return@mapNotNull null
                        val bx = to.number("x") ?: return@mapNotNull null; val by = to.number("y") ?: return@mapNotNull null
                        if (listOf(ax, ay, bx, by).all { it.isFinite() }) ((ax to ay) to (bx to by)) else null
                    }.orEmpty()
                    Rm4ScienceResult(Rm4PlotSampleData(kind = kind, coordinateSegments = listOf(expr to segments)), status, "结构化 plot_sample 采样完成")
                }
                "parametric" -> {
                    val parts = if (clean.size >= 2) clean.take(2) else clean.first().split(';').map { it.trim() }.filter { it.isNotEmpty() }
                    if (parts.size < 2) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "参数方程需要 x(t) 与 y(t) 两个表达式")
                    val label = "(${parts[0]}, ${parts[1]})"
                    val req = baseRequest(kind) {
                        val resolution = if (highResolution) 420 else 220
                        put("expression", parts[0]); put("expression2", parts[1]); put("count", resolution)
                    }
                    val (result, status) = execute(req)
                    val pts = points(result["points"] as? JsonArray)
                    Rm4ScienceResult(Rm4PlotSampleData(kind = kind, polylines = listOf(label to pts)), status, "结构化 plot_sample 采样完成")
                }
                "polar" -> {
                    val expr = clean.first()
                    val req = baseRequest(kind) {
                        val resolution = if (highResolution) 420 else 220
                        put("expression", expr); put("count", resolution)
                    }
                    val (result, status) = execute(req)
                    val pts = points(result["points"] as? JsonArray)
                    Rm4ScienceResult(Rm4PlotSampleData(kind = kind, polylines = listOf(expr to pts)), status, "结构化 plot_sample 采样完成")
                }
                "vector_field" -> {
                    val parts = if (clean.size >= 2) clean.take(2) else clean.first().split(';').map { it.trim() }.filter { it.isNotEmpty() }
                    if (parts.size < 2) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "向量场需要 u(x,y) 与 v(x,y) 两个表达式")
                    val req = baseRequest(kind) {
                        put("expression", parts[0]); put("expression2", parts[1]); put("grid", if (highResolution) 12 else 9)
                    }
                    val (result, status) = execute(req)
                    val vectors = (result["vectors"] as? JsonArray)?.mapNotNull { element ->
                        val obj = element as? JsonObject ?: return@mapNotNull null
                        val x = obj.number("x") ?: return@mapNotNull null; val y = obj.number("y") ?: return@mapNotNull null
                        val u = obj.number("u") ?: return@mapNotNull null; val v = obj.number("v") ?: return@mapNotNull null
                        if (listOf(x, y, u, v).all { it.isFinite() }) Rm4ScienceEngine.Rm4VectorSample(x, y, u, v) else null
                    }.orEmpty()
                    Rm4ScienceResult(Rm4PlotSampleData(kind = kind, vectors = vectors), status, "结构化 plot_sample 采样完成")
                }
                "surface3d" -> {
                    val expr = clean.first()
                    val req = baseRequest(kind) {
                        val resolution = if (highResolution) 26 else 16
                        put("expression", expr); put("grid", resolution)
                    }
                    val (result, status) = execute(req)
                    val surface = (result["surface"] as? JsonArray)?.map { row ->
                        (row as? JsonArray)?.map { value ->
                            (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                        }.orEmpty()
                    }.orEmpty()
                    Rm4ScienceResult(Rm4PlotSampleData(kind = kind, surface = surface), status, "结构化 plot_sample 采样完成")
                }
                "distribution" -> {
                    val family = clean.firstOrNull()?.lowercase() ?: "normal"
                    val req = baseRequest("distribution") {
                        val resolution = if (highResolution) 420 else 220
                        put("expression", family); put("count", resolution)
                    }
                    val (result, status) = execute(req)
                    val lines = readPolySeries(result["polylines"] as? JsonArray)
                    val summary = buildMap {
                        val summaryObj = result["summary"] as? JsonObject
                        summaryObj?.number("mean")?.takeIf { it.isFinite() }?.let { put("mean", it) }
                        summaryObj?.number("std_dev")?.takeIf { it.isFinite() }?.let { put("std_dev", it) }
                        summaryObj?.number("variance")?.takeIf { it.isFinite() }?.let { put("variance", it) }
                        summaryObj?.number("median")?.takeIf { it.isFinite() }?.let { put("median", it) }
                    }
                    Rm4ScienceResult(Rm4PlotSampleData(kind = "distribution", polylines = lines, summary = summary), status, "结构化 plot_sample 连续分布密度与累积分布完成")
                }
                "statistics" -> {
                    val req = baseRequest("statistics") {}
                    val (result, status) = execute(req)
                    val bins = (result["bins"] as? JsonArray)?.mapNotNull { element ->
                        val obj = element as? JsonObject ?: return@mapNotNull null
                        val from = obj.number("from") ?: return@mapNotNull null
                        val to = obj.number("to") ?: return@mapNotNull null
                        val count = obj.number("count")?.toInt() ?: return@mapNotNull null
                        if (from.isFinite() && to.isFinite() && count >= 0) Rm4HistogramBin(from, to, count) else null
                    }.orEmpty()
                    val summary = buildMap {
                        result.number("mean")?.takeIf { it.isFinite() }?.let { put("mean", it) }
                        result.number("std_dev")?.takeIf { it.isFinite() }?.let { put("std_dev", it) }
                        result.number("sample_count")?.takeIf { it.isFinite() }?.let { put("sample_count", it) }
                    }
                    Rm4ScienceResult(Rm4PlotSampleData(kind = "statistics", histogram = bins, summary = summary), status, "结构化 plot_sample 统计直方图完成")
                }
                "time_series" -> {
                    val req = baseRequest("time_series") {}
                    val (result, status) = execute(req)
                    val lines = (result["series"] as? JsonArray)?.mapNotNull { element ->
                        val obj = element as? JsonObject ?: return@mapNotNull null
                        val name = obj.string("name")?.takeIf { it.isNotBlank() } ?: "序列"
                        val xs = (obj["x"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull }.orEmpty()
                        val ys = (obj["y"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull }.orEmpty()
                        if (xs.size != ys.size || xs.isEmpty()) return@mapNotNull null
                        name to xs.zip(ys).filter { (x, y) -> x.isFinite() && y.isFinite() }
                    }.orEmpty()
                    Rm4ScienceResult(Rm4PlotSampleData(kind = "time_series", polylines = lines), status, "结构化 plot_sample 时间序列完成")
                }
                "geometry" -> {
                    val req = baseRequest("geometry") {}
                    val (result, status) = execute(req)
                    val lines = readPolySeries(result["polylines"] as? JsonArray)
                    Rm4ScienceResult(Rm4PlotSampleData(kind = "geometry", polylines = lines), status, "结构化 plot_sample 几何图形完成")
                }
                "phasor" -> {
                    val req = baseRequest("phasor") {}
                    val (result, status) = execute(req)
                    val vectors = (result["phasors"] as? JsonArray)?.mapNotNull { element ->
                        val obj = element as? JsonObject ?: return@mapNotNull null
                        val name = obj.string("name")?.takeIf { it.isNotBlank() } ?: "相量"
                        val re = obj.number("re") ?: return@mapNotNull null
                        val im = obj.number("im") ?: return@mapNotNull null
                        if (re.isFinite() && im.isFinite()) name to (re to im) else null
                    }.orEmpty()
                    Rm4ScienceResult(Rm4PlotSampleData(kind = "phasor", phasorVectors = vectors), status, "结构化 plot_sample 相量图完成")
                }
                "matrix_transform" -> {
                    val req = baseRequest("matrix_transform") {}
                    val (result, status) = execute(req)
                    val transformed = readPolySeries(result["polylines"] as? JsonArray)
                    val reference = readPolySeries(result["reference"] as? JsonArray)
                    Rm4ScienceResult(Rm4PlotSampleData(kind = "matrix_transform", polylines = transformed, referencePolylines = reference), status, "结构化 plot_sample 矩阵变换完成")
                }
                "function", "" -> {
                    val functions = mutableListOf<Pair<String, List<List<Pair<Double, Double>>>>>()
                    var lastStatus = Rm4ScienceStatus.COMPUTED
                    val resolution = if (highResolution) 420 else 220
                    for (expr in clean.take(6)) {
                        val normalized = Rm4PlotMath.normalizeFunctionExpression(expr, variables)
                        if (!normalized.ok) {
                            return Rm4ScienceResult(
                                status = Rm4ScienceStatus.ERROR,
                                message = normalized.errorMessage() ?: "函数表达式不支持",
                            )
                        }
                        val req = baseRequest("function") { put("expression", normalized.expression); put("count", resolution) }
                        val (result, status) = execute(req)
                        lastStatus = status
                        val segments = (result["segments"] as? JsonArray)?.mapNotNull { seg ->
                            points(seg as? JsonArray).takeIf { it.isNotEmpty() }
                        }.orEmpty()
                        if (segments.isEmpty()) {
                            val hint = normalized.replacedVariable?.let { "（横轴 $it 已映射为 x）" }.orEmpty()
                            return Rm4ScienceResult(
                                status = Rm4ScienceStatus.ERROR,
                                message = "函数 $expr 在绘图区间内没有可绘制的实数值$hint；请检查定义域、变量与参数",
                            )
                        }
                        functions += expr to segments
                    }
                    Rm4ScienceResult(Rm4PlotSampleData(kind = "function", functionSegments = functions), lastStatus, "结构化 plot_sample 采样完成")
                }
                else -> Rm4ScienceResult(status = Rm4ScienceStatus.UNSUPPORTED, message = "不支持的绘图类型：$mode")
            }
        } catch (failure: Exception) {
            return Rm4ScienceResult(
                status = Rm4ScienceStatus.ERROR,
                message = failure.message?.takeIf { it.isNotBlank() } ?: "绘图采样失败",
            )
        }
    }

    /** 动态二次函数组件统一走 plot_sample 结构化操作并解析分段点。 */
    fun executeQuadraticPlot(a: Double, b: Double, c: Double, xMin: Double = -10.0, xMax: Double = 10.0, count: Int = 80): Rm4ScienceResult<List<Pair<Double, Double>>> {
        val request = buildJsonObject {
            put("operation", "plot_sample")
            put("kind", "function")
            put("expression", "a*x^2+b*x+c")
            put("variables", buildJsonObject { put("a", a); put("b", b); put("c", c) })
            put("x_min", xMin); put("x_max", xMax); put("count", count)
        }.toString()
        val response = executeJson(request)
        val ok = response.string("status") != Rm4ScienceStatus.ERROR.name && response.string("status") != Rm4ScienceStatus.UNSUPPORTED.name
        val result = response["result"] as? JsonObject
        if (!ok || result == null) {
            return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = response.string("message") ?: "函数采样失败")
        }
        val segments = result["segments"] as? JsonArray
        val first = segments?.firstOrNull() as? JsonArray
        val points = first?.mapNotNull { element ->
            val point = element as? JsonObject ?: return@mapNotNull null
            val x = point.number("x") ?: return@mapNotNull null
            val y = point.number("y") ?: return@mapNotNull null
            x to y
        } ?: emptyList()
        if (points.isEmpty()) return Rm4ScienceResult(status = Rm4ScienceStatus.ERROR, message = "函数采样无有效点")
        return Rm4ScienceResult(points, Rm4ScienceStatus.COMPUTED, "结构化 plot_sample 采样完成", converged = true)
    }

    private fun dispatch(operation: String, args: JsonObject, displayLatex: String?): JsonObject {
        return when (operation) {
        "evaluate_real" -> {
            val expression = args.requireString("expression")
            val variables = args.variablesFor(expression)
            respondScalar(operation, Rm4ScienceEngine.evaluateReal(expression, variables), displayLatex, expression)
        }
        "evaluate_high_precision" -> {
            val expression = args.requireString("expression")
            val variables = args.highPrecisionMap("variables")
            val value = Rm4ScienceEngine.evaluateHighPrecision(expression, variables)
            if (value == null) respond(
                operation, Rm4ScienceStatus.UNSUPPORTED,
                "高精度求值仅支持 + - * /、整数幂（-100..100）及有限变量，十进制精度与 scale 绝对值上限为 4096，且表达式长度 <= 512；不支持的函数/非整数幂不会伪造结果",
                displayLatex = displayLatex, structuredExpression = expression, precision = "BigDecimal DECIMAL128（34 位十进制有效数字）",
            ) else respond(
                operation, Rm4ScienceStatus.EXACT, "DECIMAL128 高精度求值完成",
                result = JsonPrimitive(value), displayLatex = displayLatex, structuredExpression = expression,
                precision = "BigDecimal DECIMAL128（34 位十进制有效数字）",
            )
        }
        "evaluate_complex" -> {
            val expression = args.requireString("expression")
            val r = Rm4ScienceEngine.evaluateComplex(expression)
            respond(
                operation = operation, status = r.status, message = r.message,
                result = r.value?.let { buildJsonObject { put("re", it.re); put("im", it.im) } } ?: JsonNull,
                displayLatex = displayLatex, structuredExpression = expression, precision = r.precision,
            )
        }
        "matrix_determinant" -> {
            val matrix = args.matrix("matrix")
            val det = matrix.determinant()
            if (det == null) respond(operation, Rm4ScienceStatus.ERROR, "行列式需要非空有限方阵", displayLatex = displayLatex)
            else respond(
                operation, Rm4ScienceStatus.COMPUTED, "列主元高斯消元行列式（浮点计算）",
                result = JsonPrimitive(det), displayLatex = displayLatex, precision = "IEEE-754 double",
                assumptions = listOf("方阵 ${matrix.rowCount}x${matrix.colCount}"),
            )
        }
        "matrix_inverse" -> {
            val matrix = args.matrix("matrix")
            val inverse = matrix.inverse()
                ?: return respond(operation, Rm4ScienceStatus.ERROR, "矩阵奇异/接近奇异、非方阵或输入非有限，无法求逆", displayLatex = displayLatex)
            val product = matrix * inverse
            var residual = 0.0
            if (product != null) {
                for (i in 0 until matrix.rowCount) for (j in 0 until matrix.colCount) {
                    val expected = if (i == j) 1.0 else 0.0
                    residual = maxOf(residual, kotlin.math.abs(product.rows[i][j] - expected))
                }
            }
            val condition = matrix.normInf() * inverse.normInf()
            val verified = residual.isFinite() && residual <= 1e-8 * (1.0 + condition)
            respond(
                operation,
                if (verified) Rm4ScienceStatus.VERIFIED else Rm4ScienceStatus.APPROXIMATE,
                "列主元 Gauss-Jordan 求逆；残差 $residual，1-范数条件数估计 $condition" + if (verified) "，已通过逆矩阵乘积校验" else "，残差或条件数偏大，结果仅供参考",
                result = matrixJson(inverse), displayLatex = displayLatex,
                precision = "IEEE-754 double", errorEstimate = residual,
                converged = verified,
                assumptions = listOf("方阵可逆", "条件数估计为 ||A||_1 * ||A^-1||_1"),
            )
        }
        "matrix_transpose" -> {
            val matrix = args.matrix("matrix")
            respond(operation, Rm4ScienceStatus.EXACT, "矩阵转置", result = matrixJson(matrix.transpose()), displayLatex = displayLatex)
        }
        "matrix_multiply" -> {
            val left = args.matrix("matrix")
            val right = args.matrix("matrix_b")
            val product = left * right
            if (product == null) respond(operation, Rm4ScienceStatus.ERROR, "矩阵维度不匹配：左 ${left.rowCount}x${left.colCount}，右 ${right.rowCount}x${right.colCount}", displayLatex = displayLatex)
            else respond(operation, Rm4ScienceStatus.COMPUTED, "矩阵乘法", result = matrixJson(product), displayLatex = displayLatex, precision = "IEEE-754 double")
        }
        "solve_linear" -> {
            val matrix = args.matrix("matrix")
            val rhs = args.doubleList("rhs")
            if (matrix.rowCount != matrix.colCount || rhs.size != matrix.rowCount) {
                respond(operation, Rm4ScienceStatus.ERROR, "线性方程组需要 ${matrix.rowCount}x${matrix.colCount} 方阵和长度为 ${matrix.rowCount} 的 rhs", displayLatex = displayLatex)
            } else {
                val solution = matrix.solve(rhs)
                if (solution == null) {
                    respond(operation, Rm4ScienceStatus.ERROR, "矩阵奇异/接近奇异，无法稳定求解线性方程组", displayLatex = displayLatex)
                } else {
                    var residual = 0.0
                    for (i in 0 until matrix.rowCount) {
                        val ax = matrix.rows[i].indices.sumOf { j -> matrix.rows[i][j] * solution[j] }
                        residual = maxOf(residual, kotlin.math.abs(ax - rhs[i]))
                    }
                    val xNorm = solution.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0
                    val bNorm = rhs.maxOfOrNull { kotlin.math.abs(it) } ?: 0.0
                    val verified = residual <= 1e-8 * (1.0 + bNorm + matrix.normInf() * xNorm)
                    val inverse = matrix.inverse()
                    val condition = inverse?.let { matrix.normInf() * it.normInf() }
                    respond(
                        operation,
                        if (verified) Rm4ScienceStatus.VERIFIED else Rm4ScienceStatus.APPROXIMATE,
                        "列主元高斯消元求解；残差 $residual" + (condition?.let { "，条件数估计 $it" } ?: "") + if (verified) "，已通过 Ax=b 残差校验" else "，残差偏大，可能病态",
                        result = buildJsonArray { solution.forEach { add(JsonPrimitive(it)) } },
                        displayLatex = displayLatex, precision = "IEEE-754 double", errorEstimate = residual,
                        converged = verified,
                        assumptions = listOf("方阵非奇异", "浮点残差校验阈值按 1e-8 相对缩放"),
                    )
                }
            }
        }
        "solve_equation" -> {
            val left = args.requireString("left")
            val right = args.string("right")?.takeIf { it.isNotBlank() } ?: "0"
            val variable = args.string("variable")?.takeIf { it.isNotBlank() } ?: "x"
            val r = Rm4ScienceEngine.solvePolynomialEquation(left, right, variable)
            respond(
                operation = operation, status = r.status, message = r.message,
                result = r.value?.let { roots -> buildJsonArray { roots.forEach { add(JsonPrimitive(it)) } } } ?: JsonNull,
                displayLatex = displayLatex, structuredExpression = "$left = $right",
                precision = r.precision, errorEstimate = r.errorEstimate, assumptions = r.assumptions,
            )
        }
        "symbolic_derivative" -> {
            val expression = args.requireString("expression")
            val variable = args.string("variable")?.takeIf { it.isNotBlank() } ?: "x"
            val r = Rm4ScienceEngine.symbolicDerivative(expression, variable)
            respond(
                operation, r.status, r.message,
                result = r.value?.let { JsonPrimitive(it) } ?: JsonNull,
                displayLatex = displayLatex, structuredExpression = r.value, precision = r.precision,
            )
        }
        "symbolic_integral" -> {
            val expression = args.requireString("expression")
            val variable = args.string("variable")?.takeIf { it.isNotBlank() } ?: "x"
            val r = Rm4ScienceEngine.symbolicIntegral(expression, variable)
            respond(
                operation, r.status, r.message,
                result = r.value?.let { JsonPrimitive(it) } ?: JsonNull,
                displayLatex = displayLatex, structuredExpression = r.value, precision = r.precision,
            )
        }
        "symbolic_simplify" -> {
            val expression = args.requireString("expression")
            val activeRules = Rm4OptionalPackRuntime.rules()
            val r = Rm4Symbolic.simplifyExpression(expression, activeRules)
            respond(
                operation, r.status, r.message,
                result = r.value?.let { JsonPrimitive(it) } ?: JsonNull,
                displayLatex = displayLatex, structuredExpression = r.value,
                precision = r.precision, errorEstimate = r.errorEstimate, assumptions = r.assumptions,
            )
        }
        "numerical_derivative", "partial_derivative" -> {
            val expression = args.requireString("expression")
            val variable = args.string("variable")?.takeIf { it.isNotBlank() } ?: "x"
            val at = args.requireNumber("at")
            val variables = args.numberMap("variables")
            val r = Rm4ScienceEngine.numericalDerivative(expression, variable, at, variables)
            respondScalar(operation, r, displayLatex, expression)
        }
        "numerical_integral" -> {
            val expression = args.requireString("expression")
            val variable = args.string("variable")?.takeIf { it.isNotBlank() } ?: "x"
            val a = args.requireNumber("a"); val b = args.requireNumber("b")
            val intervals = args.intValue("intervals") ?: 1000
            val variables = args.numberMap("variables")
            respondScalar(operation, Rm4ScienceEngine.numericalIntegral(expression, variable, a, b, intervals, variables), displayLatex, expression)
        }
        "adaptive_integral" -> {
            val expression = args.requireString("expression")
            val variable = args.string("variable")?.takeIf { it.isNotBlank() } ?: "x"
            val a = args.requireNumber("a"); val b = args.requireNumber("b")
            val tolerance = args.optionalNumber("tolerance", 1e-7)
            val maxDepth = args.intValue("max_depth") ?: 12
            val variables = args.numberMap("variables")
            respondScalar(operation, Rm4ScienceEngine.adaptiveIntegral(expression, variable, a, b, tolerance, maxDepth, variables), displayLatex, expression)
        }
        "solve_ode" -> {
            val expression = args.requireString("expression")
            val t0 = args.requireNumber("t0"); val y0 = args.requireNumber("y0"); val t1 = args.requireNumber("t1")
            val steps = (args.intValue("steps") ?: 200).coerceIn(1, 1000)
            val r = Rm4ScienceEngine.solveOde(expression, t0, y0, t1, steps)
            val full = r.value
            val sampled = if (full == null || full.size <= 301) full.orEmpty() else {
                (0..300).map { idx -> full[(idx.toLong() * (full.size - 1) / 300).toInt()] }
            }
            respond(
                operation, r.status, r.message + (if (full != null && sampled.size < full.size) "；结果降采样返回 ${sampled.size}/${full.size} 点" else ""),
                result = buildJsonArray {
                    sampled.forEach { (t, y) -> add(buildJsonObject { put("t", t); put("y", y) }) }
                },
                displayLatex = displayLatex, structuredExpression = expression,
                precision = r.precision, errorEstimate = r.errorEstimate, converged = r.converged, assumptions = r.assumptions,
                extraMeta = buildJsonObject { if (full != null) put("total_points", full.size) },
            )
        }
        "describe" -> {
            val values = args.doubleList("values")
            val r = Rm4ScienceEngine.describeResult(values)
            respond(
                operation, r.status, r.message,
                result = r.value?.let(::mapToJson) ?: JsonNull,
                displayLatex = displayLatex, precision = r.precision, assumptions = r.assumptions,
            )
        }
        "normal_cdf" -> {
            val x = args.numberAny(listOf("x", "value", "z", "number"))
            val mean = args.numberAny(listOf("mean", "mu", "均值", "平均值"), fallback = 0.0)
            val sigma = args.numberAny(listOf("sigma", "std", "sd", "std_dev", "标准差"), fallback = 1.0)
            if (!sigma.isFinite() || sigma <= 0.0) throw ScienceArgException("sigma 必须大于 0（标准差为正数）")
            val r = Rm4ScienceEngine.normalCdfResult(x, mean, sigma)
            respondScalar(operation, r, displayLatex)
        }
        "linear_regression" -> {
            val xs = args.doubleList("xs"); val ys = args.doubleList("ys")
            val r = Rm4ScienceEngine.linearRegression(xs, ys)
            respond(
                operation, r.status, r.message,
                result = r.value?.let(::mapToJson) ?: JsonNull,
                displayLatex = displayLatex, precision = r.precision, errorEstimate = r.errorEstimate, assumptions = r.assumptions,
            )
        }
        "lagrange_interpolate" -> {
            val points = if (args["points"] != null) args.points("points") else args.doubleList("xs").zip(args.doubleList("ys"))
            val x = args.requireNumber("x")
            val value = Rm4ScienceEngine.lagrangeInterpolate(points, x)
            if (value == null) respond(operation, Rm4ScienceStatus.ERROR, "插值点为空、包含非有限值、x 重复或求值非有限", displayLatex = displayLatex)
            else respond(
                operation, Rm4ScienceStatus.COMPUTED, "Lagrange 多项式插值（浮点计算，注意龙格现象）",
                result = JsonPrimitive(value), displayLatex = displayLatex, precision = "IEEE-754 double",
                assumptions = listOf("插值节点互异", "高次插值在区间边缘可能震荡（龙格现象）"),
            )
        }
        "convert_unit" -> {
            val value = args.requireNumber("value")
            val from = args.requireString("from_unit"); val to = args.requireString("to_unit")
            respondScalar(operation, Rm4ScienceEngine.convertUnit(value, from, to), displayLatex, "$value $from -> $to")
        }
        "dimension_of" -> {
            val unit = args.requireString("unit")
            val dim = Rm4ScienceEngine.dimensionOf(unit)
            if (dim == null) respond(operation, Rm4ScienceStatus.UNSUPPORTED, "无法解析单位表达式：$unit", displayLatex = displayLatex)
            else respond(operation, Rm4ScienceStatus.EXACT, "单位量纲（m,kg,s,A,K,mol,cd）", result = intArrayJson(dim), displayLatex = displayLatex, unit = unit)
        }
        "check_dimensions" -> {
            val expression = args.requireString("expression")
            val unitVars = args.stringMap("unit_variables")
            val target = args.string("target_unit")
            val r = Rm4ScienceEngine.checkDimensions(expression, unitVars, target)
            respond(
                operation, r.status, r.message,
                result = r.value?.let(::intArrayJson) ?: JsonNull,
                displayLatex = displayLatex, structuredExpression = expression, unit = r.unit,
                precision = r.precision, assumptions = r.assumptions,
            )
        }
        "resolve_variables" -> {
            val base = args.numberMap("variables")
            val deps = args.stringMap("dependencies")
            val r = Rm4ScienceEngine.resolveVariablesDetailed(base, deps)
            respond(
                operation, r.status, r.message,
                result = r.value?.let(::mapToJson) ?: JsonNull,
                displayLatex = displayLatex, precision = "IEEE-754 double",
                assumptions = listOf("依赖按拓扑顺序求值，循环依赖与未定义引用返回 ERROR"),
            )
        }
        "plot_sample" -> dispatchPlotSample(args, displayLatex)
        "simulate_projectile" -> {
            val v0 = args.requireNumber("v0"); val angle = args.requireNumber("angle_deg"); val gravity = args.optionalNumber("gravity", 9.8)
            if (v0 <= 0.0 || gravity <= 0.0 || angle < 0.0 || angle > 90.0) {
                respond(operation, Rm4ScienceStatus.ERROR, "抛体参数需满足 v0>0, gravity>0, angle_deg∈[0,90]", displayLatex = displayLatex)
            } else {
                val clamped = Rm4SimulatorEngine.projectile(v0, angle, gravity)
                respond(
                    operation, Rm4ScienceStatus.COMPUTED, "理想抛体运动（忽略空气阻力，模型内部将 v0<=500、g<=100 夹取）",
                    result = buildJsonObject {
                        put("range", clamped.range); put("max_height", clamped.maxHeight); put("flight_time", clamped.flightTime)
                        put("trajectory", buildJsonArray { clamped.trajectory.forEach { (x, y) -> add(buildJsonObject { put("x", x); put("y", y) }) } })
                    },
                    displayLatex = displayLatex,
                    precision = "IEEE-754 double", assumptions = listOf("匀强重力场、无空气阻力、发射与落地同高"),
                )
            }
        }
        "capabilities" -> respond(
            operation, Rm4ScienceStatus.EXACT, "RM4 本地安全科学计算能力探测（无需外部密钥）",
            result = buildJsonObject {
                put("protocol_version", PROTOCOL_VERSION)
                put("engine", "Rm4ScienceEngine/1.0")
                put("operations", buildJsonArray { operationNames.forEach { add(JsonPrimitive(it)) } })
                put("registry_version", Rm4ScienceCapabilityRegistry.REGISTRY_VERSION)
                put("subject_modules_version", Rm4SubjectModuleRegistry.VERSION)
                put("subject_modules", Rm4SubjectModuleRegistry.toJsonArray())
                val installedCaps = Rm4OptionalPackRuntime.activeCapabilityIds()
                put("capabilities", Rm4ScienceCapabilityRegistry.toJsonArray(installedCaps))
                put("optional_packs", Rm4OptionalPackRuntime.toJsonArray())
            },
            precision = "能力探测不执行任何模型生成代码",
        )
        else -> respond(operation, Rm4ScienceStatus.UNSUPPORTED, "不支持的操作：$operation；可用操作：${operationNames.joinToString()}", displayLatex = displayLatex)
        }
    }

    private fun dispatchPlotSample(args: JsonObject, displayLatex: String?): JsonObject {
        val kind = args.string("kind")?.trim()?.lowercase() ?: "function"
        val vars = args.numberMap("variables")
        val count = (args.intValue("count") ?: 180).coerceIn(8, 600)
        val grid = (args.intValue("grid") ?: 28).coerceIn(6, 60)
        val xMin = args.optionalNumber("x_min", -10.0); val xMax = args.optionalNumber("x_max", 10.0)
        val yMin = args.optionalNumber("y_min", -10.0); val yMax = args.optionalNumber("y_max", 10.0)
        fun pointJson(p: Pair<Double, Double>): JsonObject = buildJsonObject { put("x", p.first); put("y", p.second) }
        val result: JsonElement
        fun polylineJson(lines: List<Pair<String, List<Pair<Double, Double>>>>): JsonArray = buildJsonArray {
            lines.take(6).forEach { (name, points) ->
                add(buildJsonObject {
                    put("name", name.take(128))
                    put("x", buildJsonArray { points.take(2000).forEach { add(JsonPrimitive(it.first)) } })
                    put("y", buildJsonArray { points.take(2000).forEach { add(JsonPrimitive(it.second)) } })
                })
            }
        }
        fun inputPolylines(): String? {
            val list = (args["series"] as? JsonArray)?.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val name = obj.string("name")?.takeIf { it.isNotBlank() }?.take(128) ?: "图形"
                val rawX = obj["x"] as? JsonArray ?: return@mapNotNull null
                val rawY = (obj["values"] ?: obj["y"]) as? JsonArray ?: return@mapNotNull null
                if (rawX.size != rawY.size || rawX.size < 2 || rawX.size > Rm4RichProtocol.MAX_CHART_POINTS) return "几何点列 x/y 长度必须一致、至少 2 点且不超过 ${Rm4RichProtocol.MAX_CHART_POINTS}"
                val xs = rawX.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull ?: Double.NaN }
                val ys = rawY.map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull ?: Double.NaN }
                if (xs.any { !it.isFinite() } || ys.any { !it.isFinite() }) return "几何点列包含非有限值"
                name to xs.zip(ys)
            }.orEmpty()
            if (list.isEmpty() || list.size > 6) return "几何点列需要 1-6 组"
            return null
        }
        when (kind) {
            "geometry" -> {
                inputPolylines()?.let { throw ScienceArgException(it) }
                val lines = (args["series"] as? JsonArray)?.map { element ->
                    val obj = element as JsonObject
                    val name = obj.string("name")?.takeIf { it.isNotBlank() }?.take(128) ?: "图形"
                    val xs = (obj["x"] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull ?: Double.NaN }
                    val ys = ((obj["values"] ?: obj["y"]) as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull ?: Double.NaN }
                    name to xs.zip(ys)
                }.orEmpty()
                result = buildJsonObject {
                    put("kind", kind)
                    put("polylines", polylineJson(lines))
                }
            }
            "phasor" -> {
                val raw = (args["series"] as? JsonArray)?.mapNotNull { element ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    val name = obj.string("name")?.takeIf { it.isNotBlank() }?.take(128) ?: "相量"
                    val pair = (obj["values"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull }
                    if (pair == null || pair.size != 2 || pair.any { !it.isFinite() }) throw ScienceArgException("相量图每个向量需提供 [实部, 虚部] 两个有限值")
                    Triple(name, pair[0], pair[1])
                }.orEmpty()
                if (raw.isEmpty() || raw.size > 12) throw ScienceArgException("相量图需要 1-12 个二维向量")
                result = buildJsonObject {
                    put("kind", kind)
                    put("phasors", buildJsonArray {
                        raw.forEach { (name, re, im) -> add(buildJsonObject { put("name", name); put("re", re); put("im", im) }) }
                    })
                }
            }
            "matrix_transform" -> {
                inputPolylines()?.let { throw ScienceArgException(it) }
                val rows = (args["matrix"] as? JsonArray)?.map { row ->
                    (row as? JsonArray)?.map { cell ->
                        (cell as? JsonPrimitive)?.takeIf { p -> !p.isString }?.doubleOrNull ?: Double.NaN
                    }.orEmpty()
                }.orEmpty()
                if (rows.size != 2 || rows.any { it.size != 2 } || rows.any { row -> row.any { !it.isFinite() } }) {
                    throw ScienceArgException("矩阵变换需要 2x2 有限矩阵")
                }
                val a = rows[0][0]; val b = rows[0][1]; val c = rows[1][0]; val d = rows[1][1]
                val reference = mutableListOf<Pair<String, List<Pair<Double, Double>>>>()
                val transformed = mutableListOf<Pair<String, List<Pair<Double, Double>>>>()
                (args["series"] as JsonArray).forEach { element ->
                    val obj = element as JsonObject
                    val name = obj.string("name")?.takeIf { it.isNotBlank() }?.take(128) ?: "图形"
                    val xs = (obj["x"] as JsonArray).map { (it as? JsonPrimitive)?.doubleOrNull ?: Double.NaN }
                    val ys = ((obj["values"] ?: obj["y"]) as JsonArray).map { (it as? JsonPrimitive)?.doubleOrNull ?: Double.NaN }
                    val points = xs.zip(ys)
                    reference += name to points
                    transformed += name to points.map { (x, y) -> (a * x + b * y) to (c * x + d * y) }
                }
                result = buildJsonObject {
                    put("kind", kind)
                    put("reference", polylineJson(reference))
                    put("polylines", polylineJson(transformed))
                }
            }
            "function" -> {
                val expression = args.requireString("expression")
                val normalized = Rm4PlotMath.normalizeFunctionExpression(expression, vars)
                if (!normalized.ok) throw ScienceArgException(normalized.errorMessage() ?: "函数表达式不支持")
                val segments = Rm4ScienceEngine.sampleFunctionSegments(normalized.expression, xMin, xMax, count, vars)
                if (segments.isEmpty()) {
                    val hint = normalized.replacedVariable?.let { "（横轴 $it 已映射为 x）" }.orEmpty()
                    throw ScienceArgException("函数 $expression 在绘图区间内没有可绘制的实数值$hint；请检查定义域、变量与参数")
                }
                val total = segments.sumOf { it.size }
                result = buildJsonObject {
                    put("kind", kind)
                    put("normalized_expression", normalized.expression)
                    normalized.replacedVariable?.let { put("replaced_variable", it) }
                    put("segments", buildJsonArray { segments.take(200).forEach { seg -> add(buildJsonArray { seg.forEach { add(pointJson(it)) } }) } })
                    put("point_count", total)
                }
            }
            "implicit", "contour" -> {
                val expression = args.requireString("expression")
                val level = args.optionalNumber("level", 0.0)
                val segments = Rm4ScienceEngine.sampleImplicitSegments(expression, xMin, xMax, yMin, yMax, grid, vars, level)
                result = buildJsonObject {
                    put("kind", kind)
                    put("segments", buildJsonArray {
                        segments.take(3000).forEach { (a, b) ->
                            add(buildJsonObject {
                                put("from", pointJson(a)); put("to", pointJson(b))
                            })
                        }
                    })
                    put("segment_count", segments.size)
                }
            }
            "parametric" -> {
                val pair = (args["expressions"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
                val xExpr = args.string("expression")?.takeIf { it.isNotBlank() } ?: pair?.getOrNull(0) ?: throw ScienceArgException("parametric 需要 expression/expression2 或 expressions[2]")
                val yExpr = args.string("expression2")?.takeIf { it.isNotBlank() } ?: pair?.getOrNull(1) ?: throw ScienceArgException("parametric 需要 expression2")
                val tMin = args.optionalNumber("t_min", 0.0); val tMax = args.optionalNumber("t_max", 2 * Math.PI)
                val points = Rm4ScienceEngine.sampleParametric(xExpr, yExpr, tMin, tMax, count, vars)
                result = buildJsonObject {
                    put("kind", kind)
                    put("points", buildJsonArray { points.forEach { add(pointJson(it)) } })
                }
            }
            "polar" -> {
                val expression = args.requireString("expression")
                val tMin = args.optionalNumber("theta_min", 0.0); val tMax = args.optionalNumber("theta_max", 2 * Math.PI)
                val points = Rm4ScienceEngine.samplePolar(expression, tMin, tMax, count, vars)
                result = buildJsonObject {
                    put("kind", kind)
                    put("points", buildJsonArray { points.forEach { add(pointJson(it)) } })
                }
            }
            "vector_field" -> {
                val u = args.requireString("expression")
                val v = args.string("expression2")?.takeIf { it.isNotBlank() } ?: throw ScienceArgException("vector_field 需要 expression2")
                val samples = Rm4ScienceEngine.sampleVectorField(u, v, xMin, xMax, yMin, yMax, grid.coerceIn(2, 24), vars)
                result = buildJsonObject {
                    put("kind", kind)
                    put("vectors", buildJsonArray {
                        samples.forEach { s -> add(buildJsonObject { put("x", s.x); put("y", s.y); put("u", s.u); put("v", s.v) }) }
                    })
                }
            }
            "surface3d" -> {
                val expression = args.requireString("expression")
                val values = Rm4ScienceEngine.sampleSurface(expression, xMin, xMax, yMin, yMax, grid.coerceIn(2, 48), vars)
                result = buildJsonObject {
                    put("kind", kind)
                    put("surface", buildJsonArray {
                        values.forEach { row -> add(buildJsonArray { row.forEach { value -> add(if (value == null) JsonNull else JsonPrimitive(value)) } }) }
                    })
                }
            }
            "distribution" -> {
                val family = args.string("expression")?.trim()?.lowercase() ?: "normal"
                val rawValues = (args["values"] as? JsonArray)?.mapNotNull { raw ->
                    (raw as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                }.orEmpty()
                fun param(name: String, index: Int, fallback: Double): Double =
                    vars[name]?.takeIf { it.isFinite() } ?: rawValues.getOrNull(index)?.takeIf { it.isFinite() } ?: fallback
                val sampleCount = count.coerceIn(40, 480)
                fun erfApprox(x: Double): Double {
                    val sign = if (x < 0) -1.0 else 1.0
                    val ax = kotlin.math.abs(x)
                    val t = 1.0 / (1.0 + 0.3275911 * ax)
                    val poly = (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t
                    return sign * (1.0 - poly * kotlin.math.exp(-ax * ax))
                }
                val xs: List<Double>
                val pdfs = ArrayList<Double>(sampleCount); val cdfs = ArrayList<Double>(sampleCount)
                val summary: Map<String, Double>
                when (family) {
                    "normal" -> {
                        val mu = param("mu", 0, 0.0)
                        val sigma = param("sigma", 1, 1.0)
                        if (!sigma.isFinite() || sigma <= 0.0) throw ScienceArgException("正态分布标准差 sigma 必须大于 0")
                        val lo = mu - 4.0 * sigma; val hi = mu + 4.0 * sigma
                        xs = List(sampleCount) { i -> lo + (hi - lo) * i / (sampleCount - 1) }
                        val norm = 1.0 / (sigma * kotlin.math.sqrt(2.0 * Math.PI))
                        xs.forEach { x ->
                            val z = (x - mu) / sigma
                            pdfs += norm * kotlin.math.exp(-0.5 * z * z)
                            cdfs += 0.5 * (1.0 + erfApprox(z / kotlin.math.sqrt(2.0)))
                        }
                        summary = mapOf("mean" to mu, "variance" to sigma * sigma, "std_dev" to sigma, "median" to mu)
                    }
                    "uniform" -> {
                        val a = param("a", 0, 0.0); val b = param("b", 1, 1.0)
                        if (!b.isFinite() || b <= a) throw ScienceArgException("均匀分布需满足 b > a")
                        xs = List(sampleCount) { i -> a + (b - a) * i / (sampleCount - 1) }
                        val height = 1.0 / (b - a)
                        xs.forEach { x ->
                            pdfs += if (x in a..b) height else 0.0
                            cdfs += ((x - a) / (b - a)).coerceIn(0.0, 1.0)
                        }
                        val variance = (b - a) * (b - a) / 12.0
                        summary = mapOf("mean" to (a + b) / 2.0, "variance" to variance, "std_dev" to kotlin.math.sqrt(variance), "median" to (a + b) / 2.0)
                    }
                    "exponential" -> {
                        val lambda = param("lambda", 0, 1.0)
                        if (!lambda.isFinite() || lambda <= 0.0) throw ScienceArgException("指数分布率参数 lambda 必须大于 0")
                        val hi = 6.0 / lambda
                        xs = List(sampleCount) { i -> hi * i / (sampleCount - 1) }
                        xs.forEach { x ->
                            pdfs += lambda * kotlin.math.exp(-lambda * x)
                            cdfs += 1.0 - kotlin.math.exp(-lambda * x)
                        }
                        summary = mapOf("mean" to 1.0 / lambda, "variance" to 1.0 / (lambda * lambda), "std_dev" to 1.0 / lambda, "median" to kotlin.math.ln(2.0) / lambda)
                    }
                    else -> throw ScienceArgException("不支持的连续分布类型：$family；支持 normal/uniform/exponential")
                }
                result = buildJsonObject {
                    put("kind", kind)
                    put("family", family)
                    put("polylines", polylineJson(listOf(
                        "PDF" to xs.zip(pdfs),
                        "CDF" to xs.zip(cdfs),
                    )))
                    put("summary", buildJsonObject { summary.forEach { (key, value) -> put(key, value) } })
                }
            }
            "statistics" -> {
                fun numbers(element: JsonElement?): List<Double> = (element as? JsonArray)?.mapNotNull { raw ->
                    (raw as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                }.orEmpty()
                val direct = numbers(args["values"])
                val fromSeries = (args["series"] as? JsonArray)?.flatMap { element ->
                    numbers((element as? JsonObject)?.get("values"))
                }.orEmpty()
                val samples = (if (direct.isNotEmpty()) direct else fromSeries).take(2000)
                if (samples.isEmpty()) throw ScienceArgException("statistics 需要非空有限 values 或 series")
                val n = samples.size
                val mean = samples.sum() / n
                val variance = if (n > 1) samples.sumOf { (it - mean) * (it - mean) } / (n - 1) else 0.0
                val std = kotlin.math.sqrt(variance.coerceAtLeast(0.0))
                val minValue = samples.min(); val maxValue = samples.max()
                val span = (maxValue - minValue).takeIf { it > 1e-12 } ?: 1.0
                val binCount = kotlin.math.ceil(kotlin.math.sqrt(n.toDouble())).toInt().coerceIn(4, 20)
                val counts = IntArray(binCount)
                samples.forEach { value ->
                    val idx = (((value - minValue) / span) * binCount).toInt().coerceIn(0, binCount - 1)
                    counts[idx]++
                }
                result = buildJsonObject {
                    put("kind", kind)
                    put("sample_count", n)
                    put("mean", mean)
                    put("std_dev", std)
                    put("min", minValue)
                    put("max", maxValue)
                    put("bins", buildJsonArray {
                        for (i in 0 until binCount) add(buildJsonObject {
                            put("from", minValue + span * i / binCount)
                            put("to", minValue + span * (i + 1) / binCount)
                            put("count", counts[i])
                        })
                    })
                }
            }
            "time_series" -> {
                fun numbers(element: JsonElement?): List<Double> = (element as? JsonArray)?.mapNotNull { raw ->
                    (raw as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
                }.orEmpty()
                val rawSeries = (args["series"] as? JsonArray)?.mapNotNull { element ->
                    val obj = element as? JsonObject ?: return@mapNotNull null
                    val name = obj.string("name")?.takeIf { it.isNotBlank() }?.take(128) ?: "序列"
                    val xs = numbers(obj["x"])
                    val ys = numbers(obj["values"])
                    if (xs.size != ys.size || xs.isEmpty()) throw ScienceArgException("time_series 每条序列 x/values 长度必须一致且非空")
                    Triple(name, xs.take(2000), ys.take(2000))
                }.orEmpty().take(6)
                val fallback = numbers(args["values"]).take(2000)
                val lines = if (rawSeries.isNotEmpty()) rawSeries else if (fallback.isNotEmpty()) listOf(Triple("序列", fallback.indices.map { it.toDouble() }, fallback)) else emptyList()
                if (lines.isEmpty()) throw ScienceArgException("time_series 需要 series 或 values")
                result = buildJsonObject {
                    put("kind", kind)
                    put("series", buildJsonArray {
                        lines.forEach { (name, xs, ys) ->
                            add(buildJsonObject {
                                put("name", name)
                                put("x", buildJsonArray { xs.forEach { add(JsonPrimitive(it)) } })
                                put("y", buildJsonArray { ys.forEach { add(JsonPrimitive(it)) } })
                            })
                        }
                    })
                }
            }
            else -> return respond("plot_sample", Rm4ScienceStatus.UNSUPPORTED, "不支持的绘图采样 kind：$kind；支持 function/implicit/contour/parametric/polar/vector_field/surface3d/statistics/distribution/time_series", displayLatex = displayLatex)
        }
        return respond(
            "plot_sample", Rm4ScienceStatus.APPROXIMATE, "本地确定性采样（kind=$kind；超出范围/非有限点按断点或跳过处理）",
            result = result, displayLatex = displayLatex, precision = "IEEE-754 double 采样",
            assumptions = listOf("采样分辨率有限，不能替代解析渐近线证明", "参数变量由 variables 提供；x/y/t/theta 为坐标变量"),
        )
    }
}
