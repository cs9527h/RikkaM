package me.rerere.rikkahub.data.automation

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import me.rerere.rikkahub.CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID
import me.rerere.rikkahub.RouteActivity

/** 自动化完成/失败通知；复用聊天完成通道，避免再申请一个用户可见的通知类别。 */
internal object AutomationNotification {
    private const val TAG = "rm-automation"

    /** @return 是否真的发出了通知；未授权或发送失败时返回 false，调用方据此在历史里留下说明 */
    fun notify(context: Context, task: AutomationTask, success: Boolean, text: String): Boolean {
        val contentIntent = PendingIntent.getActivity(
            context,
            task.id.hashCode(),
            Intent(context, RouteActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHAT_COMPLETED_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(task.title)
            .setContentText(text.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(500)))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        // Android 13 起通知是运行时权限：没授权就直接不发，任务状态仍然写在数据库里。
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return false
        return runCatching {
            NotificationManagerCompat.from(context).notify("$TAG-${task.id}".hashCode(), notification)
            true
        }.getOrDefault(false)
    }
}
