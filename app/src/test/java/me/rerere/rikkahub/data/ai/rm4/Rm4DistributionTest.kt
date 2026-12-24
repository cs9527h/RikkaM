package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Rm4DistributionTest {
    @Test
    fun protocolAcceptsInteractiveContinuousDistributionsAndRejectsInvalidParameters() {
        val valid = Rm4RichProtocol.parse(
            """
            ```rm4-ui
            {"version":1,"blocks":[
              {"type":"science_plot","kind":"distribution","expression":"normal","parameters":[{"name":"mu","min":-5,"max":5,"default":0,"step":0.1},{"name":"sigma","min":0.2,"max":3,"default":1,"step":0.1}]},
              {"type":"science_plot","kind":"distribution","expression":"uniform","values":[2,6]},
              {"type":"science_plot","kind":"distribution","expression":"exponential","parameters":[{"name":"lambda","min":0.2,"max":4,"default":1,"step":0.1}]}
            ]}
            ```
            """.trimIndent()
        )
        assertTrue(valid.errors.joinToString("; "), valid.errors.isEmpty())

        val invalid = listOf(
            """{"version":1,"blocks":[{"type":"science_plot","kind":"distribution","expression":"gamma"}]}""",
            """{"version":1,"blocks":[{"type":"science_plot","kind":"distribution","expression":"normal","values":[0,0]}]}""",
            """{"version":1,"blocks":[{"type":"science_plot","kind":"distribution","expression":"uniform","values":[2,2]}]}""",
            """{"version":1,"blocks":[{"type":"science_plot","kind":"distribution","expression":"exponential","values":[-1]}]}""",
            """{"version":1,"blocks":[{"type":"science_plot","kind":"distribution","expression":"normal","parameters":[{"name":"sigma","min":0,"max":3,"default":1}]}]}""",
            """{"version":1,"blocks":[{"type":"science_plot","kind":"distribution","expression":"normal","parameters":[{"name":"mode","min":0,"max":3,"default":1}]}]}"""
        )
        invalid.forEach { body ->
            val parsed = Rm4RichProtocol.parse("```rm4-ui\n$body\n```")
            assertTrue("expected error for $body", parsed.errors.isNotEmpty())
            assertTrue(parsed.segments.filterIsInstance<Rm4RichSegment.Component>().isEmpty())
        }
    }

    @Test
    fun normalDistributionPdfCdfAndMomentsMatchReferenceValues() {
        val sample = Rm4ScienceOperations.executePlotSample(
            mode = "distribution",
            expressions = listOf("normal"),
            xMin = -10.0, xMax = 10.0, yMin = -1.0, yMax = 2.0,
            variables = emptyMap(),
            values = listOf(0.0, 1.0),
        )
        assertTrue(sample.message, sample.ok)
        val data = sample.value!!
        assertEquals("distribution", data.kind)
        assertEquals(listOf("PDF", "CDF"), data.polylines.map { it.first })
        assertEquals(0.0, data.summary.getValue("mean"), 1e-12)
        assertEquals(1.0, data.summary.getValue("std_dev"), 1e-12)
        assertEquals(0.0, data.summary.getValue("median"), 1e-12)
        val pdf = data.polylines[0].second
        val cdf = data.polylines[1].second
        assertTrue(pdf.size >= 100)
        assertTrue("PDF must peak near 1/sqrt(2*pi)", abs(pdf.maxOf { it.second } - 0.3989422804) < 1e-3)
        assertTrue("PDF must be symmetric around mean", abs(pdf.first().second - pdf.last().second) < 1e-3)
        val pair = cdf.zipWithNext().first { (a, b) -> a.first <= 0.0 && b.first >= 0.0 }
        val t = (0.0 - pair.first.first) / (pair.second.first - pair.first.first)
        val zeroCdf = pair.first.second + t * (pair.second.second - pair.first.second)
        assertEquals(0.5, zeroCdf, 1e-3)
        assertTrue(cdf.zipWithNext().all { (a, b) -> b.second >= a.second - 1e-9 })
        // Trapezoidal integration of PDF over mu +- 4 sigma is ~0.99994.
        var area = 0.0
        pdf.zipWithNext().forEach { (a, b) -> area += (b.first - a.first) * (a.second + b.second) / 2.0 }
        assertTrue("normal pdf area=$area", abs(area - 0.99994) < 2e-3)
    }

    @Test
    fun uniformAndExponentialDistributionsAndInteractiveOverrides() {
        val uniform = Rm4ScienceOperations.executePlotSample(
            mode = "distribution",
            expressions = listOf("uniform"),
            xMin = -10.0, xMax = 10.0, yMin = -1.0, yMax = 2.0,
            variables = emptyMap(),
            values = listOf(2.0, 6.0),
        ).value!!
        assertEquals(4.0, uniform.summary.getValue("mean"), 1e-12)
        assertEquals(kotlin.math.sqrt(16.0 / 12.0), uniform.summary.getValue("std_dev"), 1e-12)
        assertTrue(uniform.polylines[0].second.all { abs(it.second - 0.25) < 1e-12 })

        val exp = Rm4ScienceOperations.executePlotSample(
            mode = "distribution",
            expressions = listOf("exponential"),
            xMin = 0.0, xMax = 5.0, yMin = -1.0, yMax = 3.0,
            variables = mapOf("lambda" to 2.0),
            values = listOf(1.0),
        ).value!!
        assertEquals(0.5, exp.summary.getValue("mean"), 1e-12)
        assertEquals(0.5, exp.summary.getValue("std_dev"), 1e-12)
        assertEquals(kotlin.math.ln(2.0) / 2.0, exp.summary.getValue("median"), 1e-12)
        assertEquals(2.0, exp.polylines[0].second.first().second, 1e-12)
        assertEquals(1.0 - kotlin.math.exp(-6.0), exp.polylines[1].second.last().second, 1e-9)

        // Interactive slider override via variables wins over static values.
        val overridden = Rm4ScienceOperations.executePlotSample(
            mode = "distribution",
            expressions = listOf("normal"),
            xMin = -10.0, xMax = 10.0, yMin = -1.0, yMax = 2.0,
            variables = mapOf("mu" to 2.0, "sigma" to 0.5),
            values = listOf(0.0, 1.0),
        ).value!!
        assertEquals(2.0, overridden.summary.getValue("mean"), 1e-12)
        assertEquals(0.5, overridden.summary.getValue("std_dev"), 1e-12)

        val bad = Rm4ScienceOperations.executePlotSample(
            mode = "distribution",
            expressions = listOf("normal"),
            xMin = -10.0, xMax = 10.0, yMin = -1.0, yMax = 2.0,
            variables = mapOf("sigma" to 0.0),
        )
        assertFalse(bad.ok)
        assertTrue(bad.message.isNotBlank())
    }
}
