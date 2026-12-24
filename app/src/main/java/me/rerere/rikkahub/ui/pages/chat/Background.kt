package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getCurrentAssistant

@Composable
fun AssistantBackground(setting: Settings, modifier: Modifier) {
    val assistant = setting.getCurrentAssistant()
    val backgroundColor = MaterialTheme.colorScheme.surface
    if (assistant.useGradientBackground) {
        Box(modifier = modifier) {
            MeshGradientBackground(modifier = Modifier.fillMaxSize())
            // 渐变背景上叠一层可读性遮罩：保留色彩氛围，同时保证正文/状态文字与图例的对比度。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                backgroundColor.copy(alpha = 0.46f),
                                backgroundColor.copy(alpha = 0.58f),
                                backgroundColor.copy(alpha = 0.68f),
                            )
                        )
                    )
            )
        }
        return
    }
    if (assistant.background != null) {
        val backgroundOpacity = assistant.backgroundOpacity.coerceIn(0f, 1f)
        Box(modifier = modifier) {
            AsyncImage(
                model = assistant.background,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(backgroundOpacity)
            )

            // 全屏渐变遮罩
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                backgroundColor.copy(alpha = 0.36f),
                                backgroundColor.copy(alpha = 0.66f)
                            )
                        )
                    )
            )
        }
    }
}
