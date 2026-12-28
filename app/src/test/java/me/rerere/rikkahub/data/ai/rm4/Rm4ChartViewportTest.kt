package me.rerere.rikkahub.data.ai.rm4

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Rm4ChartViewportTest {
    private val eps = 1e-5

    @Test
    fun `default view maps exactly to base range`() {
        val base = -2.0 to 8.0
        val state = Rm4ChartViewport.reset()
        assertTrue(state.isDefault)
        assertEquals(base.first, Rm4ChartViewport.xRange(base, state).first, eps)
        assertEquals(base.second, Rm4ChartViewport.xRange(base, state).second, eps)
    }

    @Test
    fun `zoom keeps span finite and centered without leaving base bounds`() {
        val base = 0.0 to 10.0
        val zoomed = Rm4ChartViewport.zoomBy(Rm4ChartViewport.reset(), 2f)
        assertEquals(2.0, zoomed.zoom.toDouble(), eps)
        val range = Rm4ChartViewport.xRange(base, zoomed)
        assertEquals(5.0, range.second - range.first, eps)
        assertEquals(5.0, (range.first + range.second) / 2f, eps)
        // 缩放不会超过最大倍率，也不会越出原始范围。
        val max = Rm4ChartViewport.zoomBy(Rm4ChartViewport.reset(), 99f)
        assertEquals(Rm4ChartViewport.MAX_ZOOM.toDouble(), max.zoom.toDouble(), eps)
        val maxRange = Rm4ChartViewport.xRange(base, max)
        assertTrue(maxRange.first >= base.first - eps && maxRange.second <= base.second + eps)
        // 缩小到 1x 以下恢复默认视图，不允许显示原始数据之外的区域。
        val reset = Rm4ChartViewport.zoomBy(zoomed, 0.2f)
        assertTrue(reset.isDefault)
    }

    @Test
    fun `pan moves within zoomed window and clamps to data bounds`() {
        val base = 0.0 to 10.0
        val zoomed = Rm4ChartViewport.zoomBy(Rm4ChartViewport.reset(), 2f)
        val moved = Rm4ChartViewport.panByPixels(zoomed, dx = 100f, dy = 0f, width = 200f, height = 200f)
        // 2x 可见跨度 5，拖动半个视口宽度 => 内容跟随手指移动 2.5，窗口中心从 5 左移到 2.5。
        assertEquals(2.5, (Rm4ChartViewport.xRange(base, moved).first + Rm4ChartViewport.xRange(base, moved).second) / 2, eps)
        val clamped = Rm4ChartViewport.panByPixels(zoomed, dx = 10_000f, dy = 10_000f, width = 200f, height = 200f)
        assertEquals(0.0, Rm4ChartViewport.xRange(base, clamped).first, eps)
        assertEquals(5.0, Rm4ChartViewport.xRange(base, clamped).second, eps)
        assertEquals(10.0, Rm4ChartViewport.yRange(base, clamped).second, eps)
        assertEquals(5.0, Rm4ChartViewport.yRange(base, clamped).first, eps)
    }

    @Test
    fun `two finger gesture composes zoom and pan and reset restores default`() {
        val state = Rm4ChartViewport.transformByGesture(
            Rm4ChartViewport.reset(),
            zoomFactor = 2f,
            panXPx = 0f,
            panYPx = 0f,
            width = 300f,
            height = 200f,
        )
        assertEquals(2.0, state.zoom.toDouble(), eps)
        val moved = Rm4ChartViewport.transformByGesture(state, 1f, 60f, 0f, 300f, 200f)
        val view = Rm4ChartViewport.xRange(0.0 to 10.0, moved)
        assertEquals(5.0, view.second - view.first, eps)
        assertTrue(view.first < 2.5 && view.second > 5.0)
        assertFalse(moved.isDefault)
        assertTrue(Rm4ChartViewport.reset().isDefault)
        // 单指（无缩放/平移）不应改变状态。
        assertEquals(state, Rm4ChartViewport.transformByGesture(state, 1f, 0f, 0f, 300f, 200f))
    }
}
