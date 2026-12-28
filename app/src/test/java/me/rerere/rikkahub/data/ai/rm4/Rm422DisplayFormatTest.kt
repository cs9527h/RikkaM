package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 4.2.2 智能数字格式：默认 4 位有效数字、单位感知 SI 前缀、完整精度可获取。
 * 规格见任务书「P0：自动数字格式与信息层级」，不针对固定学科样例硬编码。
 */
class Rm422DisplayFormatTest {

    @Test
    fun `outputNumber uses four significant digits by default and keeps meaningful trailing value`() {
        // 7.058823529411765 -> 4 位有效数字 7.059；2.00000 去尾零为 2。
        assertEquals("7.059", Rm4DisplayFormat.outputNumber(7.058823529411765))
        assertEquals("2", Rm4DisplayFormat.outputNumber(2.00000))
        // digits 只作为下限：即使传入 2 也不会把 14.4 压成 14。
        assertEquals("14.4", Rm4DisplayFormat.outputNumber(14.4, 2))
        assertEquals("14.4", Rm4DisplayFormat.outputNumber(14.4))
        assertEquals("0.3333", Rm4DisplayFormat.outputNumber(1.0 / 3.0))
        // 显式更高精度时保留对应位数。
        assertEquals("12.345678", Rm4DisplayFormat.outputNumber(12.345678, 8))
    }

    @Test
    fun `outputQuantity applies SI prefix only to eligible SI units`() {
        // 小量 / 大量使用工程前缀，常规量级保持原单位。
        assertEquals("2 µA", Rm4DisplayFormat.outputQuantity(0.000002, "A"))
        assertEquals("4.7 mA", Rm4DisplayFormat.outputQuantity(0.0047, "A"))
        assertEquals("12 kV", Rm4DisplayFormat.outputQuantity(12000.0, "V"))
        assertEquals("14.4 W", Rm4DisplayFormat.outputQuantity(14.4, "W"))
        assertEquals("2 V", Rm4DisplayFormat.outputQuantity(2.0, "V"))
        // [0.1, 1e3) 常规量级保持原单位，避免无意义的毫/千前缀。
        assertEquals("0.5 A", Rm4DisplayFormat.outputQuantity(0.5, "A"))

        // 非 SI 单位不得错误加前缀：数值仍按展示精度格式化，单位原样保留。
        val custom = Rm4DisplayFormat.outputQuantity(0.000002, "件")
        assertTrue(custom.contains("件"))
        assertFalse(custom.contains("µ"))
        assertEquals("12000 次", Rm4DisplayFormat.outputQuantity(12000.0, "次"))

        // 温度、百分比、角度单位不加 SI 前缀。
        assertEquals("36.5 ℃", Rm4DisplayFormat.outputQuantity(36.5, "℃"))
        assertEquals("0.5 %", Rm4DisplayFormat.outputQuantity(0.5, "%"))
        val celsius = Rm4DisplayFormat.outputQuantity(0.000002, "°C")
        assertTrue(celsius.contains("°C"))
        assertFalse(celsius.contains("µ"))
    }

    @Test
    fun `full output keeps internal precision for viewing and copying`() {
        assertEquals("7.05882352941", Rm4DisplayFormat.fullOutputNumber(7.058823529411765))
        assertEquals("0.333333333333", Rm4DisplayFormat.fullOutputNumber(1.0 / 3.0))
        // 完整精度不同于 4 位展示值。
        assertNotEquals("7.059", Rm4DisplayFormat.fullOutputNumber(7.058823529411765))
        assertEquals("14.4 W", Rm4DisplayFormat.fullOutputQuantity(14.4, "W"))
        val fullVoltage = Rm4DisplayFormat.fullOutputQuantity(7.058823529411765, "V")
        assertTrue(fullVoltage.startsWith("7.05882352941"))
        assertTrue(fullVoltage.endsWith(" V"))
    }

    @Test
    fun `edge cases negative zero NaN infinity and blank unit`() {
        assertEquals("-1.5", Rm4DisplayFormat.outputNumber(-1.5))
        assertEquals("0", Rm4DisplayFormat.outputNumber(-0.0))
        assertEquals("NaN", Rm4DisplayFormat.outputNumber(Double.NaN))
        assertEquals("∞", Rm4DisplayFormat.outputNumber(Double.POSITIVE_INFINITY))
        assertEquals("-∞", Rm4DisplayFormat.outputNumber(Double.NEGATIVE_INFINITY))

        // 空 / 空白单位返回数值本身，不留尾随空格。
        assertEquals("14.4", Rm4DisplayFormat.outputQuantity(14.4, ""))
        assertEquals("14.4", Rm4DisplayFormat.outputQuantity(14.4, "   "))
        assertEquals("14.4", Rm4DisplayFormat.fullOutputQuantity(14.4, "  "))

        // 非有限值不附带单位前缀。
        assertEquals("NaN", Rm4DisplayFormat.outputQuantity(Double.NaN, "A"))
        assertEquals("∞", Rm4DisplayFormat.outputQuantity(Double.POSITIVE_INFINITY, "A"))
        assertEquals("-∞", Rm4DisplayFormat.outputQuantity(Double.NEGATIVE_INFINITY, "V"))
    }
}
