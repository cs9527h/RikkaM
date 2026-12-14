package me.rerere.rikkahub.data.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 已授权系统事件的订阅端：充电开始、电量低、网络恢复。
 *
 * 只在应用进程存活期间工作；进程被杀后错过的事件不会补触发（条件任务会按 nextRunAt 重检），
 * 这条限制写进台账，不宣称“永不漏事件”。触发前去重：运行中的任务、10 分钟内刚跑过的任务跳过。
 */
class AutomationEventMonitor(
    private val context: Context,
    private val repository: AutomationTaskRepository,
    private val triggerStore: AutomationTriggerStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var started = false
    private var receiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun start() {
        if (started) return
        started = true
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_POWER_CONNECTED -> fire(AutomationEventType.CHARGING_STARTED)
                    Intent.ACTION_BATTERY_LOW -> fire(AutomationEventType.BATTERY_LOW)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
        }
        runCatching {
            ContextCompat.registerReceiver(context, listener, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        receiver = listener

        val manager = runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                fire(AutomationEventType.NETWORK_AVAILABLE)
            }
        }
        runCatching { manager?.registerDefaultNetworkCallback(callback) }
        networkCallback = callback
    }

    fun stop() {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
        networkCallback?.let { callback ->
            runCatching {
                context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
            }
        }
        networkCallback = null
        started = false
    }

    private fun fire(event: AutomationEventType) {
        scope.launch { dispatch(event, clock()) }
    }

    /** 返回本次实际入队的任务 id，便于日志和测试断言。 */
    suspend fun dispatch(event: AutomationEventType, now: Long): List<String> {
        val tasks = repository.tasks.first()
        val specs = triggerStore.specs()
        val matched = tasks.filter { task ->
            val spec = specs[task.id] ?: return@filter false
            if (spec.kind != AutomationTriggerKind.EVENT || spec.event != event) return@filter false
            if (!task.isRunnable || task.status == AutomationTaskStatus.RUNNING) return@filter false
            val last = task.lastRunAt ?: return@filter true
            now - last >= COOLDOWN_MS
        }
        matched.forEach { task ->
            triggerStore.markEvent(task.id, event, now)
            triggerStore.touchRun(task.id, now)
            AutomationScheduler.schedule(context, task.copy(nextRunAt = now), now)
        }
        return matched.map { it.id }
    }

    companion object {
        const val COOLDOWN_MS = 10 * 60 * 1000L
    }
}
