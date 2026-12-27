package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 4.1.1 实测图表缺陷回归（纯数据层）：
 * - 轴重复 / 轴顺序异常；
 * - 不跨越 NaN / 缺失点 / 不连续点连线（分段折线）；
 * - 时间轴数值排序，并列时间戳顺序明确；
 * - 真实跳变保留：不造假断点，也不把段内真实跳变连成斜线。
 */
class Rm4PlotSeriesTest {

    @Test
    fun `nan and infinite points split polyline into separate segments`() {
        val points = listOf(
            0.0 to 0.0,
            1.0 to 1.0,
            Double.NaN to 2.0,
            3.0 to 3.0,
            4.0 to 4.0,
        )
        val segments = Rm4PlotSeries.splitFiniteSegments(points)
        assertEquals(2, segments.size)
        assertEquals(listOf(0.0 to 0.0, 1.0 to 1.0), segments[0])
        assertEquals(listOf(3.0 to 3.0, 4.0 to 4.0), segments[1])
    }

    @Test
    fun `missing point at edges and single point segments are dropped without bridging`() {
        // 缺失点把两侧切成独立分段；长度不足 2 的分段被丢弃，绝不跨缺失点桥接。
        val points = listOf(
            Double.NaN to 0.0,
            1.0 to 1.0,
            2.0 to Double.NEGATIVE_INFINITY,
            3.0 to 3.0,
        )
        assertTrue(Rm4PlotSeries.splitFiniteSegments(points).isEmpty())
        assertTrue(Rm4PlotSeries.splitFiniteSegments(listOf(0.0 to Double.NaN)).isEmpty())

        // 两侧各有 >=2 个有限点时各自成段，尾部的孤立点被丢弃。
        val withSolidSegments = listOf(
            0.0 to 0.0,
            1.0 to 1.0,
            2.0 to Double.NaN,
            3.0 to 3.0,
            4.0 to 4.0,
            5.0 to Double.POSITIVE_INFINITY,
            6.0 to 6.0,
        )
        val segments = Rm4PlotSeries.splitFiniteSegments(withSolidSegments)
        assertEquals(2, segments.size)
        assertEquals(listOf(0.0 to 0.0, 1.0 to 1.0), segments[0])
        assertEquals(listOf(3.0 to 3.0, 4.0 to 4.0), segments[1])
    }

    @Test
    fun `time axis sorts numerically and ties keep input order`() {
        val points = listOf(
            3.0 to 30.0,
            1.0 to 10.0,
            1.0 to 11.0,
            2.0 to 20.0,
        )
        val sorted = Rm4PlotSeries.sortByXStable(points)
        assertEquals(
            listOf(1.0 to 10.0, 1.0 to 11.0, 2.0 to 20.0, 3.0 to 30.0),
            sorted,
        )
        // 并列时间戳相邻且原始先后保留
        assertEquals(10.0, sorted[0].second, 1e-12)
        assertEquals(11.0, sorted[1].second, 1e-12)
    }

    @Test
    fun `align x values truncates mismatch and sorts by x`() {
        val aligned = Rm4PlotSeries.alignXValues(
            xs = listOf(3.0, 1.0, 2.0, 9.0),
            ys = listOf(30.0, 10.0, 20.0),
        )
        assertEquals(listOf(1.0 to 10.0, 2.0 to 20.0, 3.0 to 30.0), aligned)
    }

    @Test
    fun `align indexed keeps source index after numeric sort`() {
        val aligned = Rm4PlotSeries.alignIndexed(
            xs = listOf(3.0, 1.0, 1.0, 2.0),
            ys = listOf(30.0, 10.0, 11.0, 20.0),
        )
        assertEquals(listOf(1.0, 1.0, 2.0, 3.0), aligned.map { it.x })
        assertEquals(listOf(1, 2, 3, 0), aligned.map { it.sourceIndex })
        assertEquals(10.0, aligned[0].y, 1e-12)
        assertEquals(11.0, aligned[1].y, 1e-12)
    }

    @Test
    fun `clean ticks remove duplicates and keep ascending order within range`() {
        val ticks = listOf(2.0, 0.0, 0.0, 1.0, 2.0, 5.0)
        val cleaned = Rm4PlotSeries.cleanAxisTicks(ticks, -1.0, 4.0)
        assertEquals(listOf(0.0, 1.0, 2.0), cleaned)
        for (i in 1 until cleaned.size) {
            assertTrue(cleaned[i] > cleaned[i - 1])
        }
    }

    @Test
    fun `clean ticks fall back safely on illegal range`() {
        assertEquals(listOf(0.0, 1.0), Rm4PlotSeries.cleanAxisTicks(listOf(0.0, 1.0, 2.0), 1.0, 0.0))
        assertTrue(Rm4PlotSeries.cleanAxisTicks(emptyList(), Double.NaN, 1.0).isEmpty())
    }

    @Test
    fun `real jump between two finite samples stays connected inside segment`() {
        // 阶跃函数在断点两侧的两个有限采样点属于同一段时，不被人为拆成两段；
        // 真实跳变由源采样分段保证，这里只确认段内不会额外制造断线。
        val points = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0, 2.0 to 1.0)
        val segments = Rm4PlotSeries.splitFiniteSegments(points)
        assertEquals(1, segments.size)
        assertEquals(4, segments[0].size)
    }
}
