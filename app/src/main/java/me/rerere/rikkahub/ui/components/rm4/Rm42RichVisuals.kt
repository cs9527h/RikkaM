package me.rerere.rikkahub.ui.components.rm4

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.rerere.rikkahub.data.ai.rm4.Rm4ChartPalette
import me.rerere.rikkahub.ui.theme.LocalDarkMode
import me.rerere.rikkahub.ui.theme.Rm42Design
import me.rerere.rikkahub.ui.theme.RmSpace

/** 4.2.1 所有图表的共享视觉 token：同一套坐标轴、网格、曲线与表面语言。 */
data class Rm4ChartStyle(
    val axis: Color,
    val grid: Color,
    val label: Color,
    val onSurface: Color,
    val surface: Color,
    val palette: List<Color>,
    val gridAlpha: Float,
)

@Composable
internal fun rememberRm4ChartStyle(): Rm4ChartStyle {
    val metrics = currentRm4DisplayMetrics()
    val dark = LocalDarkMode.current
    return Rm4ChartStyle(
        axis = Rm42Design.chartAxisColor,
        grid = Rm42Design.chartGridColor,
        label = Rm42Design.chartLabelColor,
        onSurface = MaterialTheme.colorScheme.onSurface,
        surface = Rm42Design.panelColor,
        palette = Rm4ChartPalette.resolve(emptyList(), 5, dark, MaterialTheme.colorScheme.surfaceContainerLow).colors,
        gridAlpha = metrics.chartGridAlpha,
    )
}

@Composable
private fun currentRm4DisplayMetrics() = LocalRm4DisplayMode.current.metrics

/**
 * 图表统一全屏容器：真实生产画布在 Dialog 中重新测量并放大绘制，标题与关闭操作用低视觉重量。
 */
@Composable
internal fun Rm4FullscreenChartDialog(
    title: String,
    onClose: () -> Unit,
    content: @Composable (chartHeight: Dp) -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(RmSpace.Sm.value),
            color = MaterialTheme.colorScheme.surface,
            shape = Rm42Design.panelShape,
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = RmSpace.Md.value, vertical = RmSpace.Sm.value),
            ) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClose) {
                        Text(rm4UiText("关闭", "Close"), style = MaterialTheme.typography.labelSmall)
                    }
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    val chartHeight = (maxHeight * 0.74f).coerceAtLeast(220.dp).coerceAtMost(520.dp)
                    content(chartHeight)
                }
            }
        }
    }
}

/**
 * 图表触摸输入：
 * - 单指轻点：由调用方定位最近数据点；
 * - 单指拖动不消费事件，聊天列表可以继续纵向滚动；
 * - 双指缩放/平移：消费事件并回调 zoomFactor 与质心平移，手势结束后坐标映射由纯模型保证。
 */
internal fun Modifier.rm42ChartPointerInput(
    key: Any?,
    onTap: (Offset, IntSize) -> Unit,
    onTransform: (zoomFactor: Float, pan: Offset, size: IntSize) -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val downPosition = down.position
        var transformed = false
        var moved = false
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2) {
                val zoomFactor = event.calculateZoom()
                val pan = event.calculatePan()
                if (zoomFactor != 1f || pan != Offset.Zero) {
                    onTransform(zoomFactor, pan, size)
                    transformed = true
                    event.changes.forEach { it.consume() }
                }
            } else if (pressed.isEmpty()) {
                if (!transformed && !moved) {
                    val up = event.changes.firstOrNull { it.id == down.id }
                    onTap(up?.position ?: downPosition, size)
                }
                break
            } else if (!transformed) {
                val change = pressed.first()
                if ((change.position - change.previousPosition).getDistance() > viewConfiguration.touchSlop) {
                    moved = true
                }
                // 单指事件不消费：保留聊天页面纵向滚动。
            }
        }
    }
}
