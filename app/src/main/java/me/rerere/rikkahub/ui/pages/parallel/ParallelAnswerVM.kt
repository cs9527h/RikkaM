package me.rerere.rikkahub.ui.pages.parallel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import me.rerere.ai.provider.Model
import me.rerere.rikkahub.data.ai.ParallelAnswerService
import me.rerere.rikkahub.data.ai.ParallelBranchSpec
import me.rerere.rikkahub.data.datastore.SettingsStore
import kotlin.uuid.Uuid

/** RM3-004 并行回答页面状态：提示词、模型选择、分支规格与错误提示。 */
class ParallelAnswerVM(
    private val service: ParallelAnswerService,
    private val settingsStore: SettingsStore,
) : ViewModel() {
    val states = service.states

    var prompt by mutableStateOf("")
        private set
    var models by mutableStateOf<List<Model>>(emptyList())
        private set
    var selectedModelIds by mutableStateOf<List<Uuid>>(emptyList())
        private set
    var specs by mutableStateOf<List<ParallelBranchSpec>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var isRunning by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { settings ->
                val available = settings.providers.flatMap { it.models }
                models = available
                selectedModelIds = selectedModelIds.filter { id -> available.any { it.id == id } }
            }
        }
    }

    fun onPromptChange(value: String) {
        prompt = value
    }

    fun toggleModel(modelId: Uuid) {
        selectedModelIds = if (modelId in selectedModelIds) {
            selectedModelIds - modelId
        } else {
            selectedModelIds + modelId
        }
    }

    fun start() {
        if (isRunning) return
        error = null
        viewModelScope.launch {
            isRunning = true
            try {
                specs = service.start(viewModelScope, prompt, selectedModelIds)
            } catch (failure: Throwable) {
                error = failure.message ?: failure::class.java.simpleName
            } finally {
                isRunning = false
            }
        }
    }

    fun cancel(branchId: String) {
        service.cancel(branchId)
    }

    fun cancelAll() {
        service.cancelAll()
    }

    fun comparison() = service.comparison(specs)
}
