package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.rm4.Rm4ScienceOperations

/**
 * RM4 P0 通用科学计算生产入口：
 * 主模型通过结构化操作调用本地确定性引擎（不执行模型生成代码），
 * display_latex 仅作为展示层字段回传，实际求值只使用 expression/结构化参数。
 */
internal fun buildScienceComputeTool(): Tool = Tool(
    name = "science_compute",
    description = """
        Deterministic local science engine. Call this for arithmetic, high-precision decimals, complex numbers,
        matrices/linear systems, polynomials, equations, derivatives/partial derivatives/integrals, ODEs,
        statistics/probability/regression/interpolation, unit conversion/dimensional checks, dependency graphs,
        scientific plot sampling, and projectile simulation. ALWAYS put machine-evaluable expressions in
        `expression`/`left`/`right` (plain math like `U/R`, `sin(x)`, `x^2-5*x+6`), NOT LaTeX.
        For normal_cdf: pass `x` as the evaluation point and optional `mean` (alias mu) and `sigma` (positive standard deviation,
        alias std/sd/std_dev); default is the standard normal N(0,1), e.g. {"operation":"normal_cdf","x":115,"mean":100,"sigma":15}.
        For plot_sample function: always use `x` as the horizontal variable (e.g. `x/R`, not `U/R` with undeclared U); declare every other variable in `variables`.
        Use `display_latex` only for the human-readable formula to echo back. Read the returned `status` and
        `meta`: VERIFIED means runtime checked (e.g. residual/substitution), COMPUTED means a deterministic
        computation that is not independently verified, APPROXIMATE means numerical with error estimate,
        UNSUPPORTED/ERROR must be reported honestly instead of inventing a value. Start with version "1.0".
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("version", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { add(Rm4ScienceOperations.PROTOCOL_VERSION) })
                    put("description", "Science operation protocol version, must be 1.0.")
                })
                put("operation", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { Rm4ScienceOperations.operationNames.forEach { add(it) } })
                    put("description", "Operation to execute.")
                })
                put("display_latex", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional display-only LaTeX formula. NEVER evaluated; put the computable form in expression.")
                })
                put("expression", buildJsonObject {
                    put("type", "string")
                    put("description", "Structured plain-math expression, e.g. 'U/R', 'x^2-5*x+6', 'x^2+y^2-1'. Variables are case-insensitive.")
                })
                put("expression2", buildJsonObject {
                    put("type", "string")
                    put("description", "Second expression for parametric y(t) or vector field v(x,y).")
                })
                put("expressions", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                    put("description", "Alternative expression list for parametric [x_expr, y_expr].")
                })
                put("variable", buildJsonObject {
                    put("type", "string")
                    put("description", "Primary variable name, default x. For ODE the variables are t and y.")
                })
                put("variables", buildJsonObject {
                    put("type", "object")
                    put("description", "Variable values as a JSON object, e.g. {\"U\":12,\"R\":4}. For high precision values may be decimal strings.")
                })
                put("matrix", buildJsonObject {
                    put("type", "array")
                    put("description", "2D numeric matrix, e.g. [[2,1],[1,3]] (max 64x64).")
                    put("items", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "number") }) })
                })
                put("matrix_b", buildJsonObject {
                    put("type", "array")
                    put("description", "Second 2D numeric matrix for matrix_multiply.")
                    put("items", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "number") }) })
                })
                put("rhs", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "number") })
                    put("description", "Right-hand side vector b for solve_linear A*x=b.")
                })
                put("left", buildJsonObject { put("type", "string"); put("description", "Left side of equation for solve_equation.") })
                put("right", buildJsonObject { put("type", "string"); put("description", "Right side of equation, default 0.") })
                put("at", buildJsonObject { put("type", "number"); put("description", "Evaluation point for derivative/partial_derivative.") })
                put("a", buildJsonObject { put("type", "number"); put("description", "Lower integration limit.") })
                put("b", buildJsonObject { put("type", "number"); put("description", "Upper integration limit.") })
                put("tolerance", buildJsonObject { put("type", "number"); put("description", "Adaptive integral absolute tolerance, default 1e-7.") })
                put("max_depth", buildJsonObject { put("type", "integer"); put("description", "Adaptive integral max recursion depth, default 12.") })
                put("intervals", buildJsonObject { put("type", "integer"); put("description", "Composite Simpson intervals, default 1000.") })
                put("steps", buildJsonObject { put("type", "integer"); put("description", "ODE RK4 steps, default 200 (capped 1..1000).") })
                put("t0", buildJsonObject { put("type", "number"); put("description", "ODE initial t.") })
                put("y0", buildJsonObject { put("type", "number"); put("description", "ODE initial y.") })
                put("t1", buildJsonObject { put("type", "number"); put("description", "ODE final t (> t0).") })
                put("values", buildJsonObject {
                    put("type", "array"); put("items", buildJsonObject { put("type", "number") })
                    put("description", "Sample values for describe; non-finite values are rejected.")
                })
                put("xs", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "number") }); put("description", "X values for regression/interpolation.") })
                put("ys", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "number") }); put("description", "Y values for regression/interpolation.") })
                put("points", buildJsonObject {
                    put("type", "array")
                    put("description", "Interpolation points [{x,y}, ...].")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("x", buildJsonObject { put("type", "number") })
                            put("y", buildJsonObject { put("type", "number") })
                        })
                    })
                })
                put("x", buildJsonObject { put("type", "number"); put("description", "Evaluation point x for normal_cdf (standard normal CDF by default; also accepts value/z aliases) or lagrange_interpolate.") })
                put("mean", buildJsonObject { put("type", "number"); put("description", "Optional normal_cdf mean mu, default 0 (alias mu).") })
                put("sigma", buildJsonObject { put("type", "number"); put("description", "Optional normal_cdf standard deviation sigma > 0, default 1 (aliases std/sd/std_dev).") })
                put("value", buildJsonObject { put("type", "number"); put("description", "Numeric value for convert_unit.") })
                put("from_unit", buildJsonObject { put("type", "string"); put("description", "Source unit expression, e.g. km/h, degC, kPa.") })
                put("to_unit", buildJsonObject { put("type", "string"); put("description", "Target unit expression.") })
                put("unit", buildJsonObject { put("type", "string"); put("description", "Unit expression for dimension_of.") })
                put("unit_variables", buildJsonObject {
                    put("type", "object")
                    put("description", "Map variable names to unit expressions for check_dimensions, e.g. {\"m\":\"kg\",\"a\":\"m/s^2\"}.")
                })
                put("target_unit", buildJsonObject { put("type", "string"); put("description", "Optional expected result unit for check_dimensions.") })
                put("dependencies", buildJsonObject {
                    put("type", "object")
                    put("description", "Derived variables for resolve_variables, e.g. {\"b\":\"2*a\",\"c\":\"b+1\"}.")
                })
                put("kind", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        listOf("function", "implicit", "contour", "parametric", "polar", "vector_field", "surface3d").forEach { add(it) }
                    })
                    put("description", "Plot sampling mode for plot_sample, default function.")
                })
                listOf("x_min", "x_max", "y_min", "y_max", "t_min", "t_max", "theta_min", "theta_max", "level").forEach { name ->
                    put(name, buildJsonObject { put("type", "number"); put("description", "Plot sampling parameter $name.") })
                }
                put("count", buildJsonObject { put("type", "integer"); put("description", "Plot point count (capped 8..600).") })
                put("grid", buildJsonObject { put("type", "integer"); put("description", "Plot grid resolution for implicit/contour/vector_field/surface3d (capped 6..60).") })
                put("v0", buildJsonObject { put("type", "number"); put("description", "Projectile initial speed for simulate_projectile.") })
                put("angle_deg", buildJsonObject { put("type", "number"); put("description", "Projectile launch angle in degrees 0..90.") })
                put("gravity", buildJsonObject { put("type", "number"); put("description", "Projectile gravity, default 9.8.") })
            },
            required = listOf("version", "operation"),
        )
    },
    execute = execute@{ args ->
        val obj = args as? JsonObject ?: return@execute listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("ok", false)
                    put("status", "ERROR")
                    put("message", "science_compute arguments must be a JSON object")
                }.toString()
            )
        )
        listOf(UIMessagePart.Text(Rm4ScienceOperations.execute(obj).toString()))
    },
)
