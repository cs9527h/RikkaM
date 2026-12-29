package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import me.rerere.ai.core.Tool
import me.rerere.rikkahub.data.ai.UsageTag
import me.rerere.rikkahub.data.ai.rm4.Rm4Budget
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.repository.MediaCreationRepository
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.isFloatingChatWindowOn
import me.rerere.rikkahub.phoneuse.isPhoneUseCheckedInSystem
import me.rerere.rikkahub.service.MediaCreationService
import me.rerere.tts.provider.TTSManager
import okhttp3.OkHttpClient

class LocalTools(
    private val context: Context,
    private val eventBus: AppEventBus,
    private val ttsManager: TTSManager,
    private val settingsStore: SettingsStore,
    private val phoneUseManager: PhoneUseManager,
    private val filesManager: FilesManager,
    private val okHttpClient: OkHttpClient,
    private val mediaCreationService: MediaCreationService,
    private val mediaCreationRepository: MediaCreationRepository,
) {
    val javascriptTool by lazy { buildJavascriptTool() }

    val timeTool by lazy { buildTimeInfoTool() }

    val clipboardTool by lazy { buildClipboardTool(context) }

    val ttsTool by lazy { buildTextToSpeechTool(eventBus, ttsManager, settingsStore) }

    val askUserTool by lazy { buildAskUserTool() }

    val screenTimeTool by lazy { buildScreenTimeTool(context, eventBus) }

    val calendarQueryTool by lazy { buildCalendarQueryTool(context) }

    val calendarCreateTool by lazy { buildCalendarCreateTool(context) }

    val chartDisplayTool by lazy { buildChartDisplayTool() }

    val scienceTool by lazy { buildScienceComputeTool() }

    val richMediaTool by lazy { buildRichMediaTool() }

    val sequentialThinkingTool by lazy { buildSequentialThinkingTool() }

    val documentExportTool by lazy { buildDocumentExportTool(filesManager) }

    val phoneUseTool by lazy {
        buildPhoneUseTool(
            ownPackageName = context.packageName,
            manager = phoneUseManager,
            isFloatingWindowOn = { isFloatingChatWindowOn(context, settingsStore.settingsFlow.value) },
            isCheckedInSystem = { isPhoneUseCheckedInSystem(context) },
            saveScreenshot = { bytes ->
                filesManager.createChatFilesByByteArrays(
                    byteArrays = listOf(bytes),
                    displayName = "screenshot.jpg",
                    mimeType = "image/jpeg",
                ).first().toString()
            },
        )
    }

    fun getTools(
        options: List<LocalToolOption>,
        mediaBudget: Rm4Budget? = null,
        requireImageApproval: Boolean = true,
        imageUsageTag: UsageTag? = null,
        richMediaEnabled: Boolean = true,
    ): List<Tool> {
        val tools = mutableListOf<Tool>()
        if (options.contains(LocalToolOption.JavascriptEngine)) {
            tools.add(javascriptTool)
        }
        if (options.contains(LocalToolOption.TimeInfo)) {
            tools.add(timeTool)
        }
        if (options.contains(LocalToolOption.Clipboard)) {
            tools.add(clipboardTool)
        }
        if (options.contains(LocalToolOption.Tts)) {
            tools.add(ttsTool)
        }
        if (options.contains(LocalToolOption.AskUser)) {
            tools.add(askUserTool)
        }
        if (options.contains(LocalToolOption.ScreenTime)) {
            tools.add(screenTimeTool)
        }
        if (options.contains(LocalToolOption.Calendar)) {
            tools.add(calendarQueryTool)
            tools.add(calendarCreateTool)
        }
        if (options.contains(LocalToolOption.ChartDisplay)) {
            tools.add(chartDisplayTool)
        }
        if (options.contains(LocalToolOption.ScienceEngine)) {
            tools.add(scienceTool)
        }
        // 富媒体插件受全局总开关二次门控：助手勾选但全局关闭时，工具定义与说明都不进模型上下文。
        if (options.contains(LocalToolOption.RichMedia) && richMediaEnabled) {
            tools.add(richMediaTool)
        }
        if (options.contains(LocalToolOption.SequentialThinking)) {
            tools.add(sequentialThinkingTool)
        }
        if (options.contains(LocalToolOption.DocumentExport)) {
            tools.add(documentExportTool)
        }
        if (options.contains(LocalToolOption.ImageGeneration)) {
            tools.add(
                buildGenerateImageTool(
                    context, settingsStore, filesManager, okHttpClient,
                    mediaCreationService, mediaCreationRepository, mediaBudget,
                    requireApproval = requireImageApproval,
                    usageTag = imageUsageTag,
                )
            )
        }
        if (options.contains(LocalToolOption.ImageEdit)) {
            tools.add(
                buildEditImageTool(
                    context, settingsStore, filesManager, okHttpClient,
                    mediaCreationService, mediaCreationRepository, mediaBudget,
                    requireApproval = requireImageApproval,
                    usageTag = imageUsageTag,
                )
            )
        }
        // 不支持的渠道和系统版本上，之前在别处开过（比如导入的备份）也不提供
        if (options.contains(LocalToolOption.PhoneUse) && PhoneUseManager.isSupported) {
            tools.add(phoneUseTool)
        }
        return tools
    }
}
