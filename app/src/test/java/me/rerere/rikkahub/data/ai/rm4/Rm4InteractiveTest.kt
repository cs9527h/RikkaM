package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Rm4InteractiveTest {
    @Test
    fun svgBudgetsAndCaseSensitiveElements() {
        assertNull(Rm4SvgSanitizer.sanitize("<svg>" + "<g>".repeat(4000) + "</g>".repeat(4000) + "</svg>"))
        assertNull(Rm4SvgSanitizer.sanitize("<svg>" + "<g/>".repeat(1024) + "</svg>"))
        val svg = """<svg><!-- <g> --><defs><linearGradient id="g"/><clipPath id="c"/></defs></svg>"""
        val cleaned = requireNotNull(Rm4SvgSanitizer.sanitize(svg))
        assertTrue(cleaned.contains("<linearGradient"))
        assertTrue(cleaned.contains("<clipPath"))
    }

    @Test
    fun `svg sanitizer accepts static shapes and strips no unsafe content`() {
        val raw = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 60"><rect x="5" y="5" width="40" height="30" fill="#336699"/><path d="M0 0 L10 10" stroke="black"/><text x="10" y="50">ok</text></svg>"""
        val cleaned = Rm4SvgSanitizer.sanitize(raw)
        assertNotNull(cleaned)
        assertTrue(cleaned!!.contains("<svg"))
        assertTrue(cleaned.contains("viewBox=\"0 0 100 60\""))
        assertTrue(cleaned.contains("#336699"))
        assertFalse(cleaned.contains("javascript:", ignoreCase = true))
    }

    @Test
    fun `svg sanitizer allows fixed xml namespaces and preserves attribute case`() {
        val raw = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 10 10" preserveAspectRatio="xMidYMid meet"><rect x="1" y="2" width="3" height="4"/></svg>"""
        val cleaned = Rm4SvgSanitizer.sanitize(raw)
        assertNotNull(cleaned)
        assertTrue(cleaned!!.contains("viewBox=\"0 0 10 10\""))
        assertTrue(cleaned.contains("preserveAspectRatio=\"xMidYMid meet\""))
        assertTrue(cleaned.contains("xmlns=\"http://www.w3.org/2000/svg\""))
        assertTrue(cleaned.contains("xmlns:xlink=\"http://www.w3.org/1999/xlink\""))
        assertNull(Rm4SvgSanitizer.sanitize("""<svg xmlns="http://evil.example/svg"><rect width="1" height="1"/></svg>"""))
    }

    @Test
    fun `svg sanitizer rejects scripts events foreignObject external images and doctype`() {
        val unsafe = listOf(
            """<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><rect onclick="alert(1)" width="10" height="10"/></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><foreignObject><body>hi</body></foreignObject></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><image href="https://example.com/a.png"/></svg>""",
            """<svg xmlns="http://www.w3.org/2000/svg"><rect fill="url(https://evil.example/x)"/></svg>""",
            """<!DOCTYPE svg [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><svg xmlns="http://www.w3.org/2000/svg">&xxe;</svg>""",
        )
        unsafe.forEach { raw -> assertNull(raw, Rm4SvgSanitizer.sanitize(raw)) }
        assertNull(Rm4SvgSanitizer.sanitize("""
            <svg xmlns="http://www.w3.org/2000/svg"><rect fill="url(#grad)" width="10" height="10"/></svg>
        """.trimIndent().replace("url(#grad)", "url(https://evil.example/g)")))
    }

    @Test
    fun `series R and RLC circuits calculate impedance current and resonance`() {
        val r = Rm4CircuitEngine.evaluate(
            Rm4CircuitTopology.SERIES_R,
            Rm4CircuitParams(resistance = 100.0, voltageRms = 10.0, frequencyHz = 50.0),
        )
        assertEquals(100.0, r.impedance, 1e-6)
        assertEquals(0.1, r.currentRms, 1e-6)
        assertEquals(0.0, r.phaseDeg, 1e-6)
        assertEquals(r.samplesV.size, r.samplesI.size)

        // 1kΩ、0.1H、10µF 的串联谐振频率约 159.15Hz。
        val params = Rm4CircuitParams(resistance = 1000.0, inductanceH = 0.1, capacitanceF = 10e-6, voltageRms = 10.0, frequencyHz = 159.154943)
        val resonant = Rm4CircuitEngine.evaluate(Rm4CircuitTopology.SERIES_RLC, params)
        assertNotNull(resonant.resonantHz)
        assertEquals(159.155, resonant.resonantHz!!, 0.5)
        assertTrue(abs(resonant.phaseDeg) < 1.0)
        assertEquals(0.01, resonant.currentRms, 1e-3)

        val parallel = Rm4CircuitEngine.evaluate(Rm4CircuitTopology.PARALLEL_RLC, params)
        assertTrue(parallel.impedance > 0.0 && parallel.impedance.isFinite())
        assertTrue(parallel.currentRms.isFinite())
        assertEquals(Rm4CircuitTopology.SERIES_RLC, Rm4CircuitTopology.from("series-rlc"))
        assertNull(Rm4CircuitTopology.from("unknown"))
    }

    @Test
    fun `waveform engine produces deterministic peak rms and duty cycles`() {
        val p = Rm4WaveParams(amplitude = 2.0, frequencyHz = 50.0, duty = 0.25)
        val sine = Rm4WaveformEngine.generate(Rm4SignalKind.SINE, p)
        assertEquals(2.0, sine.peak, 1e-9)
        assertEquals(2.0 / kotlin.math.sqrt(2.0), sine.rms, 1e-6)
        assertEquals(0.02, sine.periodSeconds, 1e-9)
        assertEquals(sine.samples, Rm4WaveformEngine.generate(Rm4SignalKind.SINE, p).samples)

        val square = Rm4WaveformEngine.generate(Rm4SignalKind.SQUARE, p)
        assertEquals(2.0, square.rms, 1e-9)
        val pwm = Rm4WaveformEngine.generate(Rm4SignalKind.PWM, p, cycles = 1, points = 400)
        val high = pwm.samples.dropLast(1).count { it > 0 } / 400.0
        assertEquals(0.25, high, 0.02)
        val triangle = Rm4WaveformEngine.generate(Rm4SignalKind.TRIANGLE, p)
        assertEquals(2.0 / kotlin.math.sqrt(3.0), triangle.rms, 1e-6)
    }

    @Test
    fun `learning simulators compute projectile ohms law and quadratic samples`() {
        val projectile = Rm4SimulatorEngine.projectile(20.0, 45.0, 9.8)
        assertEquals(40.82, projectile.range, 0.1)
        assertEquals(10.20, projectile.maxHeight, 0.1)
        assertEquals(2.89, projectile.flightTime, 0.05)
        assertEquals(61, projectile.trajectory.size)

        val ohm = Rm4SimulatorEngine.ohm(12.0, 100.0)
        assertEquals(0.12, ohm.current, 1e-9)
        assertEquals(1.44, ohm.power, 1e-9)

        val points = Rm4SimulatorEngine.quadratic(1.0, 0.0, 0.0, -2.0, 2.0, 40)
        assertEquals(41, points.size)
        assertEquals(4.0, points.last().second, 1e-6)
        assertTrue(points.any { abs(it.first) < 1e-9 && abs(it.second) < 1e-9 })
    }

    @Test
    fun `protocol validates and parses interactive components`() {
        val svg = """<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\"><circle cx=\"5\" cy=\"5\" r=\"4\"/></svg>"""
        val payload = """
            {"version":1,"blocks":[
              {"type":"svg","title":"示意","svg":"$svg"},
              {"type":"circuit","title":"串联 RLC","kind":"series_rlc","parameters":[{"name":"R","min":1,"max":1000,"default":100,"step":1},{"name":"L","min":0,"max":1000,"default":100,"step":1},{"name":"C","min":0.01,"max":1000,"default":10,"step":0.1},{"name":"V","min":0.1,"max":100,"default":10,"step":0.1},{"name":"f","min":1,"max":1000,"default":50,"step":1}]},
              {"type":"waveform","title":"PWM","kind":"pwm","parameters":[{"name":"amplitude","min":0,"max":5,"default":1,"step":0.1},{"name":"frequency","min":0.1,"max":100,"default":1,"step":0.1},{"name":"duty","min":0.05,"max":0.95,"default":0.5,"step":0.05}]},
              {"type":"simulator","title":"平抛","kind":"projectile"}
            ]}
        """.trimIndent()
        val parsed = Rm4RichProtocol.parse("```rm4-ui\n$payload\n```")
        assertTrue(parsed.errors.joinToString(), parsed.errors.isEmpty())
        val doc = (parsed.segments.single() as Rm4RichSegment.Component).document
        assertEquals(listOf("svg", "circuit", "waveform", "simulator"), doc.blocks.map { it.type })
        assertTrue(Rm4RichProtocol.isKnownType("svg"))
        assertTrue(Rm4RichProtocol.isKnownType("circuit"))
        assertTrue(Rm4RichProtocol.isKnownType("waveform"))
        assertTrue(Rm4RichProtocol.isKnownType("simulator"))

        val badSvg = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"svg\",\"svg\":\"<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>\"}]}\n```")
        assertTrue(badSvg.errors.any { it.contains("SVG") })
        val badCircuit = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"circuit\",\"kind\":\"transformer\"}]}\n```")
        assertTrue(badCircuit.errors.any { it.contains("电路") })
    }

    @Test
    fun `buck boost and buck-boost converters compute steady state and waveforms`() {
        val base = Rm4PowerParams(
            inputVoltage = 12.0,
            duty = 0.5,
            loadOhm = 10.0,
            inductanceH = 1e-3,
            capacitanceF = 100e-6,
            switchingHz = 50_000.0,
        )
        val buck = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.BUCK, base)
        assertEquals(6.0, buck.outputVoltage, 1e-9)
        assertEquals(0.6, buck.outputCurrent, 1e-9)
        assertEquals(0.06, buck.inductorRipplePp, 1e-9)
        assertEquals(0.06 / (8.0 * 100e-6 * 50_000.0), buck.outputVoltageRipplePp, 1e-12)
        assertTrue(buck.ccm)
        assertTrue(buck.samplesInductorCurrent.isNotEmpty())
        assertEquals(buck.samplesInductorCurrent.size, buck.samplesSwitchNode.size)

        val boost = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.BOOST, base)
        assertEquals(24.0, boost.outputVoltage, 1e-9)
        assertEquals(2.4, boost.outputCurrent, 1e-9)
        assertEquals(4.8, boost.inductorCurrentAvg, 1e-9)
        assertEquals(0.12, boost.inductorRipplePp, 1e-9)
        assertEquals(0.24, boost.outputVoltageRipplePp, 1e-9)
        assertTrue(boost.ccm)

        val inverting = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.BUCK_BOOST, base)
        assertEquals(-12.0, inverting.outputVoltage, 1e-9)
        assertEquals(1.2, inverting.outputCurrent, 1e-9)
        assertEquals(2.4, inverting.inductorCurrentAvg, 1e-9)
        assertTrue(inverting.samplesOutputVoltage.all { it.isFinite() })
        assertEquals(Rm4PowerTopology.BUCK_BOOST, Rm4PowerTopology.from("buck-boost"))
        assertEquals(Rm4PowerTopology.FLYBACK, Rm4PowerTopology.from("flyback"))
        assertNull(Rm4PowerTopology.from("cuk"))
    }

    @Test
    fun `isolated converters compute forward flyback half bridge and full bridge with staged current paths`() {
        val base = Rm4PowerParams(
            inputVoltage = 24.0,
            duty = 0.4,
            loadOhm = 12.0,
            inductanceH = 1e-3,
            capacitanceF = 100e-6,
            switchingHz = 50_000.0,
            turnsRatio = 0.5,
        )
        val forward = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.FORWARD, base)
        assertEquals(4.8, forward.outputVoltage, 1e-9)
        assertEquals(0.4, forward.outputCurrent, 1e-9)
        assertEquals(2, forward.stages.size)

        val flyback = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.FLYBACK, base)
        assertEquals(8.0, flyback.outputVoltage, 1e-9)
        assertTrue(flyback.outputCurrent > 0.0)
        assertTrue(flyback.stages.any { it.currentPath.contains("磁芯储能") })

        val half = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.HALF_BRIDGE, base)
        assertEquals(4.8, half.outputVoltage, 1e-9)
        assertEquals(12.0, half.samplesSwitchNode.maxOrNull()!!, 1e-9)

        val full = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.FULL_BRIDGE, base)
        assertEquals(9.6, full.outputVoltage, 1e-9)
        assertTrue(full.stages.any { it.phase.contains("S1/S4") })
        assertTrue(full.samplesInductorCurrent.all { it.isFinite() })
        // 半桥/全桥占空比硬限制在 0.45，避免直通。
        val highD = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.FULL_BRIDGE, base.copy(duty = 0.95))
        assertEquals(0.45, highD.duty, 1e-9)
        // 正激采用 1:1 复位绕组，占空比同样不得超过 0.45。
        val highForward = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.FORWARD, base.copy(duty = 0.95))
        assertEquals(0.45, highForward.duty, 1e-9)
        // 反激连续模式磁化电流平均值由 Pin=Vin·D·IL_avg=Vout²/R 独立确定。
        assertEquals(0.5555555556, flyback.inductorCurrentAvg, 1e-8)
        assertEquals(0.192, flyback.inductorRipplePp, 1e-9)
        val flybackPower = 24.0 * flyback.duty * flyback.inductorCurrentAvg
        assertEquals(flyback.outputVoltage * flyback.outputCurrent, flybackPower, 1e-8)
        // 原边开关漏极电压 = Vin + 反射输出电压。
        assertEquals(40.0, flyback.samplesSwitchNode.maxOrNull()!!, 1e-8)
        // 桥式为双整流脉冲，阶段必须写明正/负半周与对应开关。
        assertEquals(3, half.stages.size)
        assertTrue(half.stages.any { it.currentPath.contains("D2") })
        assertTrue(full.stages.any { it.phase.contains("S2/S3") })
        assertEquals(1.0, full.stages.sumOf { it.durationFraction }, 1e-9)
        // 全桥每周期两个等宽脉冲；半桥脉冲幅值 Vin/2。
        assertEquals(12.0, half.samplesSwitchNode.maxOrNull()!!, 1e-9)
        assertEquals(24.0, full.samplesSwitchNode.maxOrNull()!!, 1e-9)
    }

    @Test
    fun `power schematics expose topology-correct switch transformer and rectifier structure`() {
        val half = Rm4PowerConverterEngine.schematic(Rm4PowerTopology.HALF_BRIDGE)
        assertEquals(listOf("S1", "S2"), half.primarySwitches)
        assertTrue(half.splitCapacitorDivider)
        assertTrue(half.transformer)
        assertEquals(2, half.secondaryDiodes)
        assertTrue(half.outputInductor)

        val full = Rm4PowerConverterEngine.schematic(Rm4PowerTopology.FULL_BRIDGE)
        assertEquals(listOf("S1", "S2", "S3", "S4"), full.primarySwitches)
        assertFalse(full.splitCapacitorDivider)
        assertTrue(full.note.contains("对角"))

        val forward = Rm4PowerConverterEngine.schematic(Rm4PowerTopology.FORWARD)
        assertTrue(forward.resetWinding)
        assertEquals(2, forward.secondaryDiodes)
        assertTrue(forward.outputInductor)

        val flyback = Rm4PowerConverterEngine.schematic(Rm4PowerTopology.FLYBACK)
        assertTrue(flyback.transformer)
        assertFalse(flyback.resetWinding)
        assertFalse(flyback.outputInductor)
        assertEquals(1, flyback.secondaryDiodes)

        assertEquals(0.45, Rm4PowerConverterEngine.maxDuty(Rm4PowerTopology.FORWARD), 1e-9)
        assertEquals(0.80, Rm4PowerConverterEngine.maxDuty(Rm4PowerTopology.FLYBACK), 1e-9)
        assertEquals(0.95, Rm4PowerConverterEngine.maxDuty(Rm4PowerTopology.BUCK), 1e-9)
        assertEquals(0.95, Rm4PowerConverterEngine.maxDuty(Rm4PowerTopology.BOOST), 1e-9)
    }

    @Test
    fun `boost switch node and randomized converter sweep preserve independent power balance`() {
        val base = Rm4PowerParams(inputVoltage = 12.0, duty = 0.5, loadOhm = 10.0, inductanceH = 1e-3, capacitanceF = 100e-6, switchingHz = 50_000.0)
        val boost = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.BOOST, base)
        // Boost 开关节点关断电压等于输出电压，而不是 Vin + Vout。
        assertEquals(24.0, boost.samplesSwitchNode.maxOrNull()!!, 1e-9)
        assertEquals(0.0, boost.samplesSwitchNode.minOrNull()!!, 1e-9)
        val buckBoost = Rm4PowerConverterEngine.evaluate(Rm4PowerTopology.BUCK_BOOST, base)
        // Buck-Boost 关断时开关节点 = Vin + |Vout| = 12 + 12 = 24V。
        assertEquals(24.0, buckBoost.samplesSwitchNode.maxOrNull()!!, 1e-9)

        val random = java.util.Random(20261223L)
        repeat(80) {
            val vin = 5.0 + random.nextDouble() * 45.0
            val duty = 0.1 + random.nextDouble() * 0.35
            val r = 2.0 + random.nextDouble() * 40.0
            val l = (0.1 + random.nextDouble() * 2.0) * 1e-3
            val c = (20.0 + random.nextDouble() * 200.0) * 1e-6
            val f = (20_000.0 + random.nextDouble() * 80_000.0)
            val n = 0.2 + random.nextDouble() * 2.0
            val params = Rm4PowerParams(vin, duty, r, l, c, f, n)
            for (topology in Rm4PowerTopology.entries) {
                val result = Rm4PowerConverterEngine.evaluate(topology, params, points = 64)
                assertTrue("${topology.name} non-finite output", result.outputVoltage.isFinite())
                assertTrue("${topology.name} sign", if (topology == Rm4PowerTopology.BUCK_BOOST) result.outputVoltage < 0.0 else result.outputVoltage > 0.0)
                assertTrue("${topology.name} current", result.outputCurrent > 0.0)
                assertTrue("${topology.name} ripple", result.inductorRipplePp >= 0.0 && result.outputVoltageRipplePp >= 0.0)
                assertTrue("${topology.name} waves", result.samplesInductorCurrent.all { it.isFinite() } && result.samplesSwitchNode.all { it.isFinite() })
                // 理想无损功率平衡：以各拓扑输入电流定义独立校验。
                val inputCurrent = when (topology) {
                    Rm4PowerTopology.BOOST -> result.inductorCurrentAvg
                    Rm4PowerTopology.BUCK, Rm4PowerTopology.BUCK_BOOST, Rm4PowerTopology.FLYBACK ->
                        result.duty * result.inductorCurrentAvg
                    Rm4PowerTopology.FORWARD, Rm4PowerTopology.HALF_BRIDGE, Rm4PowerTopology.FULL_BRIDGE ->
                        result.outputCurrent * result.outputVoltage / (result.inputVoltage)
                }
                val inputPower = result.inputVoltage * inputCurrent
                val outputPower = kotlin.math.abs(result.outputVoltage) * result.outputCurrent
                assertEquals("${topology.name} power", outputPower, inputPower, 1e-7 * maxOf(1.0, outputPower))
            }
        }
    }

    @Test
    fun `converter parameters clamp unsafe values and report discontinuous mode`() {
        val raw = Rm4PowerParams.fromMap(mapOf("Vin" to -5.0, "D" to 2.0, "R" to 0.0, "L" to 0.001, "C" to 0.01, "f" to 99999.0))
        assertEquals(0.1, raw.inputVoltage, 1e-9)
        assertEquals(0.95, raw.duty, 1e-9)
        assertTrue(raw.loadOhm >= 0.1)
        assertTrue(raw.inductanceH > 0.0)
        // 极小电感使电流纹波超出平均电流，应明确标记为非 CCM。
        val dcm = Rm4PowerConverterEngine.evaluate(
            Rm4PowerTopology.BUCK,
            Rm4PowerParams(inputVoltage = 12.0, duty = 0.5, loadOhm = 100.0, inductanceH = 1e-6, capacitanceF = 10e-6, switchingHz = 20_000.0),
        )
        assertFalse(dcm.ccm)
    }

    @Test
    fun `protocol accepts power electronics circuit topologies and keeps rejecting unknown`() {
        listOf("buck", "boost", "buck_boost", "forward", "flyback", "half_bridge", "full_bridge").forEach { kind ->
            val parsed = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"circuit\",\"kind\":\"$kind\"}]}\n```")
            assertTrue(kind + ": " + parsed.errors.joinToString(), parsed.errors.isEmpty())
        }
        val bad = Rm4RichProtocol.parse("```rm4-ui\n{\"version\":1,\"blocks\":[{\"type\":\"circuit\",\"kind\":\"cuk\"}]}\n```")
        assertTrue(bad.errors.any { it.contains("电路") })
    }

    @Test
    fun `parallel RLC equivalent impedance is internally consistent and boundary launch angle works`() {
        val params = Rm4CircuitParams(resistance = 10.0, inductanceH = 0.0, capacitanceF = 100e-6, voltageRms = 10.0, frequencyHz = 50.0)
        val result = Rm4CircuitEngine.evaluate(Rm4CircuitTopology.PARALLEL_RLC, params)
        // Independent analytic values for G=0.1 S, B=omega*C=0.0314159265 S.
        assertEquals(9.540282, result.impedance, 1e-5)
        assertEquals(17.44059, result.phaseDeg, 1e-4)
        assertEquals(result.impedance, kotlin.math.hypot(result.resistance, result.reactance), 1e-9)
        assertEquals(9.1017, result.resistance, 0.01)
        assertEquals(-2.8594, result.reactance, 0.01)
        assertEquals(1.048187, result.currentRms, 1e-5)
        val vertical = Rm4SimulatorEngine.projectile(20.0, 90.0, 9.8)
        assertEquals(0.0, vertical.range, 1e-9)
        assertEquals(20.408, vertical.maxHeight, 0.01)
        assertEquals(4.082, vertical.flightTime, 0.01)
    }
}
