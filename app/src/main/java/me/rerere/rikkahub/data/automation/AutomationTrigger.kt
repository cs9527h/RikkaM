package me.rerere.rikkahub.data.automation

import kotlinx.serialization.Serializable

/** 触发方式：时间、设备条件、已授权的系统事件。 */
@Serializable
enum class AutomationTriggerKind {
    TIME,
    CONDITION,
    EVENT,
}

/** 条件任务对网络的要求；与 WorkManager 的联网约束叠加，不替代它。 */
@Serializable
enum class AutomationNetworkRequirement {
    ANY,
    CONNECTED,
    UNMETERED,
}

/** 只订阅系统公开、无需危险权限的广播/回调。 */
@Serializable
enum class AutomationEventType {
    CHARGING_STARTED,
    BATTERY_LOW,
    NETWORK_AVAILABLE,
}

@Serializable
data class AutomationCondition(
    val batteryMin: Int? = null,
    val batteryMax: Int? = null,
    val requireCharging: Boolean = false,
    val network: AutomationNetworkRequirement = AutomationNetworkRequirement.ANY,
)

@Serializable
data class AutomationTriggerSpec(
    val kind: AutomationTriggerKind = AutomationTriggerKind.TIME,
    val condition: AutomationCondition? = null,
    val event: AutomationEventType? = null,
)

/** 实际观测到的网络级别；OFFLINE 表示没有可用网络。 */
enum class AutomationConnectivity {
    OFFLINE,
    METERED,
    UNMETERED,
}

/** 观测到的设备状态；batteryPercent 为 null 表示读取失败，条件按“未满足”处理。 */
data class AutomationDeviceState(
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
    val connectivity: AutomationConnectivity = AutomationConnectivity.OFFLINE,
)

data class AutomationGateResult(
    val passed: Boolean,
    val reason: String,
)

/** 触发条件的可读描述，界面和台账都引用同一份文本，避免两处口径不一致。 */
object AutomationTriggerEvaluator {
    const val RECHECK_INTERVAL_MS = 15 * 60 * 1000L
    const val MAX_DEFER_MS = 24 * 60 * 60 * 1000L
    const val EVENT_LEASE_MS = 30 * 60 * 1000L

    fun normalize(spec: AutomationTriggerSpec): AutomationTriggerSpec {
        val condition = spec.condition?.let { raw ->
            val min = raw.batteryMin?.coerceIn(0, 100)
            val max = raw.batteryMax?.coerceIn(0, 100)
            val ordered = if (min != null && max != null && min > max) max to min else min to max
            AutomationCondition(
                batteryMin = ordered.first,
                batteryMax = ordered.second,
                requireCharging = raw.requireCharging,
                network = raw.network,
            )
        }
        return when (spec.kind) {
            AutomationTriggerKind.TIME -> AutomationTriggerSpec(kind = AutomationTriggerKind.TIME)
            AutomationTriggerKind.CONDITION -> AutomationTriggerSpec(
                kind = AutomationTriggerKind.CONDITION,
                condition = condition ?: AutomationCondition(),
            )
            AutomationTriggerKind.EVENT -> AutomationTriggerSpec(
                kind = AutomationTriggerKind.EVENT,
                event = spec.event ?: AutomationEventType.CHARGING_STARTED,
            )
        }
    }

    fun describe(spec: AutomationTriggerSpec): String = when (spec.kind) {
        AutomationTriggerKind.TIME -> "按时间"
        AutomationTriggerKind.CONDITION -> {
            val condition = spec.condition ?: AutomationCondition()
            val parts = buildList {
                condition.batteryMin?.let { add("电量 ≥ $it%") }
                condition.batteryMax?.let { add("电量 ≤ $it%") }
                if (condition.requireCharging) add("充电中")
                when (condition.network) {
                    AutomationNetworkRequirement.ANY -> Unit
                    AutomationNetworkRequirement.CONNECTED -> add("已联网")
                    AutomationNetworkRequirement.UNMETERED -> add("不计流量网络")
                }
            }
            if (parts.isEmpty()) "条件：无（到点即运行）" else "条件：${parts.joinToString(" 且 ")}"
        }
        AutomationTriggerKind.EVENT -> "事件：${eventLabel(spec.event ?: AutomationEventType.CHARGING_STARTED)}"
    }

    fun eventLabel(event: AutomationEventType): String = when (event) {
        AutomationEventType.CHARGING_STARTED -> "开始充电"
        AutomationEventType.BATTERY_LOW -> "电量低"
        AutomationEventType.NETWORK_AVAILABLE -> "网络恢复"
    }

    fun evaluate(spec: AutomationTriggerSpec, state: AutomationDeviceState): AutomationGateResult {
        if (spec.kind != AutomationTriggerKind.CONDITION) return AutomationGateResult(true, "无需条件")
        val condition = spec.condition ?: AutomationCondition()
        condition.batteryMin?.let { min ->
            val battery = state.batteryPercent
                ?: return AutomationGateResult(false, "电量未知，暂不触发")
            if (battery < min) return AutomationGateResult(false, "电量 $battery% 低于 $min%")
        }
        condition.batteryMax?.let { max ->
            val battery = state.batteryPercent
                ?: return AutomationGateResult(false, "电量未知，暂不触发")
            if (battery > max) return AutomationGateResult(false, "电量 $battery% 高于 $max%")
        }
        if (condition.requireCharging && !state.charging) {
            return AutomationGateResult(false, "未在充电")
        }
        when (condition.network) {
            AutomationNetworkRequirement.ANY -> Unit
            AutomationNetworkRequirement.CONNECTED -> if (state.connectivity == AutomationConnectivity.OFFLINE) {
                return AutomationGateResult(false, "当前离线")
            }
            AutomationNetworkRequirement.UNMETERED -> if (state.connectivity != AutomationConnectivity.UNMETERED) {
                return AutomationGateResult(false, "当前不是不计流量网络")
            }
        }
        return AutomationGateResult(true, "条件满足")
    }

    /** 条件任务推迟超过上限就停用，避免一个永远不满足的条件在后台每分钟空转。 */
    fun deferExpired(firstDeferredAt: Long, now: Long): Boolean = now - firstDeferredAt >= MAX_DEFER_MS
}
