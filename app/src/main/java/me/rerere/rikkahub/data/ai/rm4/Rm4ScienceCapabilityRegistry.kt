package me.rerere.rikkahub.data.ai.rm4

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 科学计算能力的正式声明状态：内置能力可用，可选后端/资源包未安装时不伪造为可用。 */
enum class Rm4CapabilityAvailability(val wireName: String) {
    BUILTIN("builtin"),
    BUILTIN_LIMITED("builtin_limited"),
    OPTIONAL_BACKEND("optional_backend"),
    NOT_INSTALLED("not_installed"),
}

data class Rm4ScienceCapabilityDescriptor(
    val id: String,
    val title: String,
    val availability: Rm4CapabilityAvailability,
    val operations: List<String>,
    val requiresResourcePack: Boolean = false,
    val description: String,
)

/**
 * RM4 科学计算能力注册表（协议版本 1.0）。
 * 所有 `capabilities` 响应和后续可选包/后端入口都从这里读取，避免多处硬编码状态不一致。
 */
object Rm4ScienceCapabilityRegistry {
    const val REGISTRY_VERSION = "1.0"

    val capabilities: List<Rm4ScienceCapabilityDescriptor> = listOf(
        Rm4ScienceCapabilityDescriptor(
            id = "real_evaluation",
            title = "实数表达式求值",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("evaluate_real", "describe", "normal_cdf", "linear_regression", "lagrange_interpolate"),
            description = "严格运算符优先级、定义域/除零错误与统计函数",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "high_precision_decimal128",
            title = "十进制高精度求值",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("evaluate_high_precision"),
            description = "BigDecimal DECIMAL128，仅支持有限算术与整数幂",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "complex_arithmetic",
            title = "复数运算",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("evaluate_complex"),
            description = "支持复数的实部、虚部、加减乘除、幂与常用函数",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "matrix_linear_algebra",
            title = "矩阵与线性方程组",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("matrix_determinant", "matrix_inverse", "matrix_transpose", "matrix_multiply", "solve_linear"),
            description = "列主元消元、残差校验与条件数估计",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "polynomial_symbolic",
            title = "符号微积分",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("symbolic_derivative", "symbolic_integral"),
            description = "内置初等符号微分（四则/幂/三角/指数对数/根式复合）与多项式符号积分；任意代数化简与通用符号积分未支持时如实返回 UNSUPPORTED",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "numerical_calculus",
            title = "数值微积分与 ODE",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("numerical_derivative", "partial_derivative", "numerical_integral", "adaptive_integral", "solve_ode"),
            description = "Richardson 导数、自适应 Simpson 积分与步长收敛检查",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "statistics",
            title = "统计与回归",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("describe", "normal_cdf", "linear_regression", "lagrange_interpolate"),
            description = "描述统计、正态分布、线性回归与拉格朗日插值",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "units_and_dimensions",
            title = "单位换算与七量纲分析",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("convert_unit", "dimension_of", "check_dimensions"),
            description = "SI 七基本量纲、复合单位与温度仿射换算",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "function_plot_sampling",
            title = "科学绘图采样",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("plot_sample"),
            description = "函数、隐函数/等值线、参数方程、极坐标、向量场、3D、统计直方图与时间序列采样",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "interactive_science_blocks",
            title = "交互式科学计算组件",
            availability = Rm4CapabilityAvailability.BUILTIN,
            operations = listOf("simulate_projectile", "plot_sample"),
            description = "动态组件经结构化协议执行并回填结果",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "arbitrary_symbolic_algebra",
            title = "任意符号代数后端（可选包）",
            availability = Rm4CapabilityAvailability.NOT_INSTALLED,
            operations = emptyList(),
            requiresResourcePack = true,
            description = "需要单独安装并校验可选计算后端，当前未安装",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "computer_algebra_optional_backend",
            title = "CAS 可选后端",
            availability = Rm4CapabilityAvailability.NOT_INSTALLED,
            operations = emptyList(),
            requiresResourcePack = true,
            description = "预留可选 CAS 后端接口，未安装时不伪造能力",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "large_professional_resource_pack",
            title = "专业计算资源包",
            availability = Rm4CapabilityAvailability.NOT_INSTALLED,
            operations = emptyList(),
            requiresResourcePack = true,
            description = "大型专业资源包不进入基础 APK，需按需下载",
        ),
        Rm4ScienceCapabilityDescriptor(
            id = "optional_insight_ocr_wasm",
            title = "离线 OCR WASM 资源",
            availability = Rm4CapabilityAvailability.NOT_INSTALLED,
            operations = emptyList(),
            requiresResourcePack = true,
            description = "由 OCR 资源包管理器单独安装，不改变科学计算 APK 体积",
        ),
    )

    /** 可选能力包允许声明的能力 ID 与其可提供的操作白名单；包不能越权声明未支持的操作。 */
    val optionalPackCapabilityOperations: Map<String, List<String>> = mapOf(
        "arbitrary_symbolic_algebra" to listOf("symbolic_simplify"),
        "computer_algebra_optional_backend" to listOf("symbolic_simplify"),
    )

    private val byId: Map<String, Rm4ScienceCapabilityDescriptor> = capabilities.associateBy { it.id }

    fun descriptor(id: String): Rm4ScienceCapabilityDescriptor? = byId[id]

    fun resolvedCapabilities(installedCapabilityIds: Set<String> = emptySet()): List<Rm4ScienceCapabilityDescriptor> =
        capabilities.map { capability ->
            val optionalOps = optionalPackCapabilityOperations[capability.id]
            if (optionalOps != null && capability.id in installedCapabilityIds) {
                capability.copy(
                    availability = Rm4CapabilityAvailability.OPTIONAL_BACKEND,
                    operations = optionalOps,
                    description = "已安装并通过完整性校验的声明式可选能力包（不执行包内代码）",
                )
            } else {
                capability
            }
        }

    fun isAvailable(id: String, installedCapabilityIds: Set<String> = emptySet()): Boolean {
        val state = resolvedCapabilities(installedCapabilityIds).firstOrNull { it.id == id }?.availability ?: return false
        return state == Rm4CapabilityAvailability.BUILTIN ||
            state == Rm4CapabilityAvailability.BUILTIN_LIMITED ||
            state == Rm4CapabilityAvailability.OPTIONAL_BACKEND
    }

    fun toJsonArray(installedCapabilityIds: Set<String> = emptySet()): JsonArray =
        JsonArray(resolvedCapabilities(installedCapabilityIds).map { capability ->
            JsonObject(linkedMapOf(
                "id" to JsonPrimitive(capability.id),
                "title" to JsonPrimitive(capability.title),
                "state" to JsonPrimitive(capability.availability.wireName),
                "requires_resource_pack" to JsonPrimitive(capability.requiresResourcePack),
                "operations" to JsonArray(capability.operations.map { JsonPrimitive(it) }),
                "description" to JsonPrimitive(capability.description),
            ))
        })

    /** 所有已声明能力引用的操作必须在协议操作表中存在，未安装后端不得伪造操作。 */
    fun validate(
        operationNames: Collection<String>,
        installedCapabilityIds: Set<String> = emptySet(),
    ): List<String> {
        val errors = mutableListOf<String>()
        val resolved = resolvedCapabilities(installedCapabilityIds)
        val ids = resolved.map { it.id }
        if (ids.size != ids.toSet().size) errors += "能力 ID 重复"
        for (capability in resolved) {
            when (capability.availability) {
                Rm4CapabilityAvailability.BUILTIN, Rm4CapabilityAvailability.BUILTIN_LIMITED -> {
                    if (capability.operations.isEmpty()) errors += "${capability.id} 标为可用但未声明操作"
                    for (op in capability.operations) {
                        if (op !in operationNames) errors += "${capability.id} 引用了未知操作 $op"
                    }
                    if (capability.requiresResourcePack) errors += "${capability.id} 需要资源包不应标为内置可用"
                }
                Rm4CapabilityAvailability.OPTIONAL_BACKEND -> {
                    if (!capability.requiresResourcePack) errors += "${capability.id} 可选后端必须声明依赖资源包"
                    if (capability.operations.isEmpty()) errors += "${capability.id} 可选后端已激活但未声明操作"
                    for (op in capability.operations) {
                        if (op !in operationNames) errors += "${capability.id} 引用了未知操作 $op"
                    }
                    if (capability.id !in installedCapabilityIds) errors += "${capability.id} 未安装却标为可选后端可用"
                }
                Rm4CapabilityAvailability.NOT_INSTALLED -> {
                    if (capability.operations.isNotEmpty()) errors += "${capability.id} 未安装却声明了可执行操作"
                }
            }
        }
        return errors
    }
}
