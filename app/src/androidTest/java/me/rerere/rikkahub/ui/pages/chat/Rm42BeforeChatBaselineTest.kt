package me.rerere.rikkahub.ui.pages.chat

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.MutableStateFlow
import me.rerere.ai.ui.UIMessage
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

/** 4.1.1 master 基线：与 4.2.0 验收测试同场景、同设备、同字号、同主题的真实截图对照，不参与 PR。 */
@RunWith(AndroidJUnit4::class)
class Rm42BeforeChatBaselineTest {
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
        val image = compose.onNodeWithTag("rm4-before-chat-root").captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "rm4-screens").also { it.mkdirs() }
        val file = File(dir, name)
        FileOutputStream(file).use { output -> image.compress(Bitmap.CompressFormat.PNG, 100, output) }
        assertTrue("screenshot not saved: ${file.absolutePath}", file.isFile && file.length() > 0L)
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
    fun baselineChatScreenshotsFromMaster() {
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
                            .testTag("rm4-before-chat-root"),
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
                                    .testTag("rm4-before-chat-list")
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
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithTag("chat_input", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("欧姆定律", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        screenshot("rm421-before-chat-light.png")
        compose.onNodeWithText("确定已知量", substring = true).performScrollTo()
        compose.waitForIdle()
        screenshot("rm421-before-chat-rich.png")
        compose.runOnIdle { dark.value = true }
        compose.onNodeWithTag("rm4-before-chat-list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
        compose.waitForIdle()
        screenshot("rm421-before-chat-dark.png")
        compose.runOnIdle {
            dark.value = false
            fontScale.floatValue = 2f
        }
        compose.onNodeWithTag("rm4-before-chat-list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
        compose.waitForIdle()
        screenshot("rm421-before-chat-light-font200.png")
    }
}