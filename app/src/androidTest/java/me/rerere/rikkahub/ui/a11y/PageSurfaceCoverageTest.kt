package me.rerere.rikkahub.ui.a11y

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.rerere.asr.ASRState
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalSharedTransitionScope
import me.rerere.rikkahub.ui.context.LocalTTSState
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.CustomAsrState
import me.rerere.rikkahub.ui.hooks.CustomTtsState
import me.rerere.rikkahub.ui.pages.assistant.AssistantPage
import me.rerere.rikkahub.ui.pages.backup.BackupPage
import me.rerere.rikkahub.ui.pages.extensions.ExtensionsPage
import me.rerere.rikkahub.ui.pages.history.HistoryPage
import me.rerere.rikkahub.ui.pages.parallel.ParallelAnswerPage
import me.rerere.rikkahub.ui.pages.search.SearchPage
import me.rerere.rikkahub.ui.pages.setting.SettingAboutPage
import me.rerere.rikkahub.ui.pages.setting.SettingPage
import me.rerere.rikkahub.ui.pages.stats.StatsPage
import me.rerere.tts.model.PlaybackState
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * RM3-001：关键页面的**真实渲染**验收。
 *
 * 与 [VisualThemeAcceptanceTest]（配色样例）和 [LargeFontPageCoverageTest]（单组件语义）不同，
 * 这里渲染的是页面本身：页面用真实的 `koinViewModel()` 与真实 Koin 图，在浅色/深色、
 * 100%/200% 字号四种组合下都必须能渲染出有内容的界面。
 *
 * 断言口径是像素而不是截图文件：截图会随主题微调过期，而「渲染结果不是空白」
 * 是稳定的回归信号——页面崩溃、主题没接上、字号放大后整屏变空都会在这里变红。
 */
@RunWith(AndroidJUnit4::class)
class PageSurfaceCoverageTest {

    @get:Rule val compose = createComposeRule()

    private val idleAsr = object : CustomAsrState {
        override val state: StateFlow<ASRState> = MutableStateFlow(ASRState())
        override fun start(onTranscriptChange: (String) -> Unit) = error("no microphone in fixture")
        override fun stop() = Unit
        override fun cleanup() = Unit
    }

    private val idleTts = object : CustomTtsState {
        override val isAvailable: StateFlow<Boolean> = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
        override val error: StateFlow<String?> = MutableStateFlow(null)
        override val currentChunk: StateFlow<Int> = MutableStateFlow(0)
        override val totalChunks: StateFlow<Int> = MutableStateFlow(0)
        override val playbackState: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
        override fun speak(text: String, flushCalled: Boolean) = Unit
        override fun stop() = Unit
        override fun pause() = Unit
        override fun resume() = Unit
        override fun skipNext() = Unit
        override fun fastForward(ms: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun cleanup() = Unit
    }

    /**
     * 同一个测试里只调用一次 setContent：ComposeTestRule 不允许重复 setContent。
     * 主题与字号通过可变状态切换，既避免为四种组合重建 Activity，也覆盖真实的主题/字号重排。
     * 页面里的 heroAnimation 依赖真实路由提供的作用域，这里用 SharedTransitionLayout +
     * AnimatedContent 还原同一套 CompositionLocal，而不是给页面打测试专用分支。
     */
    private fun renderMatrix(name: String, page: @Composable () -> Unit) {
        var dark by mutableStateOf(false)
        var fontScale by mutableFloatStateOf(1f)
        compose.setContent {
            val base = LocalDensity.current
            SharedTransitionLayout {
                AnimatedContent(
                    targetState = dark to fontScale,
                    transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                    label = "page-surface-matrix",
                ) { (isDark, scale) ->
                    CompositionLocalProvider(
                        LocalDensity provides Density(base.density, fontScale = scale),
                        LocalSettings provides Settings.dummy(),
                        LocalNavController provides remember {
                            Navigator(mutableStateListOf<NavKey>(Screen.Setting))
                        },
                        LocalToaster provides rememberToasterState(),
                        LocalASRState provides idleAsr,
                        LocalTTSState provides idleTts,
                        LocalSharedTransitionScope provides this@SharedTransitionLayout,
                        LocalNavAnimatedContentScope provides this,
                    ) {
                        MaterialExpressiveTheme(
                            colorScheme = if (isDark) darkColorScheme() else lightColorScheme(),
                        ) {
                            Box(Modifier.fillMaxSize()) { page() }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        listOf(false to 1f, true to 1f, false to 2f, true to 2f).forEach { (isDark, scale) ->
            compose.runOnIdle {
                dark = isDark
                fontScale = scale
            }
            compose.waitForIdle()
            assertRenderedSomething("$name（${if (isDark) "深色" else "浅色"} ${scale}x 字号）")
        }
    }

    /** 渲染结果必须有内容：颜色种类太少说明整屏空白、主题没接上或内容被裁掉。 */
    private fun assertRenderedSomething(what: String) {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val distinct = buildSet {
            for (y in 0 until pixels.height step 4) {
                for (x in 0 until pixels.width step 4) {
                    add(pixels[x, y].value)
                }
            }
        }
        assertTrue(
            "$what 渲染结果几乎空白（只有 ${distinct.size} 种颜色），页面可能崩溃、主题未接入或内容被裁切",
            distinct.size >= 3,
        )
    }

    private fun assertMatrix(name: String, page: @Composable () -> Unit) {
        renderMatrix(name, page)
    }

    @Test
    fun settingPageRendersInEveryThemeAndFontScale() = assertMatrix("设置页") { SettingPage() }

    // 4.4.0 正式包回归：关于页此前未在真实页面上做渲染验收，下载进度文案的非法 % 转义会让
    // String.format 抛异常并闪退；这里在不 mock 依赖的情况下渲染真实页面，覆盖初始/下载状态入口。
    @Test
    fun settingAboutPageRendersInEveryThemeAndFontScale() = assertMatrix("关于页") { SettingAboutPage() }

    @Test
    fun assistantPageRendersInEveryThemeAndFontScale() = assertMatrix("助手管理页") { AssistantPage() }

    @Test
    fun extensionsPageRendersInEveryThemeAndFontScale() = assertMatrix("扩展管理页") { ExtensionsPage() }

    @Test
    fun statsPageRendersInEveryThemeAndFontScale() = assertMatrix("统计页") { StatsPage() }

    @Test
    fun backupPageRendersInEveryThemeAndFontScale() = assertMatrix("备份页") { BackupPage() }

    @Test
    fun historyPageRendersInEveryThemeAndFontScale() = assertMatrix("历史会话页") { HistoryPage() }

    // RM3-001：此前缺口明确列出设置、搜索、并行回答三个关键页面；设置页已有上方用例，
    // 这里补齐搜索页与并行回答页在浅/深色 × 100%/200% 下的真实渲染验收。
    @Test
    fun searchPageRendersInEveryThemeAndFontScale() = assertMatrix("搜索页") { SearchPage() }

    @Test
    fun parallelAnswerPageRendersInEveryThemeAndFontScale() = assertMatrix("并行回答页") { ParallelAnswerPage() }
}
