package me.rerere.rikkahub.ui.pages.browser

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature

/**
 * RM3-075 浏览器会话隔离。
 *
 * Android WebView 的 `CookieManager.getInstance()` 是**进程级共享**的：只要还在同一个进程，
 * 任何标签页拿到的都是同一份 Cookie 与站点存储。要做到真正的隔离，只能用 WebView 的多 Profile
 * 能力（`WebViewFeature.MULTI_PROFILE` + [ProfileStore]）：每个 Profile 拥有自己独立的
 * CookieManager、WebStorage、GeolocationPermissions 与 ServiceWorkerController。
 *
 * 这里的约定：
 * - 每个浏览器会话（标签页）分配一个独立 Profile，[WebViewCompat.setProfile] 在首次导航前绑定；
 * - 清理与恢复站点数据时必须使用**同一个 Profile** 的 CookieManager / WebStorage，
 *   否则会清到默认 Profile 上，既清不干净也会误伤别的会话；
 * - 设备不支持 MULTI_PROFILE 时**不伪造隔离**：退回共享存储，并让界面如实说明。
 */
object BrowserProfileManager {

    /** WebView 默认 Profile 名，不可删除。 */
    const val DEFAULT_PROFILE_NAME = "Default"

    private const val PREFIX = "rm-"
    private const val MAX_KEY_LENGTH = 40

    /**
     * 把会话键变成合法的 Profile 名；不合法返回 null（调用方必须退回共享存储而不是硬造一个名字）。
     *
     * 只接受字母数字、连字符与下划线，避免把路径分隔符或空白带进 WebView 的数据目录名。
     */
    fun profileNameFor(sessionKey: String): String? {
        val key = sessionKey.trim()
        if (key.isEmpty() || key.length > MAX_KEY_LENGTH) return null
        if (!key.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return null
        val name = PREFIX + key
        if (name.equals(DEFAULT_PROFILE_NAME, ignoreCase = true)) return null
        return name
    }

    /** 设备是否支持真正的多 Profile 隔离。 */
    fun isMultiProfileSupported(): Boolean = runCatching {
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    }.getOrDefault(false)

    /** 当前会话是否真的处于隔离状态（Profile 名合法且设备支持）。 */
    fun isIsolated(profileName: String?): Boolean =
        profileName != null && isMultiProfileSupported()

    /**
     * 取该 Profile 的 CookieManager；不支持或 Profile 不存在时返回默认（共享）实例。
     *
     * 注意：这里用 [ProfileStore.getProfile] 而不是 `getOrCreateProfile`，
     * 避免清理动作凭空创建出一个不该存在的 Profile。
     */
    fun cookieManagerFor(profileName: String?): CookieManager {
        if (profileName != null && isMultiProfileSupported()) {
            runCatching { ProfileStore.getInstance().getProfile(profileName)?.cookieManager }
                .getOrNull()
                ?.let { return it }
        }
        return CookieManager.getInstance()
    }

    /** 取该 Profile 的 WebStorage；不支持或 Profile 不存在时返回默认（共享）实例。 */
    fun webStorageFor(profileName: String?): WebStorage {
        if (profileName != null && isMultiProfileSupported()) {
            runCatching { ProfileStore.getInstance().getProfile(profileName)?.webStorage }
                .getOrNull()
                ?.let { return it }
        }
        return WebStorage.getInstance()
    }

    /**
     * 删除一个会话 Profile（连同它的 Cookie、存储与缓存）。
     *
     * Profile 仍被存活 WebView 引用，或仍在内存中时，WebView 会拒绝删除；
     * 这里不吞掉失败，而是返回 false 让调用方保留界面上的会话数据提示。
     */
    fun deleteProfile(profileName: String?): Boolean {
        if (profileName == null || !isMultiProfileSupported()) return false
        return runCatching { ProfileStore.getInstance().deleteProfile(profileName) }.getOrDefault(false)
    }

    /** 已存在的 Profile 名（含默认 Profile），用于界面展示与泄漏排查。 */
    fun listProfileNames(): List<String> =
        if (!isMultiProfileSupported()) emptyList()
        else runCatching { ProfileStore.getInstance().getAllProfileNames() }.getOrDefault(emptyList())

    /** 给界面用的一句话隔离状态；不支持时必须如实说明，不能让用户以为已经隔离。 */
    fun isolationDescription(profileName: String?): String = when {
        !isMultiProfileSupported() ->
            "当前 WebView 不支持多 Profile，标签页共用同一份 Cookie 与站点存储；" +
                "已按站点授权与「清本站数据」降低影响，但**不构成**标签级隔离"
        profileName == null -> "当前会话未分配独立 Profile，与其他标签页共用站点数据"
        else -> "当前标签页使用独立 Profile「$profileName」，Cookie 与站点存储与其他标签页隔离"
    }
}
