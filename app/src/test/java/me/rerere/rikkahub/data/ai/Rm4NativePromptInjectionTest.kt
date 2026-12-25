package me.rerere.rikkahub.data.ai

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 原生富媒体默认能力验收：
 * - 普通纯文本模型（abilities 为空、没有任何工具）也会收到精简的富媒体生成提示；
 * - 不依赖用户手动开启富媒体，也不依赖 Function Calling / science_compute；
 * - 关闭时仍保留现有用户开关语义。
 */
class Rm4NativePromptInjectionTest {
    private val plainTextModel = Model(
        modelId = "plain-text-model",
        displayName = "纯文本模型",
        type = ModelType.CHAT,
        abilities = emptyList(),
    )
    private val assistant = Assistant(name = "默认助手", systemPrompt = "你是可靠的助手。")

    @Test
    fun `tool-less chat model gets native rich media prompt by default`() {
        assertTrue(Settings().displaySetting.enableRichUi)
        val prompt = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = null,
            tools = emptyList(),
            model = plainTextModel,
            messages = emptyList(),
        )
        assertTrue(prompt.contains("RikkaM 原生富媒体"))
        assertTrue(prompt.contains("不依赖模型供应商、Function Calling 或工具调用"))
        assertTrue(prompt.contains("```rm4-ui"))
        assertTrue(prompt.contains("science_calc"))
        assertTrue(prompt.contains("science_compute` 只是可选的高级计算工具"))
        assertFalse(plainTextModel.abilities.any { it.name.contains("TOOL") })
    }

    @Test
    fun `explicitly disabled rich media keeps legacy plain prompt behavior`() {
        val prompt = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = null,
            tools = emptyList(),
            model = plainTextModel,
            messages = emptyList(),
            enableRichUi = false,
        )
        assertFalse(prompt.contains("RikkaM 原生富媒体"))
        assertTrue(prompt.contains("你是可靠的助手。"))
    }

    @Test
    fun `non chat models are not injected with chat rich media prompt`() {
        val embedding = Model(modelId = "embed", type = ModelType.EMBEDDING, abilities = emptyList())
        val prompt = buildSystemPrompt(
            assistant = assistant,
            conversationSystemPrompt = null,
            tools = emptyList(),
            model = embedding,
            messages = emptyList(),
        )
        assertFalse(prompt.contains("RikkaM 原生富媒体"))
    }
}
