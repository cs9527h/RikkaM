package me.rerere.rikkahub.ui.pages.assistant.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.provider.Currency
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.ai.rm4.Rm4RoutingMode
import me.rerere.rikkahub.ui.components.ai.ModelField
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.ReasoningButton
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.TagsInput
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.hooks.heroAnimation
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.ui.components.Select
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.math.roundToInt
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.model.Tag as DataTag

@Composable
fun AssistantBasicPage(id: String) {
    val vm: AssistantDetailVM = koinViewModel(
        parameters = {
            parametersOf(id)
        }
    )
    val assistant = vm.assistant.collectAsStateWithLifecycle().value
    val providers by vm.providers.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val workspaces by vm.workspaces.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(stringResource(R.string.assistant_page_tab_basic))
                },
                navigationIcon = {
                    BackButton()
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        AssistantBasicContent(
            innerPadding = innerPadding,
            assistant = assistant,
            providers = providers,
            tags = tags,
            workspaces = workspaces,
            onUpdate = { vm.update(assistant, it) },
            vm = vm
        )
    }
}

@Composable
internal fun AssistantBasicContent(
    innerPadding: PaddingValues,
    assistant: Assistant,
    providers: List<me.rerere.ai.provider.ProviderSetting>,
    tags: List<DataTag>,
    workspaces: List<WorkspaceEntity>,
    onUpdate: (Assistant) -> Unit,
    vm: AssistantDetailVM
) {
    val modelListState = rememberModelListState(
        modelId = assistant.chatModelId,
        providers = providers,
        type = ModelType.CHAT,
    )
    ModelListSheet(
        state = modelListState,
        onSelect = { onUpdate(assistant.copy(chatModelId = it.id)) },
    )
    val fallbackModelListState = rememberModelListState(
        modelId = assistant.fallbackModelId,
        providers = providers,
        type = ModelType.CHAT,
    )
    ModelListSheet(
        state = fallbackModelListState,
        onSelect = { onUpdate(assistant.copy(fallbackModelId = it.id)) },
    )
    val routingPreferredState = rememberModelListState(
        modelId = assistant.modelRouting.preferredModelId,
        providers = providers,
        type = ModelType.CHAT,
    )
    ModelListSheet(
        state = routingPreferredState,
        onSelect = {
            onUpdate(assistant.copy(modelRouting = assistant.modelRouting.copy(preferredModelId = it.id)))
        },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .consumeWindowInsets(innerPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            UIAvatar(
                value = assistant.avatar,
                name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) },
                onUpdate = { avatar ->
                    onUpdate(
                        assistant.copy(
                            avatar = avatar
                        )
                    )
                },
                modifier = Modifier
                    .size(104.dp)
                    .heroAnimation("assistant_${assistant.id}")
            )
        }

        CardGroup {
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_name)) },
            ) {
                OutlinedTextField(
                    value = assistant.name,
                    onValueChange = {
                        onUpdate(
                            assistant.copy(
                                name = it
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_tags)) },
            ) {
                TagsInput(
                    value = assistant.tags,
                    tags = tags,
                    onValueChange = { tagIds, tagList ->
                        vm.updateTags(assistant, tagIds, tagList)
                    },
                )
            }
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_workspace)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_workspace_desc)) },
            ) {
                val selectedWorkspace = workspaces.find { it.id == assistant.workspaceId?.toString() }
                Select(
                    options = listOf<WorkspaceEntity?>(null) + workspaces,
                    selectedOption = selectedWorkspace,
                    onOptionSelected = { workspace ->
                        onUpdate(
                            assistant.copy(
                                workspaceId = workspace?.id?.let { Uuid.parse(it) }
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    optionToString = { workspace ->
                        workspace?.name ?: stringResource(R.string.workspace_no_binding)
                    },
                )
            }
            switchItem(
                checked = assistant.useAssistantAvatar,
                onCheckedChange = {
                    onUpdate(
                        assistant.copy(
                            useAssistantAvatar = it
                        )
                    )
                },
                supportingContent = { Text(stringResource(R.string.assistant_page_use_assistant_avatar_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_use_assistant_avatar)) },
            )
        }

        CardGroup {
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_chat_model)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_chat_model_desc)) },
            ) {
                ModelField(
                    model = modelListState.currentModel,
                    onClick = { modelListState.open() },
                )
            }
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_fallback_model)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_fallback_model_desc)) },
            ) {
                ModelField(
                    model = fallbackModelListState.currentModel,
                    onClick = { fallbackModelListState.open() },
                    placeholder = stringResource(R.string.assistant_page_fallback_model_none),
                    onClear = { onUpdate(assistant.copy(fallbackModelId = null)) },
                )
            }
            item(
                headlineContent = { Text(stringResource(R.string.assistant_page_thinking_budget)) },
                trailingContent = {
                    ReasoningButton(
                        reasoningLevel = assistant.reasoningLevel,
                        onUpdateReasoningLevel = { level ->
                            onUpdate(assistant.copy(reasoningLevel = level))
                        }
                    )
                },
            )
            switchItem(
                checked = assistant.streamOutput,
                onCheckedChange = {
                    onUpdate(
                        assistant.copy(
                            streamOutput = it
                        )
                    )
                },
                supportingContent = { Text(stringResource(R.string.assistant_page_stream_output_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_stream_output)) },
            )
        }

        CardGroup {
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_temperature)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_temperature_warning)) },
                trailingContent = {
                    Switch(
                        checked = assistant.temperature != null,
                        onCheckedChange = { enabled ->
                            onUpdate(
                                assistant.copy(
                                    temperature = if (enabled) 1.0f else null
                                )
                            )
                        }
                    )
                }
            ) {
                AnimatedVisibility(visible = assistant.temperature != null) {
                    var temperatureInput by remember(assistant.id) {
                        mutableStateOf(assistant.temperature.toString())
                    }
                    val temperatureValue = temperatureInput.parseDecimalOrNull()
                    OutlinedTextField(
                        value = temperatureInput,
                        onValueChange = { value ->
                            temperatureInput = value
                            value.parseDecimalOrNull()?.takeIf { it in 0f..2f }?.let { temperature ->
                                onUpdate(
                                    assistant.copy(
                                        temperature = temperature
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = temperatureValue == null || temperatureValue !in 0f..2f,
                        supportingText = {
                            Text("0 - 2")
                        }
                    )
                }
            }
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_top_p)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_top_p_warning)) },
                trailingContent = {
                    Switch(
                        checked = assistant.topP != null,
                        onCheckedChange = { enabled ->
                            onUpdate(
                                assistant.copy(
                                    topP = if (enabled) 1.0f else null
                                )
                            )
                        }
                    )
                }
            ) {
                AnimatedVisibility(visible = assistant.topP != null) {
                    var topPInput by remember(assistant.id) {
                        mutableStateOf(assistant.topP.toString())
                    }
                    val topPValue = topPInput.parseDecimalOrNull()
                    OutlinedTextField(
                        value = topPInput,
                        onValueChange = { value ->
                            topPInput = value
                            value.parseDecimalOrNull()?.takeIf { it in 0f..1f }?.let { nextTopP ->
                                onUpdate(
                                    assistant.copy(
                                        topP = nextTopP
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = topPValue == null || topPValue !in 0f..1f,
                        supportingText = {
                            Text("0 - 1")
                        }
                    )
                }
            }
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_context_message_limit)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_context_message_limit_desc)) },
            ) {
                var contextMessageLimitInput by remember(
                    assistant.id,
                    assistant.contextMessageLimit
                ) {
                    mutableStateOf(assistant.contextMessageLimit.toString())
                }
                var contextMessageLimitFocused by remember(assistant.id) {
                    mutableStateOf(false)
                }
                val focusManager = LocalFocusManager.current

                fun commitContextMessageLimit() {
                    val value = contextMessageLimitInput.toIntOrNull()
                    if (value == null) {
                        contextMessageLimitInput = assistant.contextMessageLimit.toString()
                        return
                    }

                    contextMessageLimitInput = value.toString()
                    if (value != assistant.contextMessageLimit) {
                        onUpdate(assistant.copy(contextMessageLimit = value))
                    }
                }

                OutlinedTextField(
                    value = contextMessageLimitInput,
                    onValueChange = { input ->
                        if (input.all(Char::isDigit) &&
                            (input.isEmpty() || input.toIntOrNull() != null)
                        ) {
                            contextMessageLimitInput = input
                            input.toIntOrNull()
                                ?.takeIf { it != assistant.contextMessageLimit }
                                ?.let { onUpdate(assistant.copy(contextMessageLimit = it)) }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            if (contextMessageLimitFocused && !focusState.isFocused) {
                                commitContextMessageLimit()
                            }
                            contextMessageLimitFocused = focusState.isFocused
                        },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { focusManager.clearFocus() }
                    ),
                    singleLine = true,
                    supportingText = {
                        Text(
                            stringResource(R.string.assistant_page_context_message_limit_hint)
                        )
                    }
                )

                if (assistant.contextMessageLimit > 0) {
                    Text(
                        text = stringResource(R.string.assistant_page_context_message_limit_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            formItem(
                headlineContent = { Text(stringResource(R.string.assistant_page_max_tokens)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_max_tokens_desc)) },
            ) {
                OutlinedTextField(
                    value = assistant.maxTokens?.toString() ?: "",
                    onValueChange = { text ->
                        val tokens = if (text.isBlank()) {
                            null
                        } else {
                            text.toIntOrNull()?.takeIf { it > 0 }
                        }
                        onUpdate(
                            assistant.copy(
                                maxTokens = tokens
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(stringResource(R.string.assistant_page_max_tokens_no_limit))
                    },
                    supportingText = {
                        if (assistant.maxTokens != null) {
                            Text(stringResource(R.string.assistant_page_max_tokens_limit, assistant.maxTokens))
                        } else {
                            Text(stringResource(R.string.assistant_page_max_tokens_no_token_limit))
                        }
                    }
                )
            }
        }

        CardGroup {
            switchItem(
                checked = assistant.modelRouting.enabled,
                onCheckedChange = { enabled ->
                    onUpdate(assistant.copy(modelRouting = assistant.modelRouting.copy(enabled = enabled)))
                },
                headlineContent = { Text(stringResource(R.string.assistant_page_model_routing)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_model_routing_desc)) },
            )
            if (assistant.modelRouting.enabled) {
                switchItem(
                    checked = assistant.modelRouting.allowCrossProviderVision,
                    onCheckedChange = { allow ->
                        onUpdate(assistant.copy(modelRouting = assistant.modelRouting.copy(allowCrossProviderVision = allow)))
                    },
                    headlineContent = { Text("允许跨服务商视觉/OCR 辅助模型") },
                    supportingContent = { Text("默认关闭：图片只发送给主模型所在服务商；手动指定的 OCR 模型视为已授权。开启后 RM4 才可按能力选择其他服务商的视觉模型。") },
                )
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_vision_timeout)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_vision_timeout_desc)) },
                ) {
                    var timeoutText by remember(assistant.id) {
                        mutableStateOf(assistant.modelRouting.visionTimeoutSeconds?.toString() ?: "")
                    }
                    OutlinedTextField(
                        value = timeoutText,
                        onValueChange = { text ->
                            val normalized = text.filter { it.isDigit() }.take(4)
                            timeoutText = normalized
                            onUpdate(
                                assistant.copy(
                                    modelRouting = assistant.modelRouting.copy(
                                        visionTimeoutSeconds = normalized.toIntOrNull()?.takeIf { it > 0 }
                                    )
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.assistant_page_vision_timeout_default)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                }
                switchItem(
                    checked = assistant.modelRouting.allowCrossProviderImageGeneration,
                    onCheckedChange = { allow ->
                        onUpdate(assistant.copy(modelRouting = assistant.modelRouting.copy(allowCrossProviderImageGeneration = allow)))
                    },
                    headlineContent = { Text("允许生图/改图免确认发送") },
                    supportingContent = { Text("默认关闭：每次付费生图或携带参考图的改图调用都会先请求确认；开启后由助手自动发往您配置的图像服务商，仍受单请求费用预算约束。") },
                )
                formItem(
                    headlineContent = { Text("调度引擎") },
                    supportingContent = { Text("传统：按成本/速度/质量加权；RM4 自动：主模型能胜任时保留主模型，否则按任务能力调度；RM4 手动：仅用下方指定模型。") },
                ) {
                    val routingModeOptions = listOf("LEGACY") + Rm4RoutingMode.entries.map { it.name }
                    Select(
                        options = routingModeOptions,
                        selectedOption = assistant.modelRouting.rm4Mode?.name ?: "LEGACY",
                        onOptionSelected = { value ->
                            val mode = if (value == "LEGACY") null else runCatching { Rm4RoutingMode.valueOf(value) }.getOrNull()
                            onUpdate(assistant.copy(modelRouting = assistant.modelRouting.copy(rm4Mode = mode)))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        optionToString = { value ->
                            when (value) {
                                "LEGACY" -> "传统加权路由"
                                "AUTO" -> "RM4 自动（推荐）"
                                "ECONOMY" -> "RM4 经济优先"
                                "QUALITY" -> "RM4 质量优先"
                                "PRIMARY_ONLY" -> "RM4 仅主模型"
                                "MANUAL" -> "RM4 手动指定"
                                else -> value
                            }
                        },
                    )
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_routing_weights)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_routing_weights_desc)) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                        val routing = assistant.modelRouting
                        Text("成本 ${(routing.costWeight * 100).roundToInt()}%")
                        Slider(
                            value = routing.costWeight,
                            onValueChange = { value ->
                                onUpdate(assistant.copy(modelRouting = routing.copy(costWeight = value)))
                            },
                            valueRange = 0f..1f,
                        )
                        Text("速度 ${(routing.speedWeight * 100).roundToInt()}%")
                        Slider(
                            value = routing.speedWeight,
                            onValueChange = { value ->
                                onUpdate(assistant.copy(modelRouting = routing.copy(speedWeight = value)))
                            },
                            valueRange = 0f..1f,
                        )
                        Text("质量 ${(routing.qualityWeight * 100).roundToInt()}%")
                        Slider(
                            value = routing.qualityWeight,
                            onValueChange = { value ->
                                onUpdate(assistant.copy(modelRouting = routing.copy(qualityWeight = value)))
                            },
                            valueRange = 0f..1f,
                        )
                    }
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_routing_budget)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_routing_budget_desc)) },
                ) {
                    var budgetText by remember(assistant.id) {
                        mutableStateOf(assistant.modelRouting.budgetPerRequest?.toString() ?: "")
                    }
                    OutlinedTextField(
                        value = budgetText,
                        onValueChange = { text ->
                            val normalized = text.filter { it.isDigit() || it == '.' }
                            budgetText = normalized
                            onUpdate(
                                assistant.copy(
                                    modelRouting = assistant.modelRouting.copy(
                                        budgetPerRequest = normalized.toDoubleOrNull()
                                    )
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.assistant_page_routing_budget_none)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                    )
                    Select(
                        options = Currency.entries.toList(),
                        selectedOption = assistant.modelRouting.budgetCurrency,
                        onOptionSelected = { currency ->
                            onUpdate(assistant.copy(modelRouting = assistant.modelRouting.copy(budgetCurrency = currency)))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        optionToString = { it.code },
                    )
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_routing_preferred)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_routing_preferred_desc)) },
                ) {
                    ModelField(
                        model = providers.flatMap { it.models }
                            .firstOrNull { it.id == assistant.modelRouting.preferredModelId },
                        onClick = { routingPreferredState.open() },
                        placeholder = stringResource(R.string.assistant_page_routing_preferred_none),
                        onClear = {
                            onUpdate(assistant.copy(modelRouting = assistant.modelRouting.copy(preferredModelId = null)))
                        },
                    )
                }
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_routing_rules)) },
                ) {
                    Text(
                        text = stringResource(R.string.assistant_page_routing_rules_desc),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        CardGroup {
            switchItem(
                checked = assistant.enableSubAgents,
                onCheckedChange = { onUpdate(assistant.copy(enableSubAgents = it)) },
                supportingContent = { Text(stringResource(R.string.assistant_page_sub_agents_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_sub_agents)) },
            )
        }

        CardGroup {
            switchItem(
                checked = assistant.useGradientBackground,
                onCheckedChange = {
                    onUpdate(
                        assistant.copy(
                            useGradientBackground = it
                        )
                    )
                },
                supportingContent = { Text(stringResource(R.string.assistant_page_gradient_background_desc)) },
                headlineContent = { Text(stringResource(R.string.assistant_page_gradient_background)) },
            )

            if (!assistant.useGradientBackground) {
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_chat_background)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_chat_background_desc)) },
                ) {
                    BackgroundPicker(
                        background = assistant.background,
                        backgroundOpacity = assistant.backgroundOpacity,
                        onUpdate = { background ->
                            onUpdate(
                                assistant.copy(
                                    background = background
                                )
                            )
                        }
                    )
                }
            }

            if (!assistant.useGradientBackground && assistant.background != null) {
                val backgroundOpacity = assistant.backgroundOpacity.coerceIn(0f, 1f)
                formItem(
                    headlineContent = { Text(stringResource(R.string.assistant_page_background_opacity)) },
                    supportingContent = { Text(stringResource(R.string.assistant_page_background_opacity_desc)) },
                    trailingContent = {
                        Text(
                            text = stringResource(
                                R.string.assistant_page_background_opacity_value,
                                (backgroundOpacity * 100).roundToInt()
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                ) {
                    Slider(
                        value = backgroundOpacity,
                        onValueChange = {
                            onUpdate(
                                assistant.copy(
                                    backgroundOpacity = (it * 100).roundToInt() / 100f
                                )
                            )
                        },
                        valueRange = 0f..1f,
                        steps = 19,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

// 部分语言的数字键盘用逗号作小数点，toFloatOrNull 只认句点（#2486）
internal fun String.parseDecimalOrNull(): Float? = replace(',', '.').toFloatOrNull()
