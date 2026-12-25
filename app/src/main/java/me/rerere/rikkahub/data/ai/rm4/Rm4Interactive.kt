package me.rerere.rikkahub.data.ai.rm4

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.StringReader
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 对模型生成的 SVG 做保守白名单清洗：只允许静态矢量图元素与安全属性，
 * 拒绝脚本、事件属性、外部资源、foreignObject、动画、样式表与 DOCTYPE/实体。
 * 返回 null 表示该 SVG 不安全或无法解析，调用方应显示降级文本而不是渲染。
 */
object Rm4SvgSanitizer {
    const val MAX_SVG_CHARS = 64 * 1024

    private val ALLOWED_TAGS = setOf(
        "svg", "g", "path", "rect", "circle", "ellipse", "line", "polyline", "polygon",
        "text", "tspan", "defs", "lineargradient", "radialgradient", "stop", "clippath", "title", "desc",
    )

    private val ALLOWED_ATTRS = setOf(
        "xmlns", "xmlns:xlink", "version", "viewbox", "width", "height", "preserveaspectratio",
        "fill", "fill-opacity", "fill-rule", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin",
        "stroke-dasharray", "stroke-dashoffset", "stroke-miterlimit", "stroke-opacity", "opacity",
        "transform", "id", "class", "clip-path", "clip-rule",
        "d", "x", "y", "x1", "y1", "x2", "y2", "cx", "cy", "r", "rx", "ry", "points", "dx", "dy",
        "font-size", "font-family", "font-weight", "font-style", "text-anchor", "dominant-baseline",
        "letter-spacing", "offset", "stop-color", "stop-opacity", "gradientunits", "gradienttransform",
    )

    // Limit nesting before DOM creation. Android's DOM reader may itself recurse.
    private fun withinXmlBudget(input: String): Boolean {
        var depth = 0
        var elements = 0
        var cursor = 0
        while (cursor < input.length) {
            val start = input.indexOf('<', cursor)
            if (start < 0) break
            val terminator = when {
                input.startsWith("<!--", start) -> "-->"
                input.startsWith("<![CDATA[", start) -> "]]>"
                input.startsWith("<?", start) -> "?>"
                input.startsWith("<!", start) -> return false
                else -> null
            }
            if (terminator != null) {
                val end = input.indexOf(terminator, start + 2)
                if (end < 0) return false
                cursor = end + terminator.length
                continue
            }
            var quote: Char? = null
            var end = start + 1
            while (end < input.length) {
                val ch = input[end]
                if (quote != null) {
                    if (ch == quote) quote = null
                } else if (ch == '"' || ch == '\'') quote = ch
                else if (ch == '>') break
                end++
            }
            if (end == input.length) return false
            if (input.startsWith("</", start)) {
                if (--depth < 0) return false
            } else {
                if (++elements > 1024 || depth >= 32) return false
                if (input[end - 1] != '/') depth++
            }
            cursor = end + 1
        }
        return depth == 0
    }

    fun sanitize(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty() || input.length > MAX_SVG_CHARS) return null
        val lower = input.lowercase()
        if ("<!doctype" in lower || "<!entity" in lower || !withinXmlBudget(input)) return null

        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setExpandEntityReferences(false)
                // Android does not implement every Xerces feature. The lexical gate
                // above rejects DTDs, and the resolver below denies all external input.
                fun deny(feature: String, value: Boolean) {
                    try {
                        setFeature(feature, value)
                    } catch (_: javax.xml.parsers.ParserConfigurationException) {
                        // Optional defense in depth on platform parsers.
                    }
                }
                deny("http://apache.org/xml/features/disallow-doctype-decl", true)
                deny("http://xml.org/sax/features/external-general-entities", false)
                deny("http://xml.org/sax/features/external-parameter-entities", false)
                deny("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            val source = org.xml.sax.InputSource(StringReader(input))
            val builder = factory.newDocumentBuilder()
            builder.setEntityResolver { _, _ -> throw org.xml.sax.SAXException("External entity denied") }
            val parsed = builder.parse(source)
            val root = parsed.documentElement ?: return null
            if (tagName(root) != "svg") return null

            val clean = builder.newDocument()
            val cleanRoot = copyElement(parsed, clean, root) ?: return null
            clean.appendChild(cleanRoot)

            val transformer = TransformerFactory.newInstance().newTransformer().apply {
                setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
                setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            }
            val writer = StringWriter()
            transformer.transform(DOMSource(clean), StreamResult(writer))
            writer.toString().takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun tagName(element: Element): String {
        val name = element.localName ?: element.tagName ?: ""
        return name.substringAfter(':').lowercase()
    }

    private fun copyElement(sourceDoc: Document, targetDoc: Document, source: Element): Element? {
        val name = tagName(source)
        if (name !in ALLOWED_TAGS) return null
        val canonicalName = when (name) {
            "lineargradient" -> "linearGradient"
            "radialgradient" -> "radialGradient"
            "clippath" -> "clipPath"
            else -> name
        }
        val target = targetDoc.createElementNS("http://www.w3.org/2000/svg", canonicalName)
        val attributes = source.attributes
        for (index in 0 until attributes.length) {
            val attr = attributes.item(index)
            val attrName = (attr.localName ?: attr.nodeName).lowercase()
            val rawAttrName = attr.nodeName.lowercase()
            if (rawAttrName.startsWith("on") || attrName.startsWith("on")) return null
            val value = attr.nodeValue ?: ""
            if (rawAttrName == "xmlns" || rawAttrName.startsWith("xmlns:")) {
                // 命名空间声明本身包含 http://，但只接受 SVG / XLink 两个固定命名空间。
                if (value != "http://www.w3.org/2000/svg" && value != "http://www.w3.org/1999/xlink") return null
                target.setAttributeNS("http://www.w3.org/2000/xmlns/", attr.nodeName, value)
                continue
            }
            if (attrName !in ALLOWED_ATTRS && rawAttrName !in ALLOWED_ATTRS) return null
            if (!safeAttributeValue(value)) return null
            target.setAttribute(attr.nodeName, value)
        }
        val children = source.childNodes
        for (index in 0 until children.length) {
            when (val child = children.item(index)) {
                is Element -> {
                    val copied = copyElement(sourceDoc, targetDoc, child) ?: return null
                    target.appendChild(copied)
                }
                else -> {
                    if (child.nodeType == Node.TEXT_NODE || child.nodeType == Node.CDATA_SECTION_NODE) {
                        val text = child.nodeValue ?: ""
                        if (text.contains("<") || text.contains(">")) return null
                        target.appendChild(targetDoc.createTextNode(text))
                    } else if (child.nodeType == Node.COMMENT_NODE) {
                        // 丢弃注释，避免携带条件注释等历史解析技巧。
                    }
                }
            }
        }
        return target
    }

    private fun safeAttributeValue(value: String): Boolean {
        val lower = value.lowercase()
        if ("javascript:" in lower || "vbscript:" in lower || "data:" in lower || "http:" in lower || "https:" in lower) return false
        if ("expression(" in lower || "@import" in lower || "<" in lower || ">" in lower) return false
        if ("url(" in lower) {
            val match = Regex("url\\(\\s*#?([A-Za-z0-9_-]+)\\s*\\)").find(lower) ?: return false
            if (lower.replace(match.value, "").contains("url(")) return false
            val ref = match.groupValues[1]
            // 仅允许引用当前文档的 id，且原值必须明确以 # 开头。
            if (!Regex("url\\(\\s*#").containsMatchIn(lower)) return false
            if (!Regex("^[A-Za-z0-9_-]+$").matches(ref)) return false
        }
        return true
    }
}

/** 电路拓扑的确定性相量计算与波形采样（不调用任何付费模型）。 */
enum class Rm4CircuitTopology(val wireName: String) {
    SERIES_R("series_r"),
    SERIES_RL("series_rl"),
    SERIES_RC("series_rc"),
    SERIES_RLC("series_rlc"),
    PARALLEL_RLC("parallel_rlc");

    companion object {
        fun from(raw: String): Rm4CircuitTopology? = entries.firstOrNull {
            it.wireName == raw.trim().lowercase().replace('-', '_')
        }
    }
}

data class Rm4CircuitParams(
    val resistance: Double = 100.0,
    val inductanceH: Double = 0.1,
    val capacitanceF: Double = 10e-6,
    val voltageRms: Double = 10.0,
    val frequencyHz: Double = 50.0,
) {
    companion object {
        /** 从 UI 约定参数读取：R(Ω)、L(mH)、C(µF)、V(V)、f(Hz)；缺省或越界回落到默认值。 */
        fun fromMap(values: Map<String, Double>): Rm4CircuitParams {
            fun value(key: String, fallback: Double, min: Double, max: Double): Double {
                val raw = values[key] ?: fallback
                if (!raw.isFinite()) return fallback
                return raw.coerceIn(min, max)
            }
            return Rm4CircuitParams(
                resistance = value("R", 100.0, 1.0, 10_000.0),
                inductanceH = value("L", 100.0, 0.0, 10_000.0) / 1000.0,
                capacitanceF = value("C", 10.0, 0.01, 10_000.0) * 1e-6,
                voltageRms = value("V", 10.0, 0.1, 1_000.0),
                frequencyHz = value("f", 50.0, 1.0, 10_000.0),
            )
        }
    }
}

data class Rm4CircuitResult(
    val resistance: Double,
    val reactance: Double,
    val impedance: Double,
    val currentRms: Double,
    val phaseDeg: Double,
    val resonantHz: Double?,
    val samplesV: List<Double>,
    val samplesI: List<Double>,
)

object Rm4CircuitEngine {
    fun evaluate(topology: Rm4CircuitTopology, input: Rm4CircuitParams, points: Int = 120): Rm4CircuitResult {
        val r = input.resistance.coerceAtLeast(1e-6)
        val l = input.inductanceH.coerceAtLeast(0.0)
        val c = input.capacitanceF.coerceAtLeast(0.0)
        val v = input.voltageRms.coerceAtLeast(0.0)
        val f = input.frequencyHz.coerceAtLeast(1e-3)
        val omega = 2.0 * Math.PI * f
        val xl = omega * l
        val xc = if (c > 0.0) 1.0 / (omega * c) else 0.0
        val resonant = if (l > 0.0 && c > 0.0) 1.0 / (2.0 * Math.PI * sqrt(l * c)) else null

        return when (topology) {
            Rm4CircuitTopology.SERIES_R -> {
                val z = r
                val current = v / z
                build(r, 0.0, z, current, 0.0, null, v, current, points, f, series = true)
            }
            Rm4CircuitTopology.SERIES_RL -> {
                val x = xl
                val z = hypot(r, x)
                val current = v / z
                build(r, x, z, current, Math.toDegrees(atan2(x, r)), resonant, v, current, points, f, series = true)
            }
            Rm4CircuitTopology.SERIES_RC -> {
                val x = -xc
                val z = hypot(r, x)
                val current = v / z
                build(r, x, z, current, Math.toDegrees(atan2(x, r)), resonant, v, current, points, f, series = true)
            }
            Rm4CircuitTopology.SERIES_RLC -> {
                val x = xl - xc
                val z = hypot(r, x)
                val current = v / z
                build(r, x, z, current, Math.toDegrees(atan2(x, r)), resonant, v, current, points, f, series = true)
            }
            Rm4CircuitTopology.PARALLEL_RLC -> {
                val conductance = 1.0 / r
                val susceptance = omega * c - if (l > 0.0) 1.0 / xl else 0.0
                val admittance = hypot(conductance, susceptance)
                val z = 1.0 / admittance
                val current = v * admittance
                // 并联时电流超前电压的角度为正。
                val phase = Math.toDegrees(atan2(susceptance, conductance))
                // 并联网络的等效串联阻抗实部/虚部：Z = 1/(G+jB) = (G-jB)/|Y|²，保证 hypot(R_eq, X_eq) == Z。
                val denom = admittance * admittance
                val equivalentResistance = conductance / denom
                val equivalentReactance = -susceptance / denom
                build(equivalentResistance, equivalentReactance, z, current, phase, resonant, v, current, points, f, series = false)
            }
        }
    }

    private fun build(
        r: Double,
        x: Double,
        z: Double,
        currentRms: Double,
        phaseDeg: Double,
        resonantHz: Double?,
        voltageRms: Double,
        current: Double,
        points: Int,
        frequencyHz: Double,
        series: Boolean,
    ): Rm4CircuitResult {
        val count = points.coerceIn(24, 400)
        val vPeak = voltageRms * sqrt(2.0)
        val iPeak = current * sqrt(2.0)
        val phaseRad = Math.toRadians(phaseDeg)
        val samplesV = ArrayList<Double>(count)
        val samplesI = ArrayList<Double>(count)
        for (index in 0 until count) {
            val t = (index.toDouble() / (count - 1)) * 2.0 / frequencyHz
            val angle = 2.0 * Math.PI * frequencyHz * t
            samplesV += vPeak * sin(angle)
            samplesI += if (series) iPeak * sin(angle - phaseRad) else iPeak * sin(angle + phaseRad)
        }
        return Rm4CircuitResult(r, x, z, current, phaseDeg, resonantHz, samplesV, samplesI)
    }
}

/** 电力电子/信号基础波形生成器。 */
enum class Rm4SignalKind(val wireName: String) {
    SINE("sine"),
    SQUARE("square"),
    TRIANGLE("triangle"),
    PWM("pwm");

    companion object {
        fun from(raw: String): Rm4SignalKind? = entries.firstOrNull {
            it.wireName == raw.trim().lowercase().replace('-', '_')
        }
    }
}

data class Rm4WaveParams(
    val amplitude: Double = 1.0,
    val frequencyHz: Double = 1.0,
    val duty: Double = 0.5,
    val phaseDeg: Double = 0.0,
) {
    fun normalized(): Rm4WaveParams = copy(
        amplitude = if (amplitude.isFinite()) amplitude.coerceIn(-100.0, 100.0) else 1.0,
        frequencyHz = if (frequencyHz.isFinite()) frequencyHz.coerceIn(0.01, 1000.0) else 1.0,
        duty = if (duty.isFinite()) duty.coerceIn(0.01, 0.99) else 0.5,
        phaseDeg = if (phaseDeg.isFinite()) phaseDeg.coerceIn(-360.0, 360.0) else 0.0,
    )
}

data class Rm4WaveResult(
    val samples: List<Double>,
    val peak: Double,
    val rms: Double,
    val periodSeconds: Double,
)

object Rm4WaveformEngine {
    fun generate(kind: Rm4SignalKind, rawParams: Rm4WaveParams, cycles: Int = 2, points: Int = 160): Rm4WaveResult {
        val p = rawParams.normalized()
        val count = points.coerceIn(32, 400)
        val total = cycles.coerceIn(1, 4)
        val phase = p.phaseDeg / 360.0
        val samples = ArrayList<Double>(count + 1)
        for (index in 0..count) {
            val x = index.toDouble() / count * total + phase
            val frac = x - floor(x)
            val wave = when (kind) {
                Rm4SignalKind.SINE -> sin(2.0 * Math.PI * x)
                Rm4SignalKind.SQUARE -> if (frac < 0.5) 1.0 else -1.0
                Rm4SignalKind.TRIANGLE -> 4.0 * abs(frac - 0.5) - 1.0
                Rm4SignalKind.PWM -> if (frac < p.duty) 1.0 else -1.0
            }
            samples += p.amplitude * wave
        }
        val peak = abs(p.amplitude)
        val rms = when (kind) {
            Rm4SignalKind.SINE -> peak / sqrt(2.0)
            Rm4SignalKind.SQUARE, Rm4SignalKind.PWM -> peak
            Rm4SignalKind.TRIANGLE -> peak / sqrt(3.0)
        }
        return Rm4WaveResult(samples, peak, rms, 1.0 / p.frequencyHz)
    }
}

/** 学习模拟器的确定性物理/电路计算。 */
data class Rm4ProjectileResult(
    val range: Double,
    val maxHeight: Double,
    val flightTime: Double,
    val trajectory: List<Pair<Double, Double>>,
)

data class Rm4OhmResult(
    val current: Double,
    val power: Double,
)

object Rm4SimulatorEngine {
    fun projectile(v0: Double, angleDeg: Double, gravity: Double): Rm4ProjectileResult {
        val speed = v0.coerceIn(0.1, 500.0)
        val g = gravity.coerceIn(0.1, 100.0)
        val angle = Math.toRadians(angleDeg.coerceIn(0.0, 90.0))
        val vx = speed * cos(angle)
        val vy = speed * sin(angle)
        val flight = 2.0 * vy / g
        val range = vx * flight
        val maxHeight = vy * vy / (2.0 * g)
        val points = (0..60).map { index ->
            val t = flight * index / 60.0
            (vx * t) to (vy * t - 0.5 * g * t * t)
        }
        return Rm4ProjectileResult(range, maxHeight, flight, points)
    }

    fun ohm(voltage: Double, resistance: Double): Rm4OhmResult {
        val v = voltage.coerceIn(0.0, 10_000.0)
        val r = resistance.coerceIn(0.001, 1_000_000.0)
        val current = v / r
        return Rm4OhmResult(current, current * current * r)
    }

    /** 简单二次函数学习模拟器的统一采样，避免为图表调用付费生图。 */
    fun quadratic(a: Double, b: Double, c: Double, xMin: Double = -10.0, xMax: Double = 10.0, points: Int = 80): List<Pair<Double, Double>> {
        val minX = xMin.takeIf { it.isFinite() } ?: -10.0
        val maxX = xMax.takeIf { it.isFinite() && it > minX } ?: (minX + 20.0)
        val count = points.coerceIn(16, 400)
        val safeA = if (a.isFinite()) a else 1.0
        val safeB = if (b.isFinite()) b else 0.0
        val safeC = if (c.isFinite()) c else 0.0
        return (0..count).map { index ->
            val x = minX + (maxX - minX) * index / count
            x to (safeA * x * x + safeB * x + safeC)
        }
    }
}
/** 电力电子直流变换器拓扑：基础非隔离与正激/反激/半桥/全桥隔离拓扑（理想 CCM 稳态模型）。 */
enum class Rm4PowerTopology(val wireName: String) {
    BUCK("buck"),
    BOOST("boost"),
    BUCK_BOOST("buck_boost"),
    FORWARD("forward"),
    FLYBACK("flyback"),
    HALF_BRIDGE("half_bridge"),
    FULL_BRIDGE("full_bridge");

    companion object {
        fun from(raw: String): Rm4PowerTopology? = entries.firstOrNull {
            it.wireName == raw.trim().lowercase().replace('-', '_')
        }
    }
}

data class Rm4PowerParams(
    val inputVoltage: Double = 12.0,
    /** 占空比 0.05..0.95 */
    val duty: Double = 0.5,
    val loadOhm: Double = 10.0,
    val inductanceH: Double = 100e-6,
    val capacitanceF: Double = 100e-6,
    val switchingHz: Double = 50_000.0,
    /** 隔离变压器副边/原边匝比 Ns/Np；非隔离拓扑忽略。 */
    val turnsRatio: Double = 1.0,
) {
    companion object {
        /** UI 参数：Vin(V)、D、R(Ω)、L(mH)、C(µF)、f(kHz)。越界或非数值回落到安全默认值。 */
        fun fromMap(values: Map<String, Double>): Rm4PowerParams {
            fun read(key: String, fallback: Double, min: Double, max: Double): Double {
                val raw = values[key] ?: fallback
                if (!raw.isFinite()) return fallback
                return raw.coerceIn(min, max)
            }
            return Rm4PowerParams(
                inputVoltage = read("Vin", 12.0, 0.1, 1_000.0),
                duty = read("D", 0.5, 0.05, 0.95),
                loadOhm = read("R", 10.0, 0.1, 100_000.0),
                inductanceH = read("L", 0.1, 0.001, 1_000.0) / 1000.0,
                capacitanceF = read("C", 100.0, 0.01, 100_000.0) * 1e-6,
                switchingHz = read("f", 50.0, 0.1, 2_000.0) * 1000.0,
                turnsRatio = read("n", 1.0, 0.1, 10.0),
            )
        }
    }
}

data class Rm4PowerResult(
    val inputVoltage: Double,
    val outputVoltage: Double,
    val outputCurrent: Double,
    val inductorCurrentAvg: Double,
    val inductorRipplePp: Double,
    val outputVoltageRipplePp: Double,
    val duty: Double,
    val ccm: Boolean,
    val samplesInductorCurrent: List<Double>,
    val samplesOutputVoltage: List<Double>,
    val samplesSwitchNode: List<Double>,
    val stages: List<Rm4PowerStage> = emptyList(),
)

data class Rm4PowerStage(
    val phase: String,
    val currentPath: String,
    val durationFraction: Double,
)

/**
 * 拓扑原理图元数据：供 UI 绘制与单测共同校验，避免“计算是桥式、图却画成单管”的偏差。
 * 开关编号约定：半桥 S1（上管）/S2（下管）；全桥左桥臂 S1/S2、右桥臂 S3/S4。
 */
data class Rm4PowerSchematic(
    val topology: Rm4PowerTopology,
    val primarySwitches: List<String>,
    val transformer: Boolean,
    val resetWinding: Boolean,
    val splitCapacitorDivider: Boolean,
    val secondaryDiodes: Int,
    val outputInductor: Boolean,
    val inputInductor: Boolean,
    val note: String,
)

object Rm4PowerConverterEngine {
    /** 各拓扑的最大占空比：桥式/正激（1:1 复位）限制在 0.45 防止直通与磁饱和。 */
    fun maxDuty(topology: Rm4PowerTopology): Double = when (topology) {
        Rm4PowerTopology.HALF_BRIDGE,
        Rm4PowerTopology.FULL_BRIDGE,
        Rm4PowerTopology.FORWARD,
        -> 0.45
        Rm4PowerTopology.FLYBACK -> 0.80
        else -> 0.95
    }

    fun schematic(topology: Rm4PowerTopology): Rm4PowerSchematic = when (topology) {
        Rm4PowerTopology.BUCK -> Rm4PowerSchematic(
            topology = topology,
            primarySwitches = listOf("S"),
            transformer = false,
            resetWinding = false,
            splitCapacitorDivider = false,
            secondaryDiodes = 1,
            outputInductor = true,
            inputInductor = false,
            note = "单管 + 续流二极管 + 输出 LC",
        )
        Rm4PowerTopology.BOOST -> Rm4PowerSchematic(
            topology = topology,
            primarySwitches = listOf("S"),
            transformer = false,
            resetWinding = false,
            splitCapacitorDivider = false,
            secondaryDiodes = 1,
            outputInductor = false,
            inputInductor = true,
            note = "输入电感 + 低边开关 + 升压二极管 + 输出电容",
        )
        Rm4PowerTopology.BUCK_BOOST -> Rm4PowerSchematic(
            topology = topology,
            primarySwitches = listOf("S"),
            transformer = false,
            resetWinding = false,
            splitCapacitorDivider = false,
            secondaryDiodes = 1,
            outputInductor = false,
            inputInductor = true,
            note = "输入电感 + 低边开关 + 反相输出二极管 + 输出电容",
        )
        Rm4PowerTopology.FORWARD -> Rm4PowerSchematic(
            topology = topology,
            primarySwitches = listOf("S"),
            transformer = true,
            resetWinding = true,
            splitCapacitorDivider = false,
            secondaryDiodes = 2,
            outputInductor = true,
            inputInductor = false,
            note = "单管正激 + 1:1 复位绕组 + 副边整流/续流二极管 + 输出 LC",
        )
        Rm4PowerTopology.FLYBACK -> Rm4PowerSchematic(
            topology = topology,
            primarySwitches = listOf("S"),
            transformer = true,
            resetWinding = false,
            splitCapacitorDivider = false,
            secondaryDiodes = 1,
            outputInductor = false,
            inputInductor = false,
            note = "单管反激（耦合电感）+ 副边整流二极管 + 输出电容（无输出电感）",
        )
        Rm4PowerTopology.HALF_BRIDGE -> Rm4PowerSchematic(
            topology = topology,
            primarySwitches = listOf("S1", "S2"),
            transformer = true,
            resetWinding = false,
            splitCapacitorDivider = true,
            secondaryDiodes = 2,
            outputInductor = true,
            inputInductor = false,
            note = "分压电容中点 + S1/S2 半桥 + 隔离变压器 + 副边全波整流 + 输出 LC",
        )
        Rm4PowerTopology.FULL_BRIDGE -> Rm4PowerSchematic(
            topology = topology,
            primarySwitches = listOf("S1", "S2", "S3", "S4"),
            transformer = true,
            resetWinding = false,
            splitCapacitorDivider = false,
            secondaryDiodes = 2,
            outputInductor = true,
            inputInductor = false,
            note = "S1/S4 与 S2/S3 对角交替导通的全桥 + 隔离变压器 + 副边全波整流 + 输出 LC",
        )
    }

    /**
     * 理想无损 CCM 稳态计算。输出电压带符号：Buck-Boost 输出为负（反相）。
     * 波形用分段线性近似：电感电流三角波、输出电容充放电纹波、开关节点方波。
     */
    fun evaluate(topology: Rm4PowerTopology, input: Rm4PowerParams, points: Int = 160): Rm4PowerResult {
        val vin = input.inputVoltage.coerceIn(0.1, 1_000.0)
        val maxDuty = maxDuty(topology)
        val d = input.duty.coerceIn(0.05, maxDuty)
        val n = input.turnsRatio.coerceIn(0.1, 10.0)
        val r = input.loadOhm.coerceAtLeast(0.1)
        val l = input.inductanceH.coerceAtLeast(1e-9)
        val c = input.capacitanceF.coerceAtLeast(1e-12)
        val f = input.switchingHz.coerceAtLeast(1.0)
        val (out, ilAvg, deltaIl, deltaV) = when (topology) {
            Rm4PowerTopology.BUCK -> {
                val vout = vin * d
                val iout = vout / r
                val ripple = (vin - vout) * d / (l * f)
                val vRipple = ripple / (8.0 * c * f)
                PowerCalc(vout, iout, ripple, vRipple)
            }
            Rm4PowerTopology.BOOST -> {
                val vout = vin / (1.0 - d)
                val iout = vout / r
                val il = iout / (1.0 - d)
                val ripple = vin * d / (l * f)
                val vRipple = iout * d / (c * f)
                PowerCalc(vout, il, ripple, vRipple)
            }
            Rm4PowerTopology.BUCK_BOOST -> {
                val vout = -vin * d / (1.0 - d)
                val iout = abs(vout) / r
                val il = iout / (1.0 - d)
                val ripple = vin * d / (l * f)
                val vRipple = iout * d / (c * f)
                PowerCalc(vout, il, ripple, vRipple)
            }
            Rm4PowerTopology.FORWARD -> {
                val vout = vin * d * n
                val iout = vout / r
                val ripple = (vin * n - vout) * d / (l * f)
                val vRipple = ripple / (8.0 * c * f)
                PowerCalc(vout, iout, ripple, vRipple)
            }
            Rm4PowerTopology.FLYBACK -> {
                val vout = vin * d / (1.0 - d) * n
                val iout = vout / r
                // 连续模式下磁化电流（折算原边）的周期平均值：Pin = Vin·D·IL_avg = Vout²/R。
                val il = iout * n / (1.0 - d)
                val ripple = vin * d / (l * f)
                val vRipple = iout * d / (c * f)
                PowerCalc(vout, il, ripple, vRipple)
            }
            Rm4PowerTopology.HALF_BRIDGE -> {
                val vout = vin * d * n
                val iout = vout / r
                // 每个开关周期有正/负两个整流脉冲，脉宽均为 D·T，脉冲幅值 Vin·n/2。
                val ripple = (vin * n / 2.0 - vout) * d / (l * f)
                // 输出电感纹波频率为 2f，电容纹波按 2f 计算。
                val vRipple = ripple / (16.0 * c * f)
                PowerCalc(vout, iout, ripple, vRipple)
            }
            Rm4PowerTopology.FULL_BRIDGE -> {
                val vout = 2.0 * vin * d * n
                val iout = vout / r
                // 对角管每周期正/负各导通一次，副边整流脉冲幅值 Vin·n、脉宽 D·T。
                val ripple = (vin * n - vout) * d / (l * f)
                val vRipple = ripple / (16.0 * c * f)
                PowerCalc(vout, iout, ripple, vRipple)
            }
        }
        val iout = when (topology) {
            Rm4PowerTopology.BOOST, Rm4PowerTopology.BUCK_BOOST, Rm4PowerTopology.FLYBACK -> abs(out) / r
            else -> ilAvg
        }
        val ilMin = ilAvg - deltaIl / 2.0
        val ilMax = ilAvg + deltaIl / 2.0
        val ccm = ilMin > 0.0

        val count = points.coerceIn(32, 400)
        val samplesIl = ArrayList<Double>(count + 1)
        val samplesVout = ArrayList<Double>(count + 1)
        val samplesSwitch = ArrayList<Double>(count + 1)
        val doublePulse = topology == Rm4PowerTopology.HALF_BRIDGE || topology == Rm4PowerTopology.FULL_BRIDGE
        val pulsePeriod = if (doublePulse) 0.5 else 1.0
        for (index in 0..count) {
            val cycles = 2.0
            val x = index.toDouble() / count * cycles
            val phase = x - floor(x)
            val local = if (doublePulse) phase - floor(phase / pulsePeriod) * pulsePeriod else phase
            val on = local < d
            val offWindow = pulsePeriod - d
            val il = if (on) {
                ilMin + (ilMax - ilMin) * (local / d)
            } else {
                ilMax - (ilMax - ilMin) * ((local - d) / offWindow)
            }
            samplesIl += il
            // 电容充放电近似：有效脉冲期间提供能量/电流下降，其余阶段由电容支撑，幅值为峰峰值。
            val rippleWave = if (on) deltaV * (0.5 - 0.5 * local / d) else deltaV * (-0.5 + 0.5 * (local - d) / offWindow)
            samplesVout += out + rippleWave
            samplesSwitch += when (topology) {
                Rm4PowerTopology.BUCK -> if (on) vin else 0.0
                Rm4PowerTopology.BOOST -> if (on) 0.0 else abs(out)
                Rm4PowerTopology.BUCK_BOOST -> if (on) 0.0 else abs(out) + vin
                // 正激为副边整流后节点电压；反激为原边开关漏极电压（Vin + 反射输出电压）。
                Rm4PowerTopology.FORWARD -> if (on) vin * n else 0.0
                Rm4PowerTopology.FLYBACK -> if (on) 0.0 else vin + abs(out) / n
                // 半桥/全桥为原边功率级施加在变压器绕组上的脉冲电压。
                Rm4PowerTopology.HALF_BRIDGE -> if (on) vin / 2.0 else 0.0
                Rm4PowerTopology.FULL_BRIDGE -> if (on) vin else 0.0
            }
        }
        val stages = when (topology) {
            Rm4PowerTopology.BUCK -> listOf(
                Rm4PowerStage("开关导通", "Vin → S → L → C∥R → GND", d),
                Rm4PowerStage("开关关断", "L → C∥R → D → L（续流）", 1.0 - d),
            )
            Rm4PowerTopology.BOOST -> listOf(
                Rm4PowerStage("开关导通", "Vin → L → S → GND（电感储能）", d),
                Rm4PowerStage("开关关断", "Vin → L → D → C∥R", 1.0 - d),
            )
            Rm4PowerTopology.BUCK_BOOST -> listOf(
                Rm4PowerStage("开关导通", "Vin → L → S → GND（电感储能）", d),
                Rm4PowerStage("开关关断", "L → D → C∥R（反相输出）", 1.0 - d),
            )
            Rm4PowerTopology.FORWARD -> listOf(
                Rm4PowerStage("开关导通", "Vin → S → Tp → Ns → D → L → C∥R", d),
                Rm4PowerStage("开关关断", "L → C∥R → D → L；Tp 复位回馈 Vin", 1.0 - d),
            )
            Rm4PowerTopology.FLYBACK -> listOf(
                Rm4PowerStage("开关导通", "Vin → Tp → S → GND（磁芯储能，副边 D 截止）", d),
                Rm4PowerStage("开关关断", "Ns → D → C∥R（磁芯释能）", 1.0 - d),
            )
            Rm4PowerTopology.HALF_BRIDGE -> listOf(
                Rm4PowerStage("S1 正半周", "C1 → S1 → Tp → C2；Ns → D1 → L → C∥R", d),
                Rm4PowerStage("S2 负半周", "C2 → S2 → Tp(反向) → C1；Ns(反向) → D2 → L → C∥R", d),
                Rm4PowerStage("死区/副边续流", "L → C∥R → 副边整流管续流；原边 S1/S2 均关断", (1.0 - 2.0 * d).coerceAtLeast(0.0)),
            )
            Rm4PowerTopology.FULL_BRIDGE -> listOf(
                Rm4PowerStage("S1/S4 正半周", "Vin → S1 → Tp → S4 → GND；Ns → D1 → L → C∥R", d),
                Rm4PowerStage("S2/S3 负半周", "Vin → S3 → Tp(反向) → S2 → GND；Ns(反向) → D2 → L → C∥R", d),
                Rm4PowerStage("死区/副边续流", "L → C∥R → 副边整流管续流；原边四管均关断", (1.0 - 2.0 * d).coerceAtLeast(0.0)),
            )
        }
        return Rm4PowerResult(
            inputVoltage = vin,
            outputVoltage = out,
            outputCurrent = iout,
            inductorCurrentAvg = ilAvg,
            inductorRipplePp = deltaIl,
            outputVoltageRipplePp = deltaV,
            duty = d,
            ccm = ccm,
            samplesInductorCurrent = samplesIl,
            samplesOutputVoltage = samplesVout,
            samplesSwitchNode = samplesSwitch,
            stages = stages,
        )
    }

    private data class PowerCalc(
        val outputVoltage: Double,
        val inductorCurrentAvg: Double,
        val inductorRipplePp: Double,
        val outputVoltageRipplePp: Double,
    )
}
