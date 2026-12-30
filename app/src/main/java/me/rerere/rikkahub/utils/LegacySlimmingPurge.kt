package me.rerere.rikkahub.utils

import android.content.Context
import java.io.File
import java.security.KeyStore

/**
 * 精简整改后的一次性本机清理：删除已移除功能在旧版本落盘的偏好与令牌。
 *
 * 遥测（install_id/删除令牌）、诊断（崩溃指纹/启动采样）、开发者选项（可见标记与
 * 旧管理员令牌）、反馈查询凭证（secure_tokens 密文 + Keystore 密钥）在新代码中
 * 已无任何读者，但升级用户的设备上仍残留，且会随系统设备迁移带到新机。
 * 与「无遥测」承诺对齐，启动维护阶段把它们清掉；幂等，文件不存在时零成本跳过。
 * 只删这四个已确认无主的 prefs 与对应密钥别名，不碰任何用户数据与设置。
 */
object LegacySlimmingPurge {
    private val LEGACY_PREFS = listOf("telemetry", "diagnostics", "developer_options", "secure_tokens")
    private const val LEGACY_KEY_ALIAS = "rm_secure_tokens_v1"

    fun purge(context: Context) {
        val appContext = context.applicationContext
        val prefsDir = File(appContext.applicationInfo.dataDir, "shared_prefs")
        LEGACY_PREFS.forEach { name ->
            // 先看文件在不在，避免 deleteSharedPreferences 在干净安装上做无谓 IO。
            if (File(prefsDir, "$name.xml").exists()) {
                runCatching { appContext.deleteSharedPreferences(name) }
            }
        }
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(LEGACY_KEY_ALIAS)) {
                keyStore.deleteEntry(LEGACY_KEY_ALIAS)
            }
        }
    }
}
