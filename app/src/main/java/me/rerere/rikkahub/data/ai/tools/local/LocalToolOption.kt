package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed class LocalToolOption {
    @Serializable
    @SerialName("javascript_engine")
    data object JavascriptEngine : LocalToolOption()

    @Serializable
    @SerialName("time_info")
    data object TimeInfo : LocalToolOption()

    @Serializable
    @SerialName("clipboard")
    data object Clipboard : LocalToolOption()

    @Serializable
    @SerialName("tts")
    data object Tts : LocalToolOption()

    @Serializable
    @SerialName("ask_user")
    data object AskUser : LocalToolOption()

    @Serializable
    @SerialName("screen_time")
    data object ScreenTime : LocalToolOption()

    @Serializable
    @SerialName("calendar")
    data object Calendar : LocalToolOption()

    @Serializable
    @SerialName("chart_display")
    data object ChartDisplay : LocalToolOption()

    /** RM4：通用科学计算、矩阵、微积分、单位量纲与绘图采样的本地确定性工具。 */
    @Serializable
    @SerialName("science_engine")
    data object ScienceEngine : LocalToolOption()

    @Serializable
    @SerialName("phone_use")
    data object PhoneUse : LocalToolOption()

    @Serializable
    @SerialName("sequential_thinking")
    data object SequentialThinking : LocalToolOption()

    @Serializable
    @SerialName("document_export")
    data object DocumentExport : LocalToolOption()

    /** RM4：通过用户配置的媒体生成提供商生成图片，并直接嵌入聊天。 */
    @Serializable
    @SerialName("image_generation")
    data object ImageGeneration : LocalToolOption()

    /** RM4：参考输入图片做图像编辑，并直接嵌入聊天。 */
    @Serializable
    @SerialName("image_edit")
    data object ImageEdit : LocalToolOption()

    /** RM4.4.0：统一富媒体插件入口；模型按需调用，结构化结果由原生 Compose 组件本地渲染。 */
    @Serializable
    @SerialName("rich_media")
    data object RichMedia : LocalToolOption()
}
