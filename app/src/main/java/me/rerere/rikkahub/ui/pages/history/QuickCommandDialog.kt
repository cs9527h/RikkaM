package me.rerere.rikkahub.ui.pages.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.ui.theme.RmSpace

/** RM3-010 快捷命令面板：支持筛选、方向键/Enter 键盘操作和读屏可读的按钮语义。 */
@Composable
fun QuickCommandDialog(
    onDismiss: () -> Unit,
    onSelect: (QuickCommandId) -> Unit,
) {
    val commands = listOf(
        QuickCommand(QuickCommandId.NEW_CHAT, stringResource(R.string.history_page_new_conversation), "new chat conversation 新建 会话"),
        QuickCommand(QuickCommandId.SEARCH_MESSAGES, stringResource(R.string.search_page_title), "search find messages 搜索 消息"),
        QuickCommand(QuickCommandId.FAVORITES, stringResource(R.string.favorite_page_title), "favorites bookmarks 收藏"),
        QuickCommand(QuickCommandId.ASSISTANTS, stringResource(R.string.assistant_page_title), "assistant 助手"),
        QuickCommand(QuickCommandId.BACKUP, stringResource(R.string.backup_page_title), "backup restore 备份 恢复"),
        QuickCommand(QuickCommandId.BROWSER, stringResource(R.string.extensions_page_browser), "browser web 浏览器"),
        QuickCommand(QuickCommandId.SETTINGS, stringResource(R.string.quick_command_settings), "settings preferences 设置"),
    )
    var query by remember { mutableStateOf("") }
    var highlighted by remember { mutableIntStateOf(0) }
    val filtered = QuickCommandFilter.filter(query, commands)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(query) {
        highlighted = 0
    }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun activate(index: Int) {
        val command = filtered.getOrNull(index) ?: return
        onDismiss()
        onSelect(command.id)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.quick_command_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionDown -> {
                                    if (filtered.isNotEmpty()) highlighted = (highlighted + 1) % filtered.size
                                    true
                                }
                                Key.DirectionUp -> {
                                    if (filtered.isNotEmpty()) highlighted = (highlighted - 1 + filtered.size) % filtered.size
                                    true
                                }
                                Key.Enter -> {
                                    activate(highlighted)
                                    true
                                }
                                else -> false
                            }
                        },
                    placeholder = { Text(stringResource(R.string.quick_command_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { activate(highlighted) }),
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.quick_command_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(RmSpace.Md.value),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        itemsIndexed(filtered, key = { _, item -> item.id.name }) { index, command ->
                            Surface(
                                color = if (index == highlighted) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = command.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { role = Role.Button }
                                        .clickable { activate(index) }
                                        .padding(horizontal = RmSpace.Md.value, vertical = RmSpace.Sm.value),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
