package me.rerere.rikkahub.ui.components.rm4

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration

/**
 * 富媒体组件内置操作文案的语言策略。
 *
 * 生产环境跟随系统/应用资源配置：中文环境显示中文，其余语言回退英文，避免英文界面混入中文操作标签。
 * 仪器化测试可显式覆盖，确保中文语义断言与英文界面截图都在确定的语言下运行。
 */
enum class Rm4UiLanguage { SYSTEM, ZH, EN }

val LocalRm4UiLanguage = staticCompositionLocalOf { Rm4UiLanguage.SYSTEM }

@Composable
internal fun rm4UiText(zh: String, en: String): String {
    val locale = LocalConfiguration.current.locales[0]
    val chinese = when (LocalRm4UiLanguage.current) {
        Rm4UiLanguage.ZH -> true
        Rm4UiLanguage.EN -> false
        Rm4UiLanguage.SYSTEM -> locale.language.startsWith("zh", ignoreCase = true)
    }
    return if (chinese) zh else en
}
