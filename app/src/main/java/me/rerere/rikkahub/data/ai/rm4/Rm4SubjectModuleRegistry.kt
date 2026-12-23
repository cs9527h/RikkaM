package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 通用学科模块注册表：声明各学科可用的结构化计算操作与绘图/渲染类型，避免能力只服务于单一工科模板。 */
data class Rm4SubjectModuleDescriptor(
    val id: String,
    val title: String,
    val disciplines: List<String>,
    val operations: List<String>,
    val plotKinds: List<String>,
    val renderKinds: List<String>,
    val description: String,
)

object Rm4SubjectModuleRegistry {
    const val VERSION = "1.0"
    const val SUPPORTED_PLOT_KINDS = "function,implicit,parametric,polar,vector_field,contour,surface3d,statistics,distribution,time_series,geometry,phasor,matrix_transform"

    val modules: List<Rm4SubjectModuleDescriptor> = listOf(
        Rm4SubjectModuleDescriptor(
            id = "mathematics",
            title = "数学",
            disciplines = listOf("代数", "微积分", "线性代数", "概率统计", "几何"),
            operations = listOf(
                "evaluate_real", "evaluate_high_precision", "evaluate_complex",
                "matrix_determinant", "matrix_inverse", "matrix_transpose", "matrix_multiply", "solve_linear", "solve_equation",
                "symbolic_derivative", "symbolic_integral", "symbolic_simplify", "numerical_derivative", "partial_derivative",
                "numerical_integral", "adaptive_integral", "solve_ode",
                "describe", "normal_cdf", "linear_regression", "lagrange_interpolate", "plot_sample",
            ),
            plotKinds = listOf("function", "implicit", "parametric", "polar", "contour", "surface3d", "statistics", "distribution", "time_series", "geometry", "matrix_transform"),
            renderKinds = listOf("math", "table", "chemistry"),
            description = "通用代数、微积分、矩阵、统计与函数/隐式/参数曲线可视化",
        ),
        Rm4SubjectModuleDescriptor(
            id = "physics",
            title = "物理",
            disciplines = listOf("力学", "电磁学", "热学", "光学", "近代物理"),
            operations = listOf(
                "evaluate_real", "numerical_derivative", "partial_derivative", "numerical_integral", "adaptive_integral",
                "solve_ode", "convert_unit", "dimension_of", "check_dimensions", "resolve_variables", "simulate_projectile", "plot_sample",
            ),
            plotKinds = listOf("function", "parametric", "polar", "vector_field", "contour", "surface3d", "time_series", "geometry", "phasor", "matrix_transform"),
            renderKinds = listOf("math", "table", "science_calc", "circuit", "waveform", "simulator"),
            description = "量纲检查、运动/场可视化与通用物理模拟，不依赖预设学科模板",
        ),
        Rm4SubjectModuleDescriptor(
            id = "chemistry",
            title = "化学",
            disciplines = listOf("无机化学", "物理化学", "分析化学"),
            operations = listOf("evaluate_real", "evaluate_high_precision", "convert_unit", "resolve_variables", "plot_sample"),
            plotKinds = listOf("function", "statistics", "time_series"),
            renderKinds = listOf("chemistry", "math", "table", "science_calc"),
            description = "化学式上下标/离子电荷/反应箭头渲染、计量计算、平衡与动力学曲线",
        ),
        Rm4SubjectModuleDescriptor(
            id = "statistics",
            title = "统计与数据科学",
            disciplines = listOf("描述统计", "概率分布", "回归", "时间序列"),
            operations = listOf("evaluate_real", "describe", "normal_cdf", "linear_regression", "lagrange_interpolate", "plot_sample"),
            plotKinds = listOf("function", "statistics", "distribution", "time_series", "contour"),
            renderKinds = listOf("chart", "table", "science_calc"),
            description = "描述统计、回归插值、直方图与时间序列可视化",
        ),
        Rm4SubjectModuleDescriptor(
            id = "engineering",
            title = "工程与电路",
            disciplines = listOf("电路", "信号与系统", "控制", "电力电子"),
            operations = listOf(
                "evaluate_real", "matrix_determinant", "matrix_inverse", "matrix_multiply", "solve_linear",
                "numerical_derivative", "numerical_integral", "adaptive_integral", "solve_ode",
                "convert_unit", "dimension_of", "check_dimensions", "resolve_variables", "plot_sample",
            ),
            plotKinds = listOf("function", "parametric", "polar", "vector_field", "contour", "time_series", "geometry", "phasor", "matrix_transform"),
            renderKinds = listOf("math", "table", "science_calc", "circuit", "waveform"),
            description = "矩阵/微分方程/相量与通用工程图，不把非工科问题强制映射为电路模板",
        ),
    )

    fun toJsonArray(): JsonArray = JsonArray(modules.map { module ->
        JsonObject(linkedMapOf(
            "id" to JsonPrimitive(module.id),
            "title" to JsonPrimitive(module.title),
            "disciplines" to JsonArray(module.disciplines.map { JsonPrimitive(it) }),
            "operations" to JsonArray(module.operations.map { JsonPrimitive(it) }),
            "plot_kinds" to JsonArray(module.plotKinds.map { JsonPrimitive(it) }),
            "render_kinds" to JsonArray(module.renderKinds.map { JsonPrimitive(it) }),
            "description" to JsonPrimitive(module.description),
        ))
    })

    fun validate(operationNames: Collection<String>, knownPlotKinds: Collection<String>, knownRenderKinds: Collection<String>): List<String> {
        val errors = mutableListOf<String>()
        val ids = modules.map { it.id }
        if (ids.size != ids.toSet().size) errors += "学科模块 ID 重复"
        val ops = operationNames.toSet()
        val plots = knownPlotKinds.toSet()
        val renders = knownRenderKinds.toSet()
        modules.forEach { module ->
            if (module.operations.isEmpty()) errors += "学科模块缺少操作：${module.id}"
            module.operations.filterNot { it in ops }.forEach { errors += "学科模块 ${module.id} 引用未知操作 $it" }
            module.plotKinds.filterNot { it in plots }.forEach { errors += "学科模块 ${module.id} 引用未知绘图类型 $it" }
            module.renderKinds.filterNot { it in renders }.forEach { errors += "学科模块 ${module.id} 引用未知渲染类型 $it" }
        }
        return errors
    }
}
