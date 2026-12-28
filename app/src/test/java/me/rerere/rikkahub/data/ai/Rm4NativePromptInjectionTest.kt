package me.rerere.rikkahub.data.ai

import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.data.ai.rm4.Rm4RichUiPrompt
import me.rerere.rikkahub.data.model.Assistant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM4.4.0：普通聊天默认不再注入完整富媒体生成协议；只有用户主动开启声明式兼容模式时，
 * 才在 CHAT 模型上注入稳定的精简版 rm4-ui 提示词。
 */
class Rm4NativePromptInjectionTest {

    private val chatModel = Model(modelId = "model1", displayName = "Model 1", type = ModelType.CHAT)
    private val imageModel = Model(modelId = "model1", displayName = "Model 1", type = ModelType.IMAGE)

    private fun systemPrompt(
        model: Model = chatModel,
        enableRichUi: Boolean = true,
        declarativeCompat: Boolean = false,
    ): String = buildSystemPrompt(
        assistant = Assistant(),
        conversationSystemPrompt = null,
        tools = emptyList(),
        model = model,
        messages = emptyList(),
        enableRichUi = enableRichUi,
        richMediaDeclarativeCompat = declarativeCompat,
    )

    @Test
    fun `plain chat does not inject rich media protocol by default`() {
        val system = systemPrompt()

        assertFalse(
            "默认开启富媒体插件时，普通聊天也不应注入完整 rm4-ui 生成协议",
            system.contains(Rm4RichUiPrompt.build()),
        )
        assertFalse(system.contains("```rm4-ui"))
    }

    @Test
    fun `declarative compat mode injects the stable rm4-ui prompt for chat models`() {
        val system = systemPrompt(declarativeCompat = true)

        assertTrue(
            "开启声明式兼容模式后，CHAT 模型应收到精简版 rm4-ui 协议说明",
            system.contains(Rm4RichUiPrompt.build()),
        )
    }

    @Test
    fun `declarative compat mode does not inject for non chat models`() {
        val system = systemPrompt(model = imageModel, declarativeCompat = true)

        assertFalse(system.contains("```rm4-ui"))
    }

    @Test
    fun `master switch off disables declarative rich media injection`() {
        val system = systemPrompt(enableRichUi = false, declarativeCompat = true)

        assertFalse(system.contains("```rm4-ui"))
    }
}
