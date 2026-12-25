package me.rerere.ai.util

import android.util.Log

/** 请求体可能含聊天、文件和凭据。默认不构造日志文本。 */
internal inline fun logRequestBody(tag: String, name: String, body: () -> String) {
    if (ResponseContentLogGate.isEnabled()) Log.i(tag, "$name: ${body()}")
}

/** 仅供测试显式打开。调试构建也默认关闭正文日志。 */
internal object ResponseContentLogGate {
    var isEnabled: () -> Boolean = { false }
}

/** 流式事件、模型回复和工具参数使用同一隐私边界。 */
internal inline fun logResponseContent(tag: String, message: () -> String) {
    if (ResponseContentLogGate.isEnabled()) Log.d(tag, message())
}
