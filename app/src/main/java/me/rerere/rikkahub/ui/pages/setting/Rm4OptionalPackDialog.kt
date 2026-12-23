package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.rm4.Rm4OptionalPackManager
import me.rerere.rikkahub.data.ai.rm4.Rm4OptionalPackState
import me.rerere.rikkahub.ui.theme.RmSpace

@Composable
fun Rm4OptionalPackDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val installSuccessMessage = stringResource(R.string.rm4_optional_pack_install_success)
    val deletedMessage = stringResource(R.string.rm4_optional_pack_deleted)
    val scope = rememberCoroutineScope()
    var statuses by remember { mutableStateOf<List<Rm4OptionalPackState>>(emptyList()) }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }

    suspend fun refresh() {
        Rm4OptionalPackManager.reloadRuntime(context)
        statuses = Rm4OptionalPackManager.status(context)
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = RmSpace.Xl.value)
                .padding(bottom = RmSpace.Xxl.value)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
        ) {
            Text(
                text = stringResource(R.string.rm4_optional_pack_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.rm4_optional_pack_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.rm4_optional_pack_security_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it.take(512) },
                label = { Text(stringResource(R.string.rm4_optional_pack_url_label)) },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value)) {
                Button(
                    enabled = !busy && url.isNotBlank(),
                    onClick = {
                        busy = true
                        message = null
                        failed = false
                        progress = 0L to 1L
                        scope.launch {
                            val result = Rm4OptionalPackManager.install(context, url.trim()) { done, total, _ ->
                                progress = done to total.coerceAtLeast(1L)
                            }
                            failed = result.isFailure
                            message = result.exceptionOrNull()?.message ?: installSuccessMessage
                            progress = null
                            busy = false
                            refresh()
                        }
                    },
                ) {
                    Text(stringResource(if (busy) R.string.rm4_optional_pack_installing else R.string.rm4_optional_pack_install))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.rm4_ocr_overlay_close))
                }
            }
            progress?.let { (done, total) ->
                LinearProgressIndicator(
                    progress = { (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            HorizontalDivider()
            if (statuses.isEmpty()) {
                Text(
                    text = stringResource(R.string.rm4_optional_pack_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                statuses.forEach { state ->
                    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
                        Text(
                            text = "${state.title} · v${state.version}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringResource(
                                R.string.rm4_optional_pack_state_line,
                                stringResource(
                                    if (state.verified) R.string.rm4_optional_pack_verified
                                    else R.string.rm4_optional_pack_unverified
                                ),
                                state.rulesCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch {
                                    Rm4OptionalPackManager.delete(context, state.packId)
                                    failed = false
                                    message = deletedMessage
                                    busy = false
                                    refresh()
                                }
                            },
                        ) {
                            Text(stringResource(R.string.rm4_optional_pack_delete))
                        }
                    }
                }
            }
        }
    }
}
