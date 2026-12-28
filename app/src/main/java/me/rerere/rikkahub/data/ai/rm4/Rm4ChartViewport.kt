package me.rerere.rikkahub.data.ai.rm4

import kotlin.math.abs

/** 图表视口状态：zoom=1 且 pan=0 表示恢复原始视图。pan 以原始轴跨度的比例表示。 */
data class Rm4ChartViewState(
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
) {
    val isDefault: Boolean
        get() = zoom <= 1.001f && abs(panX) < 1e-4f && abs(panY) < 1e-4f
}

/**
 * 通用图表缩放/平移坐标映射（纯逻辑）。
 *
 * 约束：
 * - 缩放范围 [1, 4]，不允许缩出原始数据范围；
 * - 平移会把可见窗口限制在原始范围内，手势结束后坐标映射与刻度仍保持一致；
 * - 单指拖动不消费事件，聊天页面可正常纵向滚动；图表只处理双指缩放/平移与显式按钮。
 */
object Rm4ChartViewport {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 4f

    fun reset(): Rm4ChartViewState = Rm4ChartViewState()

    fun zoomBy(state: Rm4ChartViewState, factor: Float): Rm4ChartViewState {
        if (!factor.isFinite() || factor <= 0f) return sanitize(state)
        val nextZoom = (state.zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (nextZoom <= 1.001f) return reset()
        return clamped(state.copy(zoom = nextZoom))
    }

    /** 拖动 dx/dy 像素后的视口；拖动内容右移对应窗口中心左移，Y 轴同理保持内容跟随手指。 */
    fun panByPixels(
        state: Rm4ChartViewState,
        dx: Float,
        dy: Float,
        width: Float,
        height: Float,
    ): Rm4ChartViewState {
        val safe = sanitize(state)
        if (safe.zoom <= 1.001f || width <= 0f || height <= 0f) return safe
        val panX = safe.panX - dx / width / safe.zoom
        val panY = safe.panY + dy / height / safe.zoom
        return clamped(safe.copy(panX = panX, panY = panY))
    }

    /** 双指缩放并用同一手势的质心平移；factor>1 放大。 */
    fun transformByGesture(
        state: Rm4ChartViewState,
        zoomFactor: Float,
        panXPx: Float,
        panYPx: Float,
        width: Float,
        height: Float,
    ): Rm4ChartViewState {
        val zoomed = zoomBy(state, zoomFactor)
        return panByPixels(zoomed, panXPx, panYPx, width, height)
    }

    /** 原始轴范围按视口状态映射到可见范围；保证有限、非零跨度且不越出原始范围。 */
    fun range(base: Pair<Double, Double>, zoom: Float, pan: Float): Pair<Double, Double> {
        val lo = if (base.first.isFinite()) base.first else 0.0
        val hi = if (base.second.isFinite() && base.second > lo) base.second else lo + 1.0
        val span = hi - lo
        val safeZoom = if (zoom.isFinite()) zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else 1f
        val visible = span / safeZoom
        val maxPan = (1.0 - 1.0 / safeZoom) / 2.0
        val safePan = if (pan.isFinite()) pan.toDouble().coerceIn(-maxPan, maxPan) else 0.0
        val center = (lo + hi) / 2.0 + safePan * span
        return (center - visible / 2.0) to (center + visible / 2.0)
    }

    fun xRange(base: Pair<Double, Double>, state: Rm4ChartViewState): Pair<Double, Double> =
        range(base, state.zoom, state.panX)

    fun yRange(base: Pair<Double, Double>, state: Rm4ChartViewState): Pair<Double, Double> =
        range(base, state.zoom, state.panY)

    private fun sanitize(state: Rm4ChartViewState): Rm4ChartViewState {
        if (!state.zoom.isFinite() || state.zoom <= 1.001f) return reset()
        return clamped(state.copy(zoom = state.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)))
    }

    private fun clamped(state: Rm4ChartViewState): Rm4ChartViewState {
        if (state.zoom <= 1.001f) return reset()
        val maxPan = (1f - 1f / state.zoom) / 2f
        return state.copy(
            panX = if (state.panX.isFinite()) state.panX.coerceIn(-maxPan, maxPan) else 0f,
            panY = if (state.panY.isFinite()) state.panY.coerceIn(-maxPan, maxPan) else 0f,
        )
    }
}
