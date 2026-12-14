package me.rerere.rikkahub.data.automation

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager

/**
 * 读取条件任务需要的设备状态。只读系统公开状态，不申请任何危险权限；
 * 读取失败时返回 null / OFFLINE，条件按“未满足”处理，不会误触发。
 */
class AutomationDeviceStateReader(private val context: Context) {
    fun read(): AutomationDeviceState = AutomationDeviceState(
        batteryPercent = batteryPercent(),
        charging = isCharging(),
        connectivity = connectivity(),
    )

    private fun batteryIntent(): Intent? = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()

    private fun batteryPercent(): Int? {
        val intent = batteryIntent() ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        return (level * 100 / scale).coerceIn(0, 100)
    }

    private fun isCharging(): Boolean {
        val status = batteryIntent()?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: return false
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun connectivity(): AutomationConnectivity {
        val manager = runCatching {
            context.getSystemService(ConnectivityManager::class.java)
        }.getOrNull() ?: return AutomationConnectivity.OFFLINE
        val capabilities = runCatching {
            manager.getNetworkCapabilities(manager.activeNetwork)
        }.getOrNull() ?: return AutomationConnectivity.OFFLINE
        return when {
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ->
                AutomationConnectivity.UNMETERED
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ->
                AutomationConnectivity.METERED
            else -> AutomationConnectivity.OFFLINE
        }
    }
}
