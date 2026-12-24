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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4OcrDownloadProgress
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4OcrPackManager
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4OcrPackSpec
import me.rerere.rikkahub.data.ai.rm4.ocr.Rm4OcrPackStatus
import me.rerere.rikkahub.ui.theme.RmSpace

@Composable
fun Rm4OcrPackDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<Rm4OcrPackStatus?>(null) }
    var mirrorInput by remember { mutableStateOf("") }
    var installing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Rm4OcrDownloadProgress?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var installJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        status = Rm4OcrPackManager.status(context)
        mirrorInput = Rm4OcrPackManager.mirrorBase(context).orEmpty()
    }
    LaunchedEffect(installing) {
        if (!installing) {
            status = Rm4OcrPackManager.status(context)
        }
    }
    DisposableEffect(Unit) {
        onDispose { installJob?.cancel() }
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
                text = stringResource(R.string.ocr_pack_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.ocr_pack_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.ocr_pack_offline_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val current = status
            when {
                current == null -> Text(
                    text = stringResource(R.string.ocr_pack_status_loading),
                    style = MaterialTheme.typography.bodyMedium,
                )

                current.complete -> Text(
                    text = stringResource(R.string.ocr_pack_status_installed) +
                        " · ${formatPackBytes(current.installedBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                current.installed -> Text(
                    text = stringResource(R.string.ocr_pack_status_broken),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )

                else -> Text(
                    text = stringResource(R.string.ocr_pack_status_not_installed) +
                        " · ${formatPackBytes(Rm4OcrPackSpec.totalBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (installing) {
                val fraction = progress?.fraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(
                            R.string.ocr_pack_progress,
                            (fraction * 100).toInt(),
                            progress?.currentPath.orEmpty(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            ) {
                if (installing) {
                    OutlinedButton(
                        onClick = {
                            installJob?.cancel()
                            installJob = null
                            installing = false
                            progress = null
                            message = resources.getString(R.string.ocr_pack_cancelled)
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ocr_pack_cancel))
                    }
                } else {
                    Button(
                        onClick = {
                            message = null
                            installing = true
                            progress = null
                            installJob = scope.launch {
                                try {
                                    val result = Rm4OcrPackManager.install(context) { progress = it }
                                    message = if (result.isSuccess) {
                                        resources.getString(R.string.ocr_pack_download_success)
                                    } else {
                                        resources.getString(R.string.ocr_pack_download_failed)
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } finally {
                                    installing = false
                                    progress = null
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            stringResource(
                                if (current?.installed == true) R.string.ocr_pack_redownload
                                else R.string.ocr_pack_download
                            )
                        )
                    }
                }
                if (current?.installed == true && !installing) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                Rm4OcrPackManager.delete(context)
                                status = Rm4OcrPackManager.status(context)
                                message = resources.getString(R.string.ocr_pack_deleted)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ocr_pack_delete))
                    }
                }
            }

            if (current?.installed == true && !installing) {
                TextButton(
                    onClick = {
                        scope.launch {
                            val verified = Rm4OcrPackManager.verifyInstalled(context)
                            status = Rm4OcrPackManager.status(context)
                            message = resources.getString(
                                if (verified) R.string.ocr_pack_verified else R.string.ocr_pack_verify_failed
                            )
                        }
                    },
                ) {
                    Text(stringResource(R.string.ocr_pack_verify))
                }
            }

            OutlinedTextField(
                value = mirrorInput,
                onValueChange = { mirrorInput = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = !installing,
                singleLine = true,
                label = { Text(stringResource(R.string.ocr_pack_mirror_label)) },
                supportingText = { Text(stringResource(R.string.ocr_pack_mirror_desc)) },
            )
            TextButton(
                onClick = {
                    Rm4OcrPackManager.setMirrorBase(context, mirrorInput)
                    mirrorInput = Rm4OcrPackManager.mirrorBase(context).orEmpty()
                    message = resources.getString(R.string.ocr_pack_mirror_saved)
                },
                enabled = !installing,
            ) {
                Text(stringResource(R.string.ocr_pack_mirror_save))
            }

            message?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatPackBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}