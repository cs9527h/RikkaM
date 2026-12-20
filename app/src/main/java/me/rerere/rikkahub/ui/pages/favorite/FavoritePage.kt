package me.rerere.rikkahub.ui.pages.favorite

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.FavoriteTags
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.SwipeToDelete
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.a11y.AccessibilityPolicy
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.navigateToChatPage
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.utils.toLocalDateTime
import me.rerere.rikkahub.ui.theme.RmSpace
import me.rerere.rikkahub.ui.theme.RmTextEmphasis
import me.rerere.rikkahub.ui.theme.RmTheme
import org.koin.androidx.compose.koinViewModel
import java.time.Instant

@Composable
fun FavoritePage(
    highlightId: String? = null,
    vm: FavoriteVM = koinViewModel(),
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val favorites = vm.nodeFavorites.collectAsStateWithLifecycle().value
    val favoriteRemovedText = stringResource(R.string.favorite_page_removed)
    val undoText = stringResource(R.string.history_page_undo)
    var query by rememberSaveable { mutableStateOf("") }
    var editingTagsItem by remember { mutableStateOf<NodeFavoriteListItem?>(null) }
    var editingTagsText by remember { mutableStateOf("") }
    val filteredFavorites = remember(favorites, query) {
        favorites.filter { FavoriteTags.matches(query, it.conversationTitle, it.preview, it.tags) }
    }
    // RM3-010：从搜索结果跳进来时定位到命中的那条，而不是只把用户丢在收藏列表顶部。
    // 列表第一项是搜索框，所以要 +1；找不到（已被取消收藏/被搜索词过滤）就不动，不猜位置。
    val listState = rememberLazyListState()
    LaunchedEffect(filteredFavorites, highlightId) {
        if (highlightId == null) return@LaunchedEffect
        val index = filteredFavorites.indexOfFirst { it.id == highlightId }
        if (index >= 0) listState.animateScrollToItem(index + 1)
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                navigationIcon = {
                    BackButton()
                },
                title = {
                    Text(stringResource(R.string.favorite_page_title))
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        if (favorites.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.favorite_page_no_favorites),
                    color = RmTextEmphasis.secondary(MaterialTheme.colorScheme),
                )
            }
            return@Scaffold
        }

        LazyColumn(
            state = listState,
            contentPadding = innerPadding + PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(RmSpace.Sm.value),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.favorite_page_search_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                )
            }
            if (filteredFavorites.isEmpty()) {
                item(key = "no-result") {
                    Text(
                        text = stringResource(R.string.favorite_page_no_favorites),
                        color = RmTextEmphasis.secondary(MaterialTheme.colorScheme),
                        modifier = Modifier.padding(RmSpace.Md.value),
                    )
                }
            }
            items(filteredFavorites, key = { it.id }) { item ->
                SwipeableFavoriteCard(
                    item = item,
                    highlighted = item.id == highlightId,
                    onEditTags = {
                        editingTagsItem = item
                        editingTagsText = item.tags.joinToString(", ")
                    },
                    onClick = { navigateToChatPage(navController, item.conversationId, nodeId = item.nodeId) },
                    onDelete = {
                        scope.launch {
                            val entity = vm.getEntityByRefKey(item.refKey) ?: return@launch
                            vm.removeFavorite(item.refKey)
                            val result = snackbarHostState.showSnackbar(
                                message = favoriteRemovedText,
                                actionLabel = undoText,
                                withDismissAction = true,
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                vm.restoreFavorite(entity)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .animateItem(),
                )
            }
        }
    }
    editingTagsItem?.let { item ->
        AlertDialog(
            onDismissRequest = { editingTagsItem = null },
            title = { Text(stringResource(R.string.favorite_page_edit_tags)) },
            text = {
                OutlinedTextField(
                    value = editingTagsText,
                    onValueChange = { editingTagsText = it },
                    placeholder = { Text(stringResource(R.string.favorite_page_tags_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val refKey = item.refKey
                    editingTagsItem = null
                    scope.launch { vm.updateTags(refKey, editingTagsText) }
                }) { Text(stringResource(R.string.assistant_page_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingTagsItem = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SwipeableFavoriteCard(
    item: NodeFavoriteListItem,
    highlighted: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onEditTags: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SwipeToDelete(
        onDelete = onDelete,
        modifier = modifier,
        shape = CardDefaults.shape,
    ) {
        FavoriteCard(
            item = item,
            highlighted = highlighted,
            onClick = onClick,
            onEditTags = onEditTags,
        )
    }
}

@Composable
private fun FavoriteCard(
    item: NodeFavoriteListItem,
    highlighted: Boolean,
    onClick: () -> Unit,
    onEditTags: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            CustomColors.cardColorsOnSurfaceContainer.containerColor
        },
        shape = RoundedCornerShape(RmTheme.shapes.md.dp),
    ) {
        SelectionContainer {
            Column(
                modifier = Modifier.padding(RmSpace.Lg.value),
                verticalArrangement = Arrangement.spacedBy(RmSpace.Xs.value),
            ) {
                Text(
                    text = item.conversationTitle.ifBlank { stringResource(R.string.favorite_page_untitled_conversation) },
                    // 200% 字号下单行标题只剩几个字，按大字号换行策略放宽到两行；默认字号保持单行密度。
                    maxLines = AccessibilityPolicy.titleMaxLines(LocalDensity.current.fontScale),
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (item.tags.isNotEmpty()) {
                    Text(
                        text = item.tags.joinToString("  #", prefix = "#"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                TextButton(onClick = onEditTags) {
                    Text(stringResource(R.string.favorite_page_edit_tags))
                }
                val dateText = Instant.ofEpochMilli(item.createdAt).toLocalDateTime()
                Text(
                    text = item.preview,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = dateText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}
