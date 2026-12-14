package me.rerere.rikkahub.data.automation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutomationTriggerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun condition(
        min: Int? = null,
        max: Int? = null,
        charging: Boolean = false,
        network: AutomationNetworkRequirement = AutomationNetworkRequirement.ANY,
    ) = AutomationTriggerSpec(
        kind = AutomationTriggerKind.CONDITION,
        condition = AutomationCondition(min, max, charging, network),
    )

    @Test
    fun `condition requires every configured gate`() {
        val spec = condition(min = 50, charging = true, network = AutomationNetworkRequirement.UNMETERED)

        assertFalse(AutomationTriggerEvaluator.evaluate(spec, AutomationDeviceState(30, true, AutomationConnectivity.UNMETERED)).passed)
        assertFalse(AutomationTriggerEvaluator.evaluate(spec, AutomationDeviceState(80, false, AutomationConnectivity.UNMETERED)).passed)
        assertFalse(AutomationTriggerEvaluator.evaluate(spec, AutomationDeviceState(80, true, AutomationConnectivity.METERED)).passed)
        assertTrue(AutomationTriggerEvaluator.evaluate(spec, AutomationDeviceState(80, true, AutomationConnectivity.UNMETERED)).passed)
    }

    @Test
    fun `unknown battery never satisfies a battery gate`() {
        val result = AutomationTriggerEvaluator.evaluate(
            condition(min = 10),
            AutomationDeviceState(batteryPercent = null),
        )
        assertFalse(result.passed)
        assertEquals("电量未知，暂不触发", result.reason)
    }

    @Test
    fun `battery range is normalized and described`() {
        val spec = AutomationTriggerEvaluator.normalize(
            AutomationTriggerSpec(
                kind = AutomationTriggerKind.CONDITION,
                condition = AutomationCondition(batteryMin = 90, batteryMax = 20),
            ),
        )
        assertEquals(20, spec.condition?.batteryMin)
        assertEquals(90, spec.condition?.batteryMax)
        assertEquals("条件：电量 ≥ 20% 且 电量 ≤ 90%", AutomationTriggerEvaluator.describe(spec))
        assertEquals("事件：开始充电", AutomationTriggerEvaluator.describe(AutomationTriggerSpec(kind = AutomationTriggerKind.EVENT)))
        assertEquals("按时间", AutomationTriggerEvaluator.describe(AutomationTriggerSpec()))
    }

    @Test
    fun `condition deferral expires after one day`() {
        val first = 1_000L
        assertFalse(AutomationTriggerEvaluator.deferExpired(first, first + AutomationTriggerEvaluator.MAX_DEFER_MS - 1))
        assertTrue(AutomationTriggerEvaluator.deferExpired(first, first + AutomationTriggerEvaluator.MAX_DEFER_MS))
    }

    @Test
    fun `stale running detection uses last run time`() = runBlocking {
        val now = 10_000_000L
        val running = task(status = AutomationTaskStatus.RUNNING, lastRunAt = now - AutomationReliability.STALE_RUNNING_MS - 1)
        val fresh = task(status = AutomationTaskStatus.RUNNING, lastRunAt = now - 1_000)
        val idle = task(status = AutomationTaskStatus.SCHEDULED, lastRunAt = null)

        assertTrue(AutomationReliability.isStaleRunning(running, now))
        assertFalse(AutomationReliability.isStaleRunning(fresh, now))
        assertFalse(AutomationReliability.isStaleRunning(idle, now))
    }

    @Test
    fun `store persists spec and gate result across instances`() = runBlocking {
        var now = 5_000L
        val store = AutomationTriggerStore(folder.root) { now }
        store.put("t1", condition(min = 50))
        store.recordGate("t1", AutomationGateResult(false, "电量 20% 低于 50%"), now)

        val reopened = AutomationTriggerStore(folder.root) { now }
        assertEquals(AutomationTriggerKind.CONDITION, reopened.spec("t1").kind)
        val info = reopened.info("t1")
        assertEquals("条件：电量 ≥ 50%", info.description)
        assertEquals(false, info.lastGatePassed)
        assertEquals("电量 20% 低于 50%", info.lastGateReason)

        assertEquals(now, reopened.deferStart("t1", now))
        now += 60_000
        assertEquals(5_000L, reopened.deferStart("t1", now))
        reopened.clearDeferred("t1")
        assertEquals(now, reopened.deferStart("t1", now))

        reopened.remove("t1")
        assertEquals(AutomationTriggerKind.TIME, reopened.spec("t1").kind)
    }

    @Test
    fun `event lease drops stale events and consumes fresh ones`() = runBlocking {
        var now = 1_000L
        val store = AutomationTriggerStore(folder.root) { now }
        store.put("t1", AutomationTriggerSpec(kind = AutomationTriggerKind.EVENT, event = AutomationEventType.BATTERY_LOW))
        store.markEvent("t1", AutomationEventType.BATTERY_LOW, now)

        assertEquals(AutomationEventType.BATTERY_LOW, store.consumeEvent("t1", now + 1_000))
        assertNull(store.consumeEvent("t1", now + 2_000))

        store.markEvent("t1", AutomationEventType.BATTERY_LOW, now)
        assertNull(
            store.consumeEvent(
                "t1",
                now + AutomationTriggerEvaluator.EVENT_LEASE_MS + 1,
            ),
        )
    }

    @Test
    fun `corrupted store falls back to time trigger`() = runBlocking {
        folder.newFile("triggers.json").writeText("{not json")
        val store = AutomationTriggerStore(folder.root)
        assertEquals(AutomationTriggerKind.TIME, store.spec("missing").kind)
        store.put("t1", AutomationTriggerSpec(kind = AutomationTriggerKind.EVENT, event = AutomationEventType.NETWORK_AVAILABLE))
        assertEquals(AutomationEventType.NETWORK_AVAILABLE, store.spec("t1").event)
    }

    private fun task(status: AutomationTaskStatus, lastRunAt: Long?) = AutomationTask(
        id = "t",
        title = "t",
        prompt = "p",
        assistantId = "a",
        scheduleType = AutomationScheduleType.ONE_TIME,
        nextRunAt = 0,
        intervalMinutes = null,
        zoneId = "Asia/Shanghai",
        status = status,
        enabled = true,
        source = SOURCE_USER,
        conversationId = null,
        lastRunAt = lastRunAt,
        lastResult = null,
        lastError = null,
        createdAt = 0,
        updatedAt = 0,
    )
}
