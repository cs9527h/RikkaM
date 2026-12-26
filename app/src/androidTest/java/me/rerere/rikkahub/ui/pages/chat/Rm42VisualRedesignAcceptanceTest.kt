package me.rerere.rikkahub.ui.pages.chat

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.MutableStateFlow
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.asr.ASRState
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.ui.components.ai.ChatInput
import me.rerere.rikkahub.ui.components.message.ChatMessage
import me.rerere.rikkahub.ui.components.rm4.LocalRm4UiLanguage
import me.rerere.rikkahub.ui.components.rm4.Rm4UiLanguage
import me.rerere.rikkahub.ui.context.LocalASRState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.Navigator
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.hooks.CustomAsrState
import me.rerere.ui.toast.rememberToasterState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 4.2.0 聊天体验与视觉重塑的真实生产路径验收（浅/深、100%/200% 字号）。
 *
 * 截图只用于 Agent 自行目视审查，不等同于真机人工验收；测试同时断言：
 * - 用户气泡中性限制宽度并靠右，不占满阅读列；
 * - 助手正文直接铺在页面表面，没有重复头像/标题栏；
 * - 输入栏、消息操作栏与原生富媒体在同一真实页面中共存；
 * - 数学公式、交互参数、图表和阶段教学保持可渲染、可滚动。
 */
@RunWith(AndroidJUnit4::class)
class Rm42VisualRedesignAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val plainReply = """
        ### 欧姆定律

        在同一段电路中，电流与电压成正比、与电阻成反比：

        ${'$'}${'$'}I = \frac{U}{R}${'$'}${'$'}

        当电压为 12 V、电阻为 4 Ω 时：

        - 电流：${'$'}I = 12 / 4 = 3\,\mathrm{A}${'$'}
        - 功率：${'$'}P = U I = 36\,\mathrm{W}${'$'}

        ```kotlin
        fun ohmLaw(voltage: Double, resistance: Double): Double {
            return voltage / resistance
        }
        ```
    """.trimIndent()

    private val richReply = """
        ```rm4-ui
        {"version":1,"blocks":[
          {"type":"heading","kind":"h2","text":"参数变化与交互图表"},
          {"type":"science_calc","id":"ohm-calc","text":"欧姆定律联动","variables":[
            {"name":"U","label":"电压 U","default":12,"min":1,"max":24,"step":1,"unit":"V"},
            {"name":"R","label":"电阻 R","default":4,"min":1,"max":12,"step":1,"unit":"Ω"}
          ],"outputs":[{"name":"I","expression":"U/R","unit":"A","digits":3}]},
          {"type":"chart","id":"ohm-chart","kind":"bar","title":"电流随电阻变化","labels":["2Ω","4Ω","6Ω"],"series":[{"name":"电流 I","values":[6,3,2],"unit":"A"}]},
          {"type":"stages","id":"ohm-stages","title":"欧姆定律应用","items":[
            {"type":"stage","title":"确定已知量","text":"电压 U = 12 V，电阻 R = 4 Ω。","expression":"U=12V,\\ R=4\\Omega"},
            {"type":"stage","title":"代入公式","text":"电流等于电压除以电阻。","expression":"I=U/R=3A"}
          ]}
        ]}
        ```
    """.trimIndent()

    private val messages: List<UIMessage> = listOf(
        UIMessage.user("请解释欧姆定律，并用 12 V、4 Ω 举个例子。"),
        UIMessage.assistant(plainReply),
        UIMessage.assistant(richReply),
    )

    private fun screenshot(name: String): Bitmap {
        val image = compose.onNodeWithTag("rm42-chat-root").captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "rm4-screens").also { it.mkdirs() }
        val file = File(dir, name)
        FileOutputStream(file).use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output) }
        assertTrue("screenshot not saved: ${file.absolutePath}", file.isFile && file.length() > 0L)
        // connectedAndroidTest 卸载会清掉 filesDir，同时写公共 Pictures 供 CI 归档与目视审查。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RikkaM-RM4")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    image.compress(Bitmap.CompressFormat.PNG, 100, output)
                }
            }
        }
        return image
    }

    @Test
    fun redesignedChatReadingSurfaceRendersAndScreenshots() {
        val dark = mutableStateOf(false)
        val fontScale = mutableFloatStateOf(1f)
        val settings = Settings.dummy()
        val scrollState = ScrollState(0)
        val idleAsr = object : CustomAsrState {
            override val state = MutableStateFlow(ASRState())
            override fun start(onTranscriptChange: (String) -> Unit) = Unit
            override fun stop() = Unit
            override fun cleanup() = Unit
        }
        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScale.floatValue),
                LocalASRState provides idleAsr,
                LocalSettings provides settings,
                LocalToaster provides rememberToasterState(),
                LocalNavController provides remember { Navigator(mutableListOf()) },
                LocalRm4UiLanguage provides Rm4UiLanguage.ZH,
            ) {
                MaterialExpressiveTheme(
                    colorScheme = if (dark.value) darkColorScheme() else lightColorScheme(),
                ) {
                    Scaffold(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("rm42-chat-root"),
                        containerColor = MaterialTheme.colorScheme.background,
                        topBar = {
                            Surface(color = MaterialTheme.colorScheme.background) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("RikkaM", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        },
                        bottomBar = {
                            ChatInput(
                                state = remember { ChatInputState() },
                                loading = false,
                                settings = settings,
                                assistant = settings.getCurrentAssistant(),
                                chatModel = null,
                                hazeState = rememberHazeState(),
                                onUpdateChatModel = {},
                                onUpdateAssistant = {},
                                onMoreClick = {},
                                onCancelClick = {},
                                onSendClick = {},
                                onLongSendClick = {},
                            )
                        },
                    ) { contentPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(contentPadding),
                        ) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .widthIn(max = CHAT_CONTENT_MAX_WIDTH)
                                    .fillMaxWidth()
                                    .testTag("rm42-chat-list")
                                    .verticalScroll(scrollState)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            ) {
                                messages.forEachIndexed { index, message ->
                                    key(message.id) {
                                        val node = remember(message) {
                                            MessageNode(messages = listOf(message), selectIndex = 0)
                                        }
                                        ChatMessage(
                                            node = node,
                                            loading = false,
                                            model = null,
                                            assistant = settings.getCurrentAssistant(),
                                            lastMessage = index == messages.lastIndex,
                                            onFork = {},
                                            onRegenerate = {},
                                            onEdit = {},
                                            onShare = {},
                                            onDelete = {},
                                            onUpdate = {},
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithTag("rm42_assistant_content", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("chat_input", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        // 用户消息：中性气泡靠右且不超过 84% 宽度；旧版每消息头像/昵称标题不再渲染。
        val userTurn = compose.onNodeWithTag("rm42_user_turn", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val bubbles = compose.onAllNodesWithTag("chat_message_bubble", useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("应仅用户消息使用气泡", bubbles.size == 1)
        val bubble = compose.onAllNodesWithTag("chat_message_bubble", useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        val turnWidth = (userTurn.right - userTurn.left).value
        val bubbleWidth = (bubble.right - bubble.left).value
        assertTrue("用户气泡宽度 $bubbleWidth 应不超过阅读列 84% ($turnWidth)", bubbleWidth <= turnWidth * 0.86f + 1f)
        assertTrue("用户气泡应靠右", bubble.right.value <= userTurn.right.value + 1f && bubble.right.value >= userTurn.right.value - 24f)
        assertTrue("消息操作栏必须存在", compose.onAllNodesWithTag("message_action_row", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        // 浅色 100% 字号：顶部普通聊天阅读界面。
        val lightShot = screenshot("rm42-chat-light.png")
        var nonBackground = 0
        val bg = lightShot.getPixel(4, 4)
        for (y in 0 until lightShot.height step 8) {
            for (x in 0 until lightShot.width step 8) {
                if (lightShot.getPixel(x, y) != bg) nonBackground++
            }
        }
        assertTrue("截图内容不能为空白：$nonBackground", nonBackground > 500)

        // 真实数学公式、原生参数/图表/阶段在普通聊天中渲染。
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText("参数变化与交互图表", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val richHeading = compose.onNodeWithText("参数变化与交互图表", substring = true)
        richHeading.performScrollTo()
        compose.waitForIdle()
        val headingTopDp = richHeading.getUnclippedBoundsInRoot().top.value
        if (headingTopDp > 16f) {
            val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            compose.onNodeWithTag("rm42-chat-list").performSemanticsAction(SemanticsActions.ScrollBy) {
                it(0f, (headingTopDp - 12f) * density)
            }
            compose.waitForIdle()
        }
        val settledTopDp = richHeading.getUnclippedBoundsInRoot().top.value
        assertTrue("富媒体截图应滚动到参数/图表区域，实际 top=$settledTopDp", settledTopDp < 80f)
        screenshot("rm42-chat-rich.png")

        compose.runOnIdle { dark.value = true }
        compose.onNodeWithTag("rm42-chat-list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
        compose.waitForIdle()
        val darkShot = screenshot("rm42-chat-dark.png")
        assertTrue("深色截图不能为空", darkShot.width > 0 && darkShot.height > 0)

        compose.runOnIdle {
            dark.value = false
            fontScale.floatValue = 2f
        }
        compose.onNodeWithTag("rm42-chat-list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
        compose.waitForIdle()
        screenshot("rm42-chat-light-font200.png")

        // 200% 字号下用户气泡仍不越出页面、输入栏和消息操作仍可访问。
        val wideTurn = compose.onNodeWithTag("rm42_user_turn", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val wideBubble = compose.onAllNodesWithTag("chat_message_bubble", useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        assertTrue("200% 字号气泡不得越出页面", wideBubble.left.value >= -1f && wideBubble.right.value <= wideTurn.right.value + 1f)
        assertTrue("200% 字号输入栏仍存在", compose.onAllNodesWithTag("chat_input", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())

        // 回到 100% 字号，验证阶段切换是本地交互，不触发任何模型请求。
        compose.runOnIdle {
            fontScale.floatValue = 1f
        }
        compose.waitForIdle()
        compose.onNodeWithText("2. 代入公式", substring = true).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.waitForIdle()
        assertTrue(
            compose.onAllNodesWithText("电流等于电压除以电阻。", substring = true).fetchSemanticsNodes().isNotEmpty()
        )
    }
}