package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.ui.theme.Rm42Design

/**
 * 宽屏（平板 / 折叠屏展开 / 横屏）下聊天内容的宽度上限。
 *
 * 不限制的话，1280dp 宽的平板上正文一行能排到 100 多个汉字，
 * 阅读时眼睛要横跨整屏；输入框和消息区也会一人一个宽度、对不齐。
 * 4.2 阅读优先：限制正文行宽，平板上也能保持舒适行长。
 */
internal val CHAT_CONTENT_MAX_WIDTH = Rm42Design.readingMaxWidth
