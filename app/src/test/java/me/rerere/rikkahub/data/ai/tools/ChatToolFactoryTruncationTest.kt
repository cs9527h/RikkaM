package me.rerere.rikkahub.data.ai.tools

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM4.4.0 第二轮审计：工具输出截断豁免清单。
 *
 * 内联渲染依赖完整 JSON 结构的工具（搜索结果、rich_media 信封）不得被截断成文件指针，
 * 否则本地组件读不到原始结构、会退化成普通工具步骤。
 */
class ChatToolFactoryTruncationTest {

    @Test
    fun `search and rich media envelopes are exempt from output truncation`() {
        assertTrue("search_web" in TOOLS_WITHOUT_OUTPUT_TRUNCATION)
        assertTrue("search_images" in TOOLS_WITHOUT_OUTPUT_TRUNCATION)
        assertTrue("rich_media" in TOOLS_WITHOUT_OUTPUT_TRUNCATION)
    }
}
