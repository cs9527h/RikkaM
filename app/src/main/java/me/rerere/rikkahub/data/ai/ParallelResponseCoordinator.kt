package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** One parallel answer branch: a model plus a stable UI identity. */
data class ParallelBranchSpec(
    val branchId: String,
    val label: String,
    val modelId: String,
) {
    init {
        require(branchId.isNotBlank() && branchId.length <= 120) { "invalid branchId" }
        require(label.isNotBlank()) { "invalid branch label" }
        require(modelId.isNotBlank()) { "invalid branch modelId" }
    }
}

data class ParallelTokenUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
) {
    init {
        require(inputTokens >= 0 && outputTokens >= 0) { "token counts must not be negative" }
    }

    val totalTokens: Int get() = inputTokens + outputTokens
}

data class ParallelBranchOutcome(
    val text: String,
    val usage: ParallelTokenUsage = ParallelTokenUsage(),
)

sealed interface ParallelBranchState {
    val branchId: String
    val startedAtMs: Long

    data class Running(
        override val branchId: String,
        override val startedAtMs: Long,
        val partialText: String = "",
    ) : ParallelBranchState

    data class Completed(
        override val branchId: String,
        override val startedAtMs: Long,
        val text: String,
        val usage: ParallelTokenUsage,
        val durationMs: Long,
    ) : ParallelBranchState

    data class Failed(
        override val branchId: String,
        override val startedAtMs: Long,
        val message: String,
        val durationMs: Long,
    ) : ParallelBranchState

    data class Cancelled(
        override val branchId: String,
        override val startedAtMs: Long,
        val partialText: String,
        val durationMs: Long,
    ) : ParallelBranchState
}

/** Flat comparison row for rendering the side-by-side result table. */
data class ParallelComparisonRow(
    val branchId: String,
    val label: String,
    val modelId: String,
    val status: String,
    val totalTokens: Int,
    val durationMs: Long,
    val textLength: Int,
)

/**
 * RM3-004 parallel multi-model answer coordinator.
 *
 * Each branch runs in its own Job with its own streamed preview, usage and terminal state;
 * cancelling one branch never cancels its siblings. Text previews and errors are bounded so a
 * runaway branch cannot retain unbounded memory. The actual model call is injected, keeping the
 * coordinator deterministic and testable without network or credentials.
 */
class ParallelResponseCoordinator(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val jobs = ConcurrentHashMap<String, Job>()
    private val _states = MutableStateFlow<Map<String, ParallelBranchState>>(emptyMap())
    val states: StateFlow<Map<String, ParallelBranchState>> = _states.asStateFlow()

    fun start(
        scope: CoroutineScope,
        specs: List<ParallelBranchSpec>,
        runner: suspend (ParallelBranchSpec, onDelta: suspend (String) -> Unit) -> ParallelBranchOutcome,
    ): Map<String, Job> {
        require(specs.isNotEmpty()) { "at least one branch is required" }
        val ids = specs.map { it.branchId }
        require(ids.size == ids.toSet().size) { "duplicate branchId" }
        require(ids.none { it in _states.value }) { "branch already exists" }
        val startedAt = clockMs()
        _states.update { current ->
            current + specs.associate { spec ->
                spec.branchId to ParallelBranchState.Running(spec.branchId, startedAt)
            }
        }
        val launched = LinkedHashMap<String, Job>()
        specs.forEach { spec ->
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val outcome = runner(spec) { delta ->
                        if (delta.isNotEmpty()) {
                            _states.update { current ->
                                val running = current[spec.branchId] as? ParallelBranchState.Running
                                    ?: return@update current
                                val next = (running.partialText + delta).take(MAX_PREVIEW_CHARS)
                                current + (spec.branchId to running.copy(partialText = next))
                            }
                        }
                    }
                    val finishedAt = clockMs()
                    _states.update { current ->
                        current + (spec.branchId to ParallelBranchState.Completed(
                            branchId = spec.branchId,
                            startedAtMs = startedAt,
                            text = outcome.text.take(MAX_RESULT_CHARS),
                            usage = outcome.usage,
                            durationMs = (finishedAt - startedAt).coerceAtLeast(0),
                        ))
                    }
                } catch (cancelled: CancellationException) {
                    val partial = (_states.value[spec.branchId] as? ParallelBranchState.Running)?.partialText.orEmpty()
                    val finishedAt = clockMs()
                    _states.update { current ->
                        current + (spec.branchId to ParallelBranchState.Cancelled(
                            branchId = spec.branchId,
                            startedAtMs = startedAt,
                            partialText = partial,
                            durationMs = (finishedAt - startedAt).coerceAtLeast(0),
                        ))
                    }
                    throw cancelled
                } catch (error: Throwable) {
                    val finishedAt = clockMs()
                    _states.update { current ->
                        current + (spec.branchId to ParallelBranchState.Failed(
                            branchId = spec.branchId,
                            startedAtMs = startedAt,
                            message = (error.message ?: error.javaClass.simpleName).take(MAX_ERROR_CHARS),
                            durationMs = (finishedAt - startedAt).coerceAtLeast(0),
                        ))
                    }
                }
            }
            jobs[spec.branchId] = job
            job.invokeOnCompletion { jobs.remove(spec.branchId, job) }
            launched[spec.branchId] = job
        }
        launched.values.forEach { it.start() }
        return launched
    }

    fun cancel(branchId: String): Boolean {
        val job = jobs[branchId]?.takeIf { it.isActive } ?: return false
        job.cancel()
        return true
    }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
    }

    fun comparison(specs: List<ParallelBranchSpec>): List<ParallelComparisonRow> {
        val byId = specs.associateBy { it.branchId }
        return states.value.values.sortedBy { it.startedAtMs }.mapNotNull { state ->
            val spec = byId[state.branchId] ?: return@mapNotNull null
            when (state) {
                is ParallelBranchState.Running -> ParallelComparisonRow(
                    state.branchId, spec.label, spec.modelId, "RUNNING", 0, 0, state.partialText.length,
                )
                is ParallelBranchState.Completed -> ParallelComparisonRow(
                    state.branchId, spec.label, spec.modelId, "COMPLETED",
                    state.usage.totalTokens, state.durationMs, state.text.length,
                )
                is ParallelBranchState.Failed -> ParallelComparisonRow(
                    state.branchId, spec.label, spec.modelId, "FAILED", 0, state.durationMs, 0,
                )
                is ParallelBranchState.Cancelled -> ParallelComparisonRow(
                    state.branchId, spec.label, spec.modelId, "CANCELLED", 0, state.durationMs, state.partialText.length,
                )
            }
        }
    }

    companion object {
        const val MAX_PREVIEW_CHARS = 4_000
        const val MAX_RESULT_CHARS = 200_000
        const val MAX_ERROR_CHARS = 300
    }
}
