package me.rerere.rikkahub.ui.pages.parallel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ParallelBranchState
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import org.koin.androidx.compose.koinViewModel

@Composable
fun ParallelAnswerPage(vm: ParallelAnswerVM = koinViewModel()) {
    val states by vm.states.collectAsStateWithLifecycle()
    // 写回会话后直接进聊天页：和收藏页一样从 LocalNavController 取导航器，
    // 不让调用方为了一个跳转额外传回调。
    val navController = LocalNavController.current

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                navigationIcon = { BackButton() },
                title = { Text(stringResource(R.string.parallel_answer_title)) },
                colors = CustomColors.topBarColors,
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = RmSpace.Lg.value),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            item(key = "prompt") {
                OutlinedTextField(
                    value = vm.prompt,
                    onValueChange = vm::onPromptChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.parallel_answer_prompt)) },
                    minLines = 2,
                )
            }
            item(key = "models") {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    Text(
                        text = stringResource(R.string.parallel_answer_models),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    vm.models.forEach { model ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = model.id in vm.selectedModelIds,
                                onCheckedChange = { vm.toggleModel(model.id) },
                            )
                            Text(
                                text = model.displayName.ifBlank { model.modelId },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                    Button(
                        onClick = vm::start,
                        enabled = !vm.isRunning && vm.prompt.isNotBlank() && vm.selectedModelIds.isNotEmpty(),
                    ) { Text(stringResource(R.string.parallel_answer_start)) }
                    OutlinedButton(
                        onClick = vm::cancelAll,
                        enabled = states.isNotEmpty(),
                    ) { Text(stringResource(R.string.parallel_answer_cancel_all)) }
                }
            }
            item(key = "save") {
                Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                        // RM3-004：对比结果写回一条新会话，用户回聊天页还能继续追问。
                        OutlinedButton(
                            onClick = vm::saveToConversation,
                            enabled = !vm.isSaving && vm.canSave(),
                        ) { Text(stringResource(R.string.parallel_answer_save)) }
                        vm.savedConversationId?.let { id ->
                            Button(onClick = { navController.navigate(Screen.Chat(id.toString())) }) {
                                Text(stringResource(R.string.parallel_answer_open_conversation))
                            }
                        }
                    }
                    vm.saveError?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            vm.error?.let { message ->
                item(key = "error") {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (vm.specs.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.parallel_answer_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(vm.specs, key = { it.branchId }) { spec ->
                val state = states[spec.branchId]
                Surface(
                    color = CustomColors.listItemColors.containerColor,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(RmSpace.Lg.value),
                        verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
                    ) {
                        Text(
                            text = "${spec.label} · ${statusLabel(state)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val body = when (state) {
                            is ParallelBranchState.Running -> state.partialText
                            is ParallelBranchState.Completed -> state.text
                            is ParallelBranchState.Cancelled -> state.partialText
                            is ParallelBranchState.Failed -> state.message
                            null -> ""
                        }
                        if (body.isNotBlank()) {
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 12,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (state is ParallelBranchState.Completed) {
                            Text(
                                text = stringResource(
                                    R.string.parallel_answer_usage,
                                    state.usage.totalTokens,
                                    state.durationMs,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state is ParallelBranchState.Running) {
                            OutlinedButton(onClick = { vm.cancel(spec.branchId) }) {
                                Text(stringResource(R.string.parallel_answer_cancel))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun statusLabel(state: ParallelBranchState?): String = stringResource(
    when (state) {
        is ParallelBranchState.Running -> R.string.parallel_answer_running
        is ParallelBranchState.Completed -> R.string.parallel_answer_completed
        is ParallelBranchState.Cancelled -> R.string.parallel_answer_cancelled
        is ParallelBranchState.Failed -> R.string.parallel_answer_failed
        null -> R.string.parallel_answer_pending
    }
)
