package me.rerere.rikkahub.data.ai.mcp

import android.content.Context
import androidx.core.net.toUri
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.sse.SSE
import io.ktor.serialization.kotlinx.json.json
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.util.mcpUnavailableMessage
import me.rerere.oauth.CustomTabsOAuthAuthorizationLauncher
import me.rerere.oauth.OAuthHttpClient
import me.rerere.oauth.OAuthLoopbackCallbackServer
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.ai.execution.ExecutionBackend
import me.rerere.rikkahub.data.ai.execution.ExecutionCapabilities
import me.rerere.rikkahub.data.ai.execution.ExecutionErrorCode
import me.rerere.rikkahub.data.ai.execution.ExecutionOutcome
import me.rerere.rikkahub.data.ai.execution.ExecutionRequest
import me.rerere.rikkahub.data.ai.execution.RemoteConnectionState
import me.rerere.rikkahub.data.ai.execution.RemoteExecutionPolicy
import me.rerere.rikkahub.data.ai.execution.RemoteMcpExecutionAdapter
import me.rerere.rikkahub.data.ai.execution.UnifiedExecutionGateway
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.files.saveUploadFromBytes
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.utils.FeatureUsageRecorder
import me.rerere.rikkahub.utils.JsonInstant
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

/**
 * MCP 子系统的公共入口。
 *
 * 这里仅协调配置、OAuth、连接注册表与 UI 内容转换；单个服务器的连接状态机由
 * [McpSessionRegistry] 管理，OAuth 协议细节由 [McpOAuthCoordinator] 管理。
 */
class McpManager(
    private val settingsStore: SettingsStore,
    private val appScope: AppScope,
    private val filesManager: FilesManager,
) {
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followSslRedirects(true)
        .followRedirects(true)
        .build()

    private val httpClient = HttpClient(OkHttp) {
        engine {
            preconfigured = okHttpClient
        }
        install(ContentNegotiation) {
            json(Json {
                prettyPrint = true
                isLenient = true
            })
        }
        install(SSE)
    }

    private val statusStore = McpStatusStore()
    private val oauthCallbackServer = OAuthLoopbackCallbackServer(
        port = MCP_OAUTH_CALLBACK_PORT,
        callbackPath = MCP_OAUTH_CALLBACK_PATH,
    )
    private val oauthCoordinator = McpOAuthCoordinator(
        settingsStore = settingsStore,
        appScope = appScope,
        oauthClient = OAuthHttpClient(okHttpClient),
        discoveryClient = McpOAuthDiscoveryClient(okHttpClient),
        callbackServer = oauthCallbackServer,
        authorizationLauncher = CustomTabsOAuthAuthorizationLauncher,
        updateStatus = statusStore::update,
    )
    private val sessionRegistry = McpSessionRegistry(
        settingsStore = settingsStore,
        appScope = appScope,
        httpClient = httpClient,
        oauthCoordinator = oauthCoordinator,
        statusStore = statusStore,
    )

    init {
        appScope.launch {
            settingsStore.settingsFlow
                .map { settings -> settings.mcpServers }
                .distinctUntilChanged()
                .collect(sessionRegistry::reconcile)
        }
    }

    val syncingStatus: StateFlow<Map<Uuid, McpStatus>>
        get() = statusStore.status

    fun getClient(config: McpServerConfig): Client? = sessionRegistry.getClient(config.id)

    fun getStatus(config: McpServerConfig): Flow<McpStatus> = sessionRegistry.getStatus(config.id)

    fun getAllAvailableTools(assistant: Assistant): List<Triple<Uuid, String, McpTool>> {
        val settings = settingsStore.settingsFlow.value
        return settings.mcpServers
            .filter {
                // 三个条件缺一不可：用户启用、助手引用、当前真的连上了。
                // 仅有历史工具表（例如上次连接残留 / 待授权 / 待配置）不算可用。
                it.commonOptions.enable &&
                    it.id in assistant.mcpServers &&
                    sessionRegistry.isConnected(it.id)
            }
            .flatMap { server ->
                server.commonOptions.tools
                    .filter { tool -> tool.enable }
                    .map { tool -> Triple(server.id, server.commonOptions.name, tool) }
            }
    }

    suspend fun callTool(serverId: Uuid, toolName: String, args: JsonObject): List<UIMessagePart> {
        // #638 feature_use_count：只记「调用了 MCP 工具」这个固定分类，不记服务器名/工具名
        FeatureUsageRecorder.record(FeatureUsageRecorder.FeatureUse.MCP_TOOL)
        var mappedParts: List<UIMessagePart>? = null
        var callFailure: Throwable? = null
        val serverName = settingsStore.settingsFlow.value.mcpServers
            .firstOrNull { it.id == serverId }
            ?.commonOptions?.name
            .orEmpty()
            .ifBlank { "MCP" }
        val adapter = RemoteMcpExecutionAdapter(
            adapterId = toolName,
            capabilities = ExecutionCapabilities(
                backend = ExecutionBackend.REMOTE_MCP,
                supportsCancel = false,
                supportsTimeout = true,
                requiresNetwork = true,
                requiresUserApproval = false,
                maxOutputChars = REMOTE_MCP_MAX_OUTPUT_CHARS,
            ),
            policy = RemoteExecutionPolicy(
                timeoutMs = REMOTE_MCP_TIMEOUT_MS,
                maxOutputChars = REMOTE_MCP_MAX_OUTPUT_CHARS,
                permissionLabel = serverName,
            ),
            connectionState = {
                if (sessionRegistry.isConnected(serverId)) RemoteConnectionState.READY
                else RemoteConnectionState.DISCONNECTED
            },
            call = { _, _ ->
                val result = try {
                    sessionRegistry.callTool(serverId, toolName, args)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    callFailure = e
                    throw e
                }
                mappedParts = result.content.map { content ->
                    when (content) {
                        is TextContent -> UIMessagePart.Text(content.text)
                        is ImageContent -> convertImageContentToFilePart(content)
                        else -> UIMessagePart.Text(JsonInstant.encodeToString(content))
                    }
                }
                result.content.joinToString("\n") { content ->
                    when (content) {
                        is TextContent -> content.text
                        is ImageContent -> "[image ${content.mimeType}]"
                        else -> JsonInstant.encodeToString(content)
                    }
                }
            },
        )
        val outcome = UnifiedExecutionGateway(listOf(adapter)).execute(
            toolName = toolName,
            request = ExecutionRequest(
                requestId = "mcp-" + Uuid.random().toString().replace("-", ""),
                toolName = toolName,
                argumentsJson = args.toString(),
                timeoutMs = REMOTE_MCP_TIMEOUT_MS,
                maxOutputChars = REMOTE_MCP_MAX_OUTPUT_CHARS,
            ),
        )
        return resolveMcpToolCallOutcome(outcome, mappedParts, callFailure, toolName)
    }

    suspend fun addClient(config: McpServerConfig) = sessionRegistry.addClient(config)

    suspend fun removeClient(config: McpServerConfig) = sessionRegistry.removeClient(config)

    suspend fun syncAll() = sessionRegistry.syncAll()

    fun startAuthorization(config: McpServerConfig, context: Context) {
        oauthCoordinator.startAuthorization(config, context)
    }

    fun cancelAuthorization(config: McpServerConfig) {
        oauthCoordinator.cancelAuthorization(config.id)
    }

    suspend fun clearAuthorization(config: McpServerConfig) {
        val freshConfig = oauthCoordinator.clearAuthorization(config)
        sessionRegistry.addClient(freshConfig)
    }

    private suspend fun convertImageContentToFilePart(image: ImageContent): UIMessagePart.Image {
        val bytes = Base64.decode(image.data)
        val extension = android.webkit.MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(image.mimeType) ?: "bin"
        val entity = filesManager.saveUploadFromBytes(
            bytes = bytes,
            displayName = "mcp_image.$extension",
            mimeType = image.mimeType,
        )
        return UIMessagePart.Image(url = filesManager.getFile(entity).toUri().toString())
    }
    private companion object {
        const val REMOTE_MCP_TIMEOUT_MS = 120_000L
        const val REMOTE_MCP_MAX_OUTPUT_CHARS = 200_000
    }

}

/**
 * 把统一执行网关的 MCP 结果映射回模型可见内容。
 *
 * 成功但被网关截断时只返回截断后的文本；失败时优先重抛真实异常（取消原样传播），
 * 连接不可用/未授权则返回稳定提示，避免把内部地址和状态回显给模型。
 */
internal fun resolveMcpToolCallOutcome(
    outcome: ExecutionOutcome,
    mappedParts: List<UIMessagePart>?,
    callFailure: Throwable?,
    toolName: String,
): List<UIMessagePart> = when (outcome) {
    is ExecutionOutcome.Success -> {
        if (!outcome.truncated) mappedParts.orEmpty()
        else listOf(UIMessagePart.Text(outcome.output))
    }

    is ExecutionOutcome.Failure -> {
        if (callFailure is McpClientUnavailableException) {
            // 连接断了是可直接行动的失败，不把异常 message（含内部地址/状态）回显给模型。
            listOf(UIMessagePart.Text(mcpUnavailableMessage(toolName)))
        } else if (callFailure != null) {
            throw callFailure
        } else if (outcome.error.code == ExecutionErrorCode.CANCELLED) {
            throw CancellationException(outcome.error.message)
        } else if (outcome.error.code == ExecutionErrorCode.NOT_AVAILABLE ||
            outcome.error.code == ExecutionErrorCode.PERMISSION_DENIED
        ) {
            // 连接断开或待授权时不把内部地址/状态回显给模型。
            listOf(UIMessagePart.Text(mcpUnavailableMessage(toolName)))
        } else {
            throw IllegalStateException(outcome.error.message)
        }
    }
}
