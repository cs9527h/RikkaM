package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4ResultLayoutTest {
    private fun output(
        name: String,
        expression: String = name,
        unit: String = "",
        digits: Int = 6,
        primary: Boolean = false,
        description: String = "",
    ) = Rm4ScienceOutput(
        name = name,
        expression = expression,
        unit = unit,
        digits = digits,
        primary = primary,
        description = description,
    )

    private fun ok(value: Double) = Rm4ScienceResult(value = value, status = Rm4ScienceStatus.COMPUTED)

    private fun error(message: String = "bad") = Rm4ScienceResult<Double>(value = null, status = Rm4ScienceStatus.ERROR, message = message)

    @Test
    fun `explicit primary becomes hero and other outputs are secondary`() {
        val outputs = listOf(
            output("I", "U/R", "A", digits = 3),
            output("P", "U*I", "W", digits = 2, primary = true),
            output("R", "U/I", "Ω", digits = 3),
        )
        val plan = Rm4ResultLayout.plan(outputs, listOf(ok(3.0), ok(14.4), ok(4.0)), availableWidthDp = 360f)
        assertEquals("P = 14.4 W", plan.primary!!.displayText)
        assertEquals("14.4", plan.primary!!.formattedNumber)
        assertEquals(listOf("I", "R"), plan.secondary.map { it.output.name })
        assertFalse(plan.equalGrid)
        assertEquals(2, plan.columns)
    }

    @Test
    fun `single output without primary is promoted and multiple outputs become equal grid`() {
        val single = Rm4ResultLayout.plan(listOf(output("P", "U*I", "W")), listOf(ok(14.4)))
        assertEquals("P", single.primary!!.output.name)
        assertTrue(single.secondary.isEmpty())
        assertFalse(single.equalGrid)

        val multiple = Rm4ResultLayout.plan(
            listOf(output("A", "1+1"), output("B", "2+2"), output("C", "3+3")),
            listOf(ok(2.0), ok(4.0), ok(6.0)),
            availableWidthDp = 360f,
            maxColumns = 2,
        )
        assertNull(multiple.primary)
        assertTrue(multiple.equalGrid)
        assertEquals(3, multiple.secondary.size)
        assertEquals(2, multiple.columns)
    }

    @Test
    fun `first explicit primary wins and duplicate calculations are removed deterministically`() {
        val outputs = listOf(
            output("A", "U / R", "A", primary = true),
            output("B", "U/R", "A", primary = true),
            output("C", "U*R", "V"),
        )
        val plan = Rm4ResultLayout.plan(outputs, listOf(ok(3.0), ok(3.0), ok(48.0)))
        assertEquals("A", plan.primary!!.output.name)
        assertEquals(1, plan.removedDuplicates)
        assertEquals(listOf("C"), plan.secondary.map { it.output.name })
        assertEquals(2, plan.rows.size)
    }

    @Test
    fun `missing semantic fields and failed outputs stay deterministic and readable`() {
        val outputs = listOf(output("X", "1/0", "V"), output("Y", "2+2", "W"))
        val plan = Rm4ResultLayout.plan(outputs, listOf(error(), ok(4.0)))
        assertNull(plan.primary)
        assertTrue(plan.equalGrid)
        assertEquals(listOf("X", "Y"), plan.rows.map { it.output.name })
        assertTrue(plan.rows[0].isError)
        assertEquals("—", plan.rows[0].formattedNumber)
        assertEquals("X = — V", plan.rows[0].displayText)
        assertEquals("Y = 4 W", plan.rows[1].displayText)
    }

    @Test
    fun `result grid adapts to narrow screens large fonts and tablets`() {
        assertEquals(1, Rm4ResultLayout.columnsFor(availableWidthDp = 300f, fontScale = 1f, count = 4, maxColumns = 3))
        assertEquals(2, Rm4ResultLayout.columnsFor(availableWidthDp = 360f, fontScale = 1f, count = 4, maxColumns = 3))
        assertEquals(2, Rm4ResultLayout.columnsFor(availableWidthDp = 720f, fontScale = 1f, count = 4, maxColumns = 3))
        assertEquals(3, Rm4ResultLayout.columnsFor(availableWidthDp = 720f, fontScale = 1f, count = 5, maxColumns = 3))
        assertEquals(1, Rm4ResultLayout.columnsFor(availableWidthDp = 360f, fontScale = 1.5f, count = 4, maxColumns = 3))
        assertEquals(2, Rm4ResultLayout.columnsFor(availableWidthDp = 720f, fontScale = 1.3f, count = 6, maxColumns = 3))
        assertEquals(1, Rm4ResultLayout.columnsFor(availableWidthDp = 720f, fontScale = 1f, count = 1, maxColumns = 3))
        assertEquals(2, Rm4ResultLayout.columnsFor(availableWidthDp = 720f, fontScale = 1f, count = 6, maxColumns = 2))
    }
}
