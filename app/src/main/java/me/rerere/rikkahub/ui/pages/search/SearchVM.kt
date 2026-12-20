package me.rerere.rikkahub.ui.pages.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.db.fts.MessageSearchResult
import me.rerere.rikkahub.data.db.fts.MessageSearchSort
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FavoriteRepository
import me.rerere.rikkahub.data.repository.FilesRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.ProjectTaskRepository
import me.rerere.rikkahub.data.search.CrossScopeHit
import me.rerere.rikkahub.data.search.CrossScopeSearch
import me.rerere.rikkahub.ui.hooks.readStringPreference
import me.rerere.rikkahub.ui.hooks.writeStringPreference
import kotlin.uuid.Uuid

private const val SORT_ORDER_PREF_KEY = "search_page_sort_order"

enum class MessageSearchScope {
    CURRENT_ASSISTANT,
    ALL_ASSISTANTS,
    /** 消息（全部助手）+ 收藏 + 文件的跨范围检索 */
    EVERYTHING,
}

class SearchVM(
    private val context: Application,
    private val conversationRepo: ConversationRepository,
    private val settingsStore: SettingsStore,
    private val favoriteRepo: FavoriteRepository,
    private val filesRepo: FilesRepository,
    private val memoryRepo: MemoryRepository,
    private val projectTaskRepo: ProjectTaskRepository,
) : ViewModel() {
    private var currentAssistantId: Uuid? = null

    var searchQuery by mutableStateOf("")
        private set
    var searchScope by mutableStateOf(MessageSearchScope.CURRENT_ASSISTANT)
        private set
    var sortOrder by mutableStateOf(
        runCatching {
            MessageSearchSort.valueOf(
                context.readStringPreference(SORT_ORDER_PREF_KEY, MessageSearchSort.RELEVANCE.name)!!
            )
        }.getOrDefault(MessageSearchSort.RELEVANCE)
    )
        private set
    var results by mutableStateOf<List<MessageSearchResult>>(emptyList())
        private set
    var crossScopeHits by mutableStateOf<List<CrossScopeHit>>(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isRebuilding by mutableStateOf(false)
        private set
    var rebuildProgress by mutableStateOf(0 to 0)
        private set

    private val latestSearch = LatestMessageSearch<MessageSearchResult>(viewModelScope) { found, loading ->
        results = found
        isLoading = loading
    }

    private val crossScopeSearch = LatestMessageSearch<CrossScopeHit>(viewModelScope) { found, _ ->
        crossScopeHits = found
    }

    init {
        viewModelScope.launch {
            settingsStore.settingsFlow
                .map { it.getCurrentAssistant().id }
                .distinctUntilChanged()
                .collect { assistantId ->
                    currentAssistantId = assistantId
                    if (searchScope == MessageSearchScope.CURRENT_ASSISTANT) {
                        search()
                    }
                }
        }
    }

    fun onQueryChange(query: String) {
        searchQuery = query
        requestSearch(debounce = true)
    }

    fun onScopeChange(scope: MessageSearchScope) {
        if (searchScope == scope) return
        searchScope = scope
        search()
    }

    fun onSortChange(sort: MessageSearchSort) {
        if (sortOrder == sort) return
        sortOrder = sort
        context.writeStringPreference(SORT_ORDER_PREF_KEY, sort.name)
        search()
    }

    fun search() {
        requestSearch()
    }

    private fun requestSearch(debounce: Boolean = false) {
        val assistantId = when (searchScope) {
            MessageSearchScope.CURRENT_ASSISTANT -> currentAssistantId
            MessageSearchScope.ALL_ASSISTANTS, MessageSearchScope.EVERYTHING -> null
        }
        val query = searchQuery
        val sort = sortOrder
        val canSearch = query.isNotBlank() &&
            (searchScope != MessageSearchScope.CURRENT_ASSISTANT || assistantId != null)
        latestSearch.submit(
            debounceMillis = if (debounce) 300 else 0,
            search = if (canSearch) {
                { conversationRepo.searchMessages(query, sort, assistantId) }
            } else {
                null
            },
        )
        crossScopeSearch.submit(
            debounceMillis = if (debounce) 300 else 0,
            search = if (canSearch && searchScope == MessageSearchScope.EVERYTHING) {
                {
                    val favorites = favoriteRepo.searchByKeyword(query, CrossScopeSearch.MAX_HITS)
                    val files = CrossScopeSearch.fileHits(
                        filesRepo.searchByKeyword(query, CrossScopeSearch.MAX_HITS)
                    )
                    val memories = CrossScopeSearch.memoryHits(
                        memoryRepo.searchByKeyword(query, CrossScopeSearch.MAX_HITS)
                    )
                    val tasks = CrossScopeSearch.taskHits(
                        projectTaskRepo.searchByKeyword(query, CrossScopeSearch.MAX_HITS)
                    )
                    (favorites + files + memories + tasks).sortedByDescending { it.updatedAt }
                }
            } else {
                null
            },
        )
    }

    fun rebuildIndex() {
        viewModelScope.launch {
            isRebuilding = true
            rebuildProgress = 0 to 0
            try {
                conversationRepo.rebuildAllIndexes { current, total ->
                    rebuildProgress = current to total
                }
            } finally {
                isRebuilding = false
            }
        }
    }
}
