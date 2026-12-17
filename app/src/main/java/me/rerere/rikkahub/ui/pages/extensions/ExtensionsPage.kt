package me.rerere.rikkahub.ui.pages.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.extension.DiscoveredExtension
import me.rerere.rikkahub.data.extension.ExtensionCompatibility
import me.rerere.rikkahub.data.extension.ExtensionInstallOutcome
import me.rerere.rikkahub.data.extension.InstalledExtension
import me.rerere.rikkahub.data.extension.OptionalExtensionManager
import me.rerere.rikkahub.data.extension.OptionalExtensionStorageUsage
import org.koin.compose.koinInject
import me.rerere.hugeicons.HugeIcons
import me.rerere.rikkahub.R
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Package01
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.utils.plus

@Composable
fun ExtensionsPage() {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val optionalExtensionManager: OptionalExtensionManager = koinInject()
    var showOptionalExtensions by remember { mutableStateOf(false) }
    if (showOptionalExtensions) {
        OptionalExtensionsDialog(
            manager = optionalExtensionManager,
            onDismiss = { showOptionalExtensions = false },
        )
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.extensions_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Lg.value),
        ) {
            item {
                val containerColor = MaterialTheme.colorScheme.primaryContainer
                val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                CardGroup(
                    title = { Text(stringResource(R.string.extensions_page_section_extensions)) },
                ) {
                    item(
                        onClick = { navController.navigate(Screen.MemoryCenter()) },
                        leadingContent = { CardGroupIcon(HugeIcons.Brain02, containerColor = containerColor, contentColor = contentColor) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_memory)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_memory_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.QuickMessages) },
                        leadingContent = { CardGroupIcon(HugeIcons.Zap, containerColor = containerColor, contentColor = contentColor) },
                        headlineContent = { Text(stringResource(R.string.assistant_page_quick_messages)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_quick_messages_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Prompts) },
                        leadingContent = { CardGroupIcon(HugeIcons.Book03, containerColor = containerColor, contentColor = contentColor) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_prompts)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_prompts_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Skills) },
                        leadingContent = { CardGroupIcon(HugeIcons.Puzzle, containerColor = containerColor, contentColor = contentColor) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_agent_skills)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_agent_skills_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Browser) },
                        leadingContent = { CardGroupIcon(HugeIcons.Earth, containerColor = containerColor, contentColor = contentColor) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_browser)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_browser_desc)) },
                    )
                    item(
                        onClick = { navController.navigate(Screen.Workspaces) },
                        leadingContent = { CardGroupIcon(HugeIcons.Folder01, containerColor = containerColor, contentColor = contentColor) },
                        headlineContent = { Text(stringResource(R.string.extensions_page_workspace)) },
                        supportingContent = { Text(stringResource(R.string.extensions_page_workspace_desc)) },
                    )
                    item(
                        onClick = { showOptionalExtensions = true },
                        leadingContent = { CardGroupIcon(HugeIcons.Package01, containerColor = containerColor, contentColor = contentColor) },
                        headlineContent = { Text(stringResource(R.string.optional_extensions_title)) },
                        supportingContent = { Text(stringResource(R.string.optional_extensions_desc)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionalExtensionsDialog(
    manager: OptionalExtensionManager,
    onDismiss: () -> Unit,
) {
    val state by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var discovered by remember { mutableStateOf<List<DiscoveredExtension>>(emptyList()) }
    var storageUsage by remember { mutableStateOf(OptionalExtensionStorageUsage()) }
    LaunchedEffect(state) {
        discovered = manager.discover()
        storageUsage = manager.storageUsage()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.optional_extensions_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Md.value),
            ) {
                Text(
                    text = stringResource(R.string.optional_extensions_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.optional_extensions_storage, (storageUsage.totalBytes / 1024).toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (discovered.isEmpty()) {
                    Text(stringResource(R.string.optional_extensions_empty))
                }
                discovered.forEach { item ->
                    OptionalExtensionRow(
                        item = item,
                        installed = state.installed.firstOrNull { it.id == item.manifest.id },
                        onInstall = {
                            scope.launch { manager.install(item.manifest) }
                        },
                        onUninstall = {
                            scope.launch { manager.uninstall(item.manifest.id) }
                        },
                    )
                }
                state.installed.filter { installed ->
                    discovered.none { it.manifest.id == installed.id }
                }.forEach { installed ->
                    OptionalExtensionInstalledRow(
                        installed = installed,
                        onUninstall = { scope.launch { manager.uninstall(installed.id) } },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.confirm)) }
        },
    )
}

@Composable
private fun OptionalExtensionRow(
    item: DiscoveredExtension,
    installed: InstalledExtension?,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value)) {
        Text(
            text = "${item.manifest.name} ${item.manifest.version}",
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = stringResource(R.string.optional_extensions_capacity, item.manifest.sizeBytes / 1024),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!item.compatibility.compatible) {
            Text(
                text = stringResource(
                    R.string.optional_extensions_incompatible,
                    item.compatibility.reasons.joinToString { it.name },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            if (ExtensionCompatibility.CompatibilityReason.RUNTIME_NOT_APPROVED in item.compatibility.reasons) {
                Text(
                    text = stringResource(R.string.optional_extensions_runtime_blocked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (installed != null) {
            TextButton(onClick = onUninstall) {
                Text(stringResource(R.string.optional_extensions_uninstall))
            }
        } else {
            TextButton(onClick = onInstall, enabled = item.compatibility.compatible) {
                Text(stringResource(R.string.optional_extensions_install))
            }
        }
    }
}

@Composable
private fun OptionalExtensionInstalledRow(
    installed: InstalledExtension,
    onUninstall: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(
            text = "${installed.name} ${installed.version}",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onUninstall) {
            Text(stringResource(R.string.optional_extensions_uninstall))
        }
    }
}
