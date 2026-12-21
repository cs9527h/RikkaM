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

    fun sanitize(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty() || input.length > MAX_SVG_CHARS) return null
        val lower = input.lowercase()
        if ("<!doctype" in lower || "<!entity" in lower) return null

        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setExpandEntityReferences(false)
                setXIncludeAware(false)
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            val source = org.xml.sax.InputSource(StringReader(input))
            val parsed = factory.newDocumentBuilder().parse(source)
            val root = parsed.documentElement ?: return null
            if (tagName(root) != "svg") return null

            val outputFactory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            val clean = outputFactory.newDocumentBuilder().newDocument()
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
        val target = targetDoc.createElementNS("http://www.w3.org/2000/svg", name)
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
                build(r, -susceptance / (admittance * admittance), z, current, phase, resonant, v, current, points, f, series = false)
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
        val angle = Math.toRadians(angleDeg.coerceIn(0.0, 89.0))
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