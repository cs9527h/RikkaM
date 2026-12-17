package me.rerere.rikkahub.data.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ParallelResponseCoordinatorTest {
    private fun spec(id: String, model: String = "model-$id") = ParallelBranchSpec(id, "Label $id", model)

    @Test
    fun `branches stream independently keep usage and build comparison rows`() = runBlocking {
        var now = 0L
        val coordinator = ParallelResponseCoordinator { now += 10; now }
        val specs = listOf(spec("a"), spec("b"), spec("c"))
        val jobs = coordinator.start(this, specs) { branch, onDelta ->
            when (branch.branchId) {
                "a" -> {
                    onDelta("hel")
                    onDelta("lo")
                    ParallelBranchOutcome("hello", ParallelTokenUsage(10, 5))
                }
                "b" -> {
                    onDelta("partial")
                    error("boom")
                }
                else -> {
                    onDelta("third")
                    ParallelBranchOutcome("third answer", ParallelTokenUsage(7, 3))
                }
            }
        }
        jobs.values.forEach { it.join() }
        val states = coordinator.states.value
        val completedA = states.getValue("a") as ParallelBranchState.Completed
        assertEquals("hello", completedA.text)
        assertEquals(15, completedA.usage.totalTokens)
        assertTrue((states.getValue("b") as ParallelBranchState.Failed).message.contains("boom"))
        val comparison = coordinator.comparison(specs)
        assertEquals(listOf("COMPLETED", "FAILED", "COMPLETED"), comparison.map { it.status })
        assertEquals(listOf(15, 0, 10), comparison.map { it.totalTokens })
        assertEquals(listOf(5, 0, 12), comparison.map { it.textLength })
    }

    @Test
    fun `cancelling one branch leaves sibling branches running to completion`() = runBlocking {
        val coordinator = ParallelResponseCoordinator()
        val slowStarted = CompletableDeferred<Unit>()
        val slowGate = CompletableDeferred<Unit>()
        val fastGate = CompletableDeferred<Unit>()
        val jobs = coordinator.start(this, listOf(spec("slow"), spec("fast"))) { branch, onDelta ->
            if (branch.branchId == "slow") {
                onDelta("slow-preview")
                slowStarted.complete(Unit)
                slowGate.await()
                ParallelBranchOutcome("slow-done")
            } else {
                fastGate.await()
                onDelta("fast-done")
                ParallelBranchOutcome("fast-done", ParallelTokenUsage(2, 4))
            }
        }
        withTimeout(2_000) { slowStarted.await() }
        assertTrue(coordinator.cancel("slow"))
        assertFalse(coordinator.cancel("missing"))
        fastGate.complete(Unit)
        withTimeout(2_000) { jobs.getValue("fast").join() }
        withTimeout(2_000) { jobs.getValue("slow").join() }
        val states = coordinator.states.value
        val cancelled = states.getValue("slow") as ParallelBranchState.Cancelled
        assertEquals("slow-preview", cancelled.partialText)
        val completed = states.getValue("fast") as ParallelBranchState.Completed
        assertEquals("fast-done", completed.text)
        assertEquals(6, completed.usage.totalTokens)
    }

    @Test
    fun `cancelAll terminates every active branch and completed state is retained`() = runBlocking {
        val coordinator = ParallelResponseCoordinator()
        val started = AtomicInteger(0)
        val gates = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
        val jobs = coordinator.start(this, listOf(spec("x"), spec("done"))) { branch, _ ->
            if (branch.branchId == "done") return@start ParallelBranchOutcome("already")
            started.incrementAndGet()
            gates[0].await()
            ParallelBranchOutcome("never")
        }
        jobs.getValue("done").join()
        withTimeout(2_000) { while (started.get() == 0) delay(5) }
        coordinator.cancelAll()
        withTimeout(2_000) { jobs.values.forEach { it.join() } }
        assertTrue(coordinator.states.value.getValue("x") is ParallelBranchState.Cancelled)
        assertTrue(coordinator.states.value.getValue("done") is ParallelBranchState.Completed)
        assertFalse(coordinator.cancel("x"))
    }

    @Test
    fun `duplicate branch ids and invalid specs are rejected`() = runBlocking {
        val coordinator = ParallelResponseCoordinator()
        val failed = runCatching {
            coordinator.start(this, listOf(spec("dup"), spec("dup"))) { _, _ -> ParallelBranchOutcome("x") }
        }.exceptionOrNull()
        assertTrue(failed is IllegalArgumentException)
        val invalid = runCatching { ParallelBranchSpec(" ", "label", "model") }.exceptionOrNull()
        assertTrue(invalid is IllegalArgumentException)
        assertTrue(coordinator.states.value.isEmpty())
    }
}
